package ai.sahu.heysahu.core

import ai.sahu.heysahu.BuildConfig
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Debug builds: "dbg › Share test log". Only this app's own log lines for the Sahu tags plus crash reports, and
 * device model / Android version / BrainTier / app version. No audio files or settings export. Debug logs can contain transcribed text, model output, tool arguments and memory suggestions; review before sharing.
 */
object TestLog {
    /** Android only lets an app read its own process's log, so nothing from other apps can end up in here. */
    private val FILTER = listOf("SahuWake:V", "SahuVoice:V", "SahuBrain:V", "AndroidRuntime:E", "*:S")

    suspend fun share(context: Context) {
        if (!BuildConfig.DEBUG) return
        val file = withContext(Dispatchers.IO) { write(context) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.logs", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "HeySahu test log ${BuildConfig.VERSION_NAME}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share test log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun write(context: Context): File {
        val profile = DeviceProfile.read(context)
        val log = try {
            val p = ProcessBuilder(listOf("logcat", "-d", "-v", "time") + FILTER).redirectErrorStream(true).start()
            p.inputStream.bufferedReader().use { it.readText() }.also { p.waitFor() }
        } catch (e: Exception) {
            "(could not read the log: ${e.javaClass.simpleName})"
        }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val dir = File(context.cacheDir, "logs").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // keep only the newest
        return File(dir, "heysahu-test-log-$stamp.txt").apply {
            writeText(
                buildString {
                    appendLine("HeySahu test log")
                    appendLine("App version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.APPLICATION_ID}")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                    appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                    appendLine("BrainTier: ${profile.tier} (RAM %.1f GB, ${profile.abi})".format(profile.totalRamGb))
                    appendLine("Created: $stamp")
                    appendLine("----")
                    append(log)
                    appendLine("\n--- Lifecycle / previous exit evidence ---")
                    append(CrashJournal.read(context))
                }
            )
        }
    }
}
