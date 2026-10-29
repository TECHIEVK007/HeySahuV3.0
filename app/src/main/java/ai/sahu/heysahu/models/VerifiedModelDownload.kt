package ai.sahu.heysahu.models

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class DownloadRejected(message: String) : IOException(message)

/** Same transfer/verification implementation is used by WorkManager and local HTTP integration tests. */
class VerifiedModelDownload(
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val allowLocalTestHttp: Boolean = false,
) {
    private fun permitted(url: URL): Boolean = url.protocol == "https" ||
        (allowLocalTestHttp && url.protocol == "http" && url.host in setOf("127.0.0.1", "localhost"))

    suspend fun fetch(e: ModelCatalog.Entry, part: File, available: () -> Long, progress: suspend (Long, Long, String) -> Unit): Unit = coroutineScope {
        currentCoroutineContext().ensureActive()
        if (part.length() > e.downloadBytes) part.delete()
        if (!ModelFiles.hasSpace(available(), e, part.length())) throw DownloadRejected("Not enough storage. Free space and retry.")
        if (part.length() == e.downloadBytes && e.downloadBytes > 0) {
            verify(e, part, progress)
            return@coroutineScope
        }
        var url = URL(e.url)
        if (!permitted(url)) throw DownloadRejected("Model download requires HTTPS")
        var conn: HttpURLConnection? = null
        val activeConnection = java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>()
        val cancellationWatcher = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { activeConnection.get()?.disconnect() }
        }
        var have = part.length()
        try {
            for (redirect in 0..5) {
                currentCoroutineContext().ensureActive()
                val c = open(url).apply {
                    connectTimeout = 15_000; readTimeout = 2_000; instanceFollowRedirects = false
                    setRequestProperty("Accept-Encoding", "identity")
                    if (have > 0) setRequestProperty("Range", "bytes=$have-")
                }
                conn = c
                activeConnection.set(c)
                val status = c.responseCode
                if (status in listOf(301, 302, 303, 307, 308)) {
                    val location = c.getHeaderField("Location") ?: throw DownloadRejected("Download redirect is missing its destination")
                    val next = URL(url, location)
                    c.disconnect(); conn = null; activeConnection.set(null)
                    if (!permitted(next)) throw DownloadRejected("Insecure model download redirect refused")
                    if (redirect == 5) throw DownloadRejected("Too many model download redirects")
                    url = next
                    continue
                }
                if (status == 416) { part.delete(); throw IOException("Partial download changed. Retrying from the beginning.") }
                if (status in listOf(401, 403)) throw DownloadRejected("Model host denied access. Check the download source; no account token is required for this model.")
                if (status == 404) throw DownloadRejected("Model file is unavailable on the host. Please update the app or contact support.")
                if (status != 200 && status != 206) throw IOException("Model host returned HTTP $status")
                val append = status == 206
                if (append) {
                    val range = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(c.getHeaderField("Content-Range").orEmpty())
                    if (range == null || range.groupValues[1].toLong() != have || range.groupValues[3].toLong() != e.downloadBytes || range.groupValues[2].toLong() != e.downloadBytes - 1) {
                        part.delete(); throw DownloadRejected("Invalid resume response. Retry the download.")
                    }
                } else have = 0
                val length = c.contentLengthLong
                if (length >= 0 && have + length != e.downloadBytes) throw DownloadRejected("Model size does not match the verified release")
                part.parentFile?.mkdirs()
                var last = 0L
                progress(have, e.downloadBytes, "Downloading")
                c.inputStream.use { input ->
                    java.io.FileOutputStream(part, append).use { output ->
                        val bytes = ByteArray(65536)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(bytes)
                            if (n < 0) break
                            if (have + n > e.downloadBytes) throw DownloadRejected("Model host sent more data than the verified release")
                            if (available() < 8_000_000) throw DownloadRejected("Storage became full. Free space and retry.")
                            output.write(bytes, 0, n); have += n
                            val now = System.currentTimeMillis()
                            if (now - last >= 500) { progress(have, e.downloadBytes, "Downloading"); last = now }
                        }
                        output.fd.sync()
                    }
                }
                if (have != e.downloadBytes) throw IOException("Download interrupted. It will resume when the connection returns.")
                verify(e, part, progress)
                return@coroutineScope
            }
            throw DownloadRejected("Download redirect failed")
        } finally { conn?.disconnect(); activeConnection.set(null); cancellationWatcher.cancel() }
    }

    suspend fun verify(e: ModelCatalog.Entry, part: File, progress: suspend (Long, Long, String) -> Unit) {
        progress(part.length(), e.downloadBytes, "Verifying SHA-256")
        if (part.length() != e.downloadBytes) throw DownloadRejected("Incomplete model file")
        val digest = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer); if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(e.sha256, true)) { part.delete(); throw DownloadRejected("Checksum verification failed. The damaged file was removed; retry the download.") }
    }

    /** Same filesystem, atomic publication. Existing installation survives a failed move. */
    suspend fun publish(e: ModelCatalog.Entry, part: File, directory: File) {
        currentCoroutineContext().ensureActive()
        if (part.length() != e.installedBytes) throw DownloadRejected("Installed model size is incorrect")
        val target = File(directory, e.target)
        Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        File(directory, e.target + ".verified").writeText("${e.sha256}\n${e.installedBytes}\n")
    }
}
