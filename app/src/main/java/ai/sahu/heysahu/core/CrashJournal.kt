package ai.sahu.heysahu.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File

/** Bounded local lifecycle/error evidence. Never stores utterances, exception messages or provider keys. */
object CrashJournal {
    private var directory: File? = null
    private var hooked = false
    @Synchronized fun install(context: Context) {
        directory = File(context.cacheDir, "diagnostics").apply { mkdirs() }
        if (!hooked) {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            if (previous != null) {
                Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                    record("uncaught", error)
                    previous.uncaughtException(thread, error) // evidence only; never pretend a fatal crash recovered
                }
                hooked = true
            }
        }
        mark("application start")
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                context.getSystemService(ActivityManager::class.java)
                    .getHistoricalProcessExitReasons(context.packageName, 0, 3).forEach {
                        mark("previous exit reason=${it.reason} status=${it.status} timestamp=${it.timestamp}")
                    }
            } catch (_: Exception) { mark("previous exit evidence unavailable") }
        }
    }
    @Synchronized fun mark(stage: String) { append("${System.currentTimeMillis()} $stage\n") }
    @Synchronized fun record(stage: String, error: Throwable) {
        val trace = generateSequence(error) { it.cause }.take(4).joinToString("\n") { t ->
            t.javaClass.name + "\n" + t.stackTrace.take(20).joinToString("\n") { "  at $it" }
        }
        append("${System.currentTimeMillis()} $stage\n$trace\n")
    }
    private fun append(text: String) {
        try {
            val file = directory?.let { it.mkdirs(); File(it, "lifecycle.log") } ?: return
            if (file.length() > 64 * 1024) file.writeText(file.readText().takeLast(32 * 1024))
            file.appendText(text.take(8192))
        } catch (_: Exception) { /* diagnostics must not cause another failure */ }
    }
    @Synchronized fun read(context: Context): String = try {
        File(context.cacheDir, "diagnostics/lifecycle.log").takeIf { it.isFile }?.readText().orEmpty().takeLast(64 * 1024)
    } catch (_: Exception) { "Diagnostic file unavailable" }
}

/** Only recover errors whose operation can be abandoned; cancellation and VM failures retain their semantics. */
inline fun recoverOperation(stage: String, onFailure: (String) -> Unit, block: () -> Unit) {
    try { block() }
    catch (c: kotlinx.coroutines.CancellationException) { throw c }
    catch (t: Throwable) {
        if (t !is Exception && t !is LinkageError) throw t
        CrashJournal.record(stage, t)
        onFailure(if (t is SecurityException) "Microphone access changed. Check Android app permissions." else if (stage.contains("stop")) "Listening did not stop cleanly. Use Stop in the notification and share the diagnostic log." else "Listening could not start. Please retry or share the diagnostic log.")
    }
}
