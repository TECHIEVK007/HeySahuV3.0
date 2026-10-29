package ai.sahu.heysahu

import ai.sahu.heysahu.core.SahuBus
import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Crash safety: a failure on one of our background threads (model loading, audio, TTS) is logged and shown as a
 * friendly notice instead of killing the app. Main-thread errors still go to the default handler (the UI's state
 * can't be trusted after one). Native crashes (signals) can't be caught from Kotlin at all.
 */
class SahuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val default = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (thread === Looper.getMainLooper().thread || !thread.name.startsWith("sahu-")) {
                default?.uncaughtException(thread, error)
                return@setDefaultUncaughtExceptionHandler
            }
            Log.e("SahuCrash", "caught on ${thread.name}", error)
            Handler(Looper.getMainLooper()).post { SahuBus.notice.value = "Something went wrong · still here" }
        }
    }
}
