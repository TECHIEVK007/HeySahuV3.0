package ai.sahu.heysahu.models

import ai.sahu.heysahu.R
import ai.sahu.heysahu.brain.Brains
import ai.sahu.heysahu.core.SahuPrefs
import ai.sahu.heysahu.voice.VoiceModels
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import ai.sahu.heysahu.core.SahuLog as Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** Pure helpers, unit-tested. */
object ModelFiles {
    /** Where a zip entry may be written; null if it would escape [destDir] (zip-slip). */
    fun safeZipTarget(destDir: File, entryName: String): File? {
        if (entryName.startsWith("/") || entryName.startsWith("\\") || Regex("^[A-Za-z]:").containsMatchIn(entryName)) return null
        val out = File(destDir, entryName)
        val root = destDir.canonicalFile
        return out.takeIf { it.canonicalFile.toPath().startsWith(root.toPath()) && it.canonicalFile != root }
    }

    fun sha256Hex(file: File): String = FileInputStream(file).use { input ->
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Enough room for what's left to download, plus unpacking an archive, plus a margin. */
    fun hasSpace(availableBytes: Long, e: ModelCatalog.Entry, alreadyDownloaded: Long): Boolean {
        val need = (e.downloadBytes - alreadyDownloaded).coerceAtLeast(0) + (if (e.isZip) e.installedBytes else 0) + 200_000_000
        return availableBytes >= need
    }

    fun valid(root: File, e: ModelCatalog.Entry): Boolean {
        val required = when (e.id) {
            "kokoro" -> listOf("model.int8.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-zh.txt")
            "piper" -> listOf("en_US-amy-medium.onnx", "tokens.txt")
            else -> emptyList()
        }
        if (!e.isZip) return File(root, e.target).let { it.isFile && it.canRead() && it.length() >= e.installedBytes * 9 / 10 }
        val folder = File(root, e.target)
        return required.all { File(folder, it).let { f -> f.isFile && f.canRead() && f.length() > 0 } } &&
            File(folder, "espeak-ng-data").walkTopDown().any { it.isFile && it.length() > 0 }
    }

    fun sizeOf(f: File): Long = if (f.isDirectory) f.listFiles().orEmpty().sumOf(::sizeOf) else f.length()
}

/** Install state, sizes, downloads (WorkManager) and deletion for [ModelCatalog] entries. */
object ModelManager {
    private val locks = ModelCatalog.ALL.associate { it.id to Mutex() }
    fun lock(e: ModelCatalog.Entry): Mutex = locks.getValue(e.id)
    val revision = kotlinx.coroutines.flow.MutableStateFlow(0)
    fun changed() { revision.value += 1 }
    fun dir(context: Context): File = (context.getExternalFilesDir("models") ?: File(context.filesDir, "models")).apply { mkdirs() }

    fun isInstalled(context: Context, e: ModelCatalog.Entry) = ModelFiles.valid(dir(context), e)

    fun sizeOnDisk(context: Context, e: ModelCatalog.Entry): Long = ModelFiles.sizeOf(File(dir(context), e.target))

    private fun workName(e: ModelCatalog.Entry) = "model-${e.id}"

    fun download(context: Context, e: ModelCatalog.Entry) {
        val mobile = SahuPrefs.get(context).state.value.downloadOnMobileData
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(ModelDownloadWorker.KEY_ID to e.id))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (mobile) NetworkType.CONNECTED else NetworkType.UNMETERED) // Wi-Fi only by default
                    .setRequiresStorageNotLow(true)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS) // network drops retry and resume
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(e), ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context, e: ModelCatalog.Entry) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(e))
    }

    /** Main thread. Cancels any download, unloads the model if it's in use, deletes its files. */
    suspend fun delete(context: Context, e: ModelCatalog.Entry) {
        ai.sahu.heysahu.service.WakeService.stopActive(context)
        if (e.kind == ModelCatalog.Kind.VOICE) VoiceModels.resetTts()
        withContext(Dispatchers.IO) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(e)).result.get()
            lock(e).withLock {
            if (e.kind == ModelCatalog.Kind.BRAIN) Brains.get(context).unload()
            File(dir(context), e.target).deleteRecursively()
            File(dir(context), "${e.id}.part").delete()
            File(dir(context), "${e.target}.unpacking").deleteRecursively()
        }
        }
        changed()
        if (e.kind == ModelCatalog.Kind.VOICE) VoiceModels.resetTts()
        Log.i(TAG, "deleted ${e.id}")
    }

    /** The current (latest) download job for [e], or null if none. */
    fun work(context: Context, e: ModelCatalog.Entry): Flow<WorkInfo?> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(workName(e)).map { it.lastOrNull() }

    const val TAG = "SahuModels"
}

