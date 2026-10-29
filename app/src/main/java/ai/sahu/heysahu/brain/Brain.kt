package ai.sahu.heysahu.brain

import ai.sahu.heysahu.core.BrainTier
import ai.sahu.heysahu.core.DeviceProfile
import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.Flow

data class Turn(val user: String, val assistant: String)

interface Brain {
    /**
     * Streams reply text chunks. [history] = earlier completed turns, oldest first; [facts] = remembered facts to put
     * in the system prompt. Throws [BrainException] if it can't answer.
     */
    suspend fun reply(history: List<Turn>, userText: String, facts: List<String> = emptyList()): Flow<String>

    /** One-shot answer to [prompt] under [system], outside the chat (no history kept). Null if unsupported. */
    suspend fun complete(system: String, prompt: String): String? = null

    /** Stop the current generation, if any. */
    fun cancel()

    /** Optional: load heavy resources ahead of the first reply. Blocking; call off the main thread. */
    fun preload() {}
}

/** Shown in the dialog when the user has to do something (e.g. push the model file). */
data class BrainHelp(val title: String, val body: String, val command: String?)

/** [userMessage] is short enough for the status pill. */
class BrainException(val userMessage: String, val help: BrainHelp? = null, cause: Throwable? = null) : Exception(userMessage, cause)

/** Brain for this device's tier, plus the conversation history. Process-wide so they outlive the voice service. */
object Brains {
    const val MAX_HISTORY = 16

    /** Completed turns, oldest first. Main thread only. */
    val history = mutableListOf<Turn>()

    @Volatile private var brain: Brain? = null

    fun get(context: Context): Brain = brain ?: synchronized(this) {
        brain ?: create(context.applicationContext).also { brain = it }
    }

    fun preload(context: Context) {
        try {
            get(context).preload()
        } catch (e: Exception) {
            Log.i("SahuBrain", "preload skipped: ${e.message}")
        }
    }

    private fun create(context: Context): Brain {
        val tier = DeviceProfile.read(context).tier
        Log.i("SahuBrain", "tier $tier")
        // FULL_LOCAL implies a 64-bit ABI, which LiteRT-LM needs (it ships arm64-v8a and x86_64 only).
        return if (tier == BrainTier.FULL_LOCAL) LocalGemmaBrain(context) else CloudComingSoonBrain
    }
}

/** HYBRID / COMMAND_ONLY until the cloud brain lands (Step 9). */
private object CloudComingSoonBrain : Brain {
    override suspend fun reply(history: List<Turn>, userText: String, facts: List<String>): Flow<String> =
        throw BrainException("Cloud brain coming soon")

    override fun cancel() = Unit
}
