package ai.sahu.heysahu.core

import ai.sahu.heysahu.brain.Brains
import android.content.Context
import android.os.Handler
import android.os.Looper
import ai.sahu.heysahu.core.SahuLog as Log
import kotlin.concurrent.thread

/** Process-wide app visibility, plus unloading Gemma when the app has been idle in the background. Main thread. */
object AppState {
    /** True while MainActivity is started (visible). Activities may only be launched from here then. */
    @Volatile var foreground = false
        private set

    const val BRAIN_IDLE_UNLOAD_MS = 10 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private val unload = Runnable {
        val ctx = appContext ?: return@Runnable
        if (!foreground && !SahuBus.wakeRunning.value) {
            Log.i("SahuBrain", "app in background ${BRAIN_IDLE_UNLOAD_MS / 60_000} min with no wake listening: unloading the model")
            thread(name = "sahu-brain-unload") { Brains.get(ctx).unload() }
        }
    }

    fun setForeground(context: Context, visible: Boolean) {
        appContext = context.applicationContext
        foreground = visible
        reschedule()
    }

    /** Call when foreground or wake listening changes: (re)arms the unload timer only while both are off. */
    fun reschedule() {
        main.removeCallbacks(unload)
        if (!foreground && !SahuBus.wakeRunning.value) main.postDelayed(unload, BRAIN_IDLE_UNLOAD_MS)
    }
}