/** Resumable, verified model download. Retries (and resumes) on network errors; never installs a file whose hash doesn't match. */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val e = ModelCatalog.byId(inputData.getString(KEY_ID)) ?: return@withContext fail("Unknown model")
        ModelManager.lock(e).withLock {
        try {
            currentCoroutineContext().ensureActive()
            if (!ModelCatalog.isConfigured(e)) return@withContext fail("This build has no download link for ${e.title} yet")
            val dir = ModelManager.dir(applicationContext)
            val part = File(dir, "${e.id}.part")
            if (!ModelFiles.hasSpace(StatFs(dir.path).availableBytes, e, part.length())) {
                return@withContext fail("Not enough free space (needs about ${(e.downloadBytes + if (e.isZip) e.installedBytes else 0) / 1_000_000_000.0} GB)")
            }
            try { setForeground(foreground(e, 0)) } catch (c: CancellationException) { throw c } catch (_: Exception) { } // keeps long downloads alive; not allowed in some background states

            fetch(e, part)
            val hash = ModelFiles.sha256Hex(part)
            if (!hash.equals(e.sha256, ignoreCase = true)) {
                part.delete()
                Log.w(ModelManager.TAG, "${e.id}: hash mismatch")
                return@withContext fail("The download was damaged; please try again")
            }
            currentCoroutineContext().ensureActive()
            install(e, part, dir)
            ModelManager.changed()
            if (e.kind == ModelCatalog.Kind.VOICE) Handler(Looper.getMainLooper()).post { VoiceModels.resetTts() }
            Log.i(ModelManager.TAG, "${e.id}: installed")
            Result.success()
        } catch (c: CancellationException) {
            throw c
        } catch (io: IOException) {
            Log.w(ModelManager.TAG, "${e.id}: network problem, will resume", io)
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else fail("Download keeps failing; check your connection")
        } catch (t: Exception) {
            Log.e(ModelManager.TAG, "${e.id}: download failed", t)
            fail("Download failed")
        }
    }

    }

    private suspend fun fetch(e: ModelCatalog.Entry, part: File) {
        var have = part.length()
        val conn = (URL(e.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val code = conn.responseCode
            if (code == 416) { part.delete(); throw IOException("partial file no longer resumable") }
            val append = code == HttpURLConnection.HTTP_PARTIAL
            if (append && !conn.getHeaderField("Content-Range").orEmpty().startsWith("bytes $have-")) {
                part.delete()
                throw IOException("invalid resume response")
            }
            if (code != HttpURLConnection.HTTP_OK && !append) throw IOException("HTTP $code")
            if (!append) have = 0 // server ignored the Range: start over
            val total = if (append) have + conn.contentLengthLong else conn.contentLengthLong
            var lastReport = 0L
            conn.inputStream.use { input ->
                java.io.FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (isStopped) throw CancellationException("cancelled") // keeps the .part for a later resume
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        have += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 500) {
                            lastReport = now
                            setProgress(workDataOf(KEY_DONE to have, KEY_TOTAL to total))
                            try { setForeground(foreground(e, if (total > 0) (have * 100 / total).toInt() else 0)) } catch (c: CancellationException) { throw c } catch (_: Exception) { }
                        }
                    }
                }
            }
            if (total > 0 && have < total) throw IOException("incomplete: $have of $total")
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun install(e: ModelCatalog.Entry, part: File, dir: File) {
        currentCoroutineContext().ensureActive()
        val target = File(dir, e.target)
        if (!e.isZip) {
            if (part.length() < e.installedBytes * 9 / 10) throw IOException("model file too small")
            currentCoroutineContext().ensureActive()
            target.delete()
            if (!part.renameTo(target)) throw IOException("could not move ${part.name}")
            return
        }
        // Unpack next to the target, then swap in, so a half-unpacked model is never picked up.
        val staging = File(dir, "${e.target}.unpacking").apply { deleteRecursively(); mkdirs() }
        var extracted = 0L
        ZipInputStream(part.inputStream().buffered()).use { zip ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = zip.nextEntry ?: break
                val out = ModelFiles.safeZipTarget(staging, entry.name) ?: throw IOException("unsafe zip entry ${entry.name}")
                if (entry.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = zip.read(buffer)
                            if (count < 0) break
                            extracted += count
                            if (extracted > e.installedBytes + 200_000_000) throw IOException("archive exceeds expected size")
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
        }
        // Archives contain the model folder at the top level.
        val unpacked = File(staging, e.target).takeIf { it.isDirectory } ?: staging
        val validationRoot = staging
        if (unpacked == staging) throw IOException("archive must contain ${e.target} folder")
        if (!ModelFiles.valid(validationRoot, e)) throw IOException("archive missing required model files")
        currentCoroutineContext().ensureActive()
        target.deleteRecursively()
        if (!unpacked.renameTo(target)) throw IOException("could not move unpacked files")
        staging.deleteRecursively()
        part.delete()
    }

    private fun fail(message: String) = Result.failure(workDataOf(KEY_ERROR to message))

    private fun foreground(e: ModelCatalog.Entry, percent: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Model downloads", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Downloading ${e.title}")
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(e.id.hashCode(), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(e.id.hashCode(), n)
    }

    companion object {
        const val KEY_ID = "id"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_ERROR = "error"
        private const val CHANNEL = "downloads"
        private const val MAX_ATTEMPTS = 8
    }
}
