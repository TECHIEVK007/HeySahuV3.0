package ai.sahu.heysahu.core

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Read system state, not the last permission-dialog result. Notification channel blocks count too. */
data class SetupPermissions(val microphone: Boolean, val notifications: Boolean) {
    companion object {
        fun read(context: Context): SetupPermissions {
            val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val runtime = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel("wake")
            return SetupPermissions(mic, runtime && NotificationManagerCompat.from(context).areNotificationsEnabled() && channel?.importance != NotificationManager.IMPORTANCE_NONE)
        }
    }
}

data class OnboardingDraft(val step: Int = 0, val name: String = "", val rememberName: Boolean = false, val keepWake: Boolean = false) {
    val nameError: String? get() = when {
        name.isBlank() -> if (rememberName) "Enter your name or turn off Remember my name." else null
        name.trim().length > 60 -> "Use a name of 60 characters or fewer."
        name.any { it.isISOControl() } || name.none { it.isLetter() } -> "Enter a name containing letters."
        else -> null
    }
    fun next() = copy(step = (step + 1).coerceAtMost(5))
    fun back() = copy(step = (step - 1).coerceAtLeast(0))
    val canSkip get() = step >= 3
}

/** Draft survives cold restarts; shares the preferences cleared by Delete all data. No memory saved here. */
class OnboardingDraftStore(context: Context) {
    private val prefs = context.getSharedPreferences(SahuPrefs.FILE, Context.MODE_PRIVATE)
    fun load() = OnboardingDraft(prefs.getInt("setup_step", 0).coerceIn(0, 5), prefs.getString("setup_name", "").orEmpty(), prefs.getBoolean("setup_remember", false), prefs.getBoolean("setup_keep", false))
    fun save(d: OnboardingDraft) { prefs.edit().putInt("setup_step", d.step).putString("setup_name", d.name).putBoolean("setup_remember", d.rememberName).putBoolean("setup_keep", d.keepWake).apply() }
    fun clear() { prefs.edit().remove("setup_step").remove("setup_name").remove("setup_remember").remove("setup_keep").apply() }
}

enum class OfflineSetup { UNSUPPORTED, INSTALLED, DOWNLOADABLE, UNAVAILABLE }
fun offlineSetup(tier: BrainTier, installed: Boolean, configured: Boolean): OfflineSetup = when {
    tier != BrainTier.FULL_LOCAL -> OfflineSetup.UNSUPPORTED
    installed -> OfflineSetup.INSTALLED
    configured -> OfflineSetup.DOWNLOADABLE
    else -> OfflineSetup.UNAVAILABLE
}

/** Explicit test consent is separate from permission and from background-listening consent. Main thread. */
class WakeDemoController(private val setWake: (Boolean) -> Unit, private val setDemo: (Boolean) -> Unit) {
    var testing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var foreground by mutableStateOf(false)
    private var microphone = false
    private var onStep = false
    private var keep = false
    private var requested = false
    private var completed = false
    val activeTest get() = testing && foreground && onStep && microphone
    fun complete(mic: Boolean = microphone, keepListening: Boolean = keep) {
        // One transition: do not queue STOP then START against the same Android service.
        microphone = mic; keep = keepListening; completed = true; testing = false; onStep = false
        sync()
    }
    fun configure(mic: Boolean, stepActive: Boolean, keepListening: Boolean) {
        if (keep != keepListening) error = null
        microphone = mic; onStep = stepActive; keep = keepListening
        if (!mic || !stepActive) testing = false
        sync()
    }
    fun foreground(visible: Boolean) { foreground = visible; sync() }
    fun test(on: Boolean) { error = null; testing = on && microphone && onStep; sync() }
    fun failed(message: String) { testing = false; error = message; setDemo(false); safeStop() }
    fun dispose() { testing = false; foreground = false; sync() }
    private fun sync() {
        val demo = activeTest
        setDemo(demo)
        val wanted = microphone && (demo || (keep && completed))
        if (wanted && !requested && foreground && error == null) {
            try { setWake(true); requested = true; error = null }
            catch (c: kotlinx.coroutines.CancellationException) { throw c }
            catch (_: Exception) { error = "Cannot start listening. Check microphone access and try again."; testing = false; setDemo(false) }
        } else if (!wanted && requested) { safeStop() }
    }
    private fun safeStop() {
        requested = false
        try { setWake(false) }
        catch (c: kotlinx.coroutines.CancellationException) { throw c }
        catch (e: Exception) {
            CrashJournal.record("wake stop dispatch", e)
            error = "Could not confirm listening stopped. Use Stop in the listening notification."
            setDemo(false)
        }
    }
}

fun demoMicLevel(active: Boolean, level: Float): Float = if (active && level.isFinite()) level.coerceIn(0f, 1f) else 0f

fun chatConfigured(mode: ai.sahu.heysahu.brain.BrainMode, hasLocal: Boolean, hasCloud: Boolean): Boolean =
    if (mode == ai.sahu.heysahu.brain.BrainMode.ON_DEVICE) hasLocal else hasLocal || hasCloud
