package ai.sahu.heysahu.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Non-brain user settings. */
class SahuPrefs private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("sahu_prefs", Context.MODE_PRIVATE)
    private val _followUp = MutableStateFlow(prefs.getBoolean(KEY_FOLLOW_UP, true))

    /** After Sahu speaks, listen a few seconds for a follow-up without the wake word. Default on. */
    val followUp: StateFlow<Boolean> = _followUp.asStateFlow()

    fun setFollowUp(on: Boolean) {
        prefs.edit().putBoolean(KEY_FOLLOW_UP, on).apply()
        _followUp.value = on
    }

    companion object {
        private const val KEY_FOLLOW_UP = "follow_up"
        @Volatile private var instance: SahuPrefs? = null
        fun get(context: Context): SahuPrefs = instance ?: synchronized(this) {
            instance ?: SahuPrefs(context.applicationContext).also { instance = it }
        }
    }
}
