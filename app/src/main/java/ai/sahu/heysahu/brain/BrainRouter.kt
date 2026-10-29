package ai.sahu.heysahu.brain

import ai.sahu.heysahu.core.BrainTier
import ai.sahu.heysahu.core.SahuBus
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import ai.sahu.heysahu.core.SahuLog as Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlin.coroutines.cancellation.CancellationException

/**
 * Picks the brain for each reply: Gemma on device, or a cloud provider (text only).
 * Cloud failure or no first token within 10 s → Gemma, when this phone can run it. Never a paid model.
 */
class BrainRouter(
    private val context: Context,
    private val tier: BrainTier,
    /** Gemma; null on HYBRID / COMMAND_ONLY phones. */
    private val local: Brain?,
) : Brain {
    private val settings = CloudSettings.get(context)
    @Volatile private var cloud: Brain? = null
    @Volatile private var localFailed = false
    private var modelRevision = ai.sahu.heysahu.models.ModelManager.revision.value

    sealed interface Decision {
        data object Local : Decision
        data class Cloud(val provider: CloudProvider, val fallbackToLocal: Boolean) : Decision
        /** No brain can answer; [speech] is said instead (device actions still work). */
        data class Unavailable(val speech: String) : Decision
    }

    override suspend fun reply(history: List<Turn>, userText: String, facts: List<String>, tools: List<ToolSpec>): Flow<BrainOut> {
        val revision = ai.sahu.heysahu.models.ModelManager.revision.value
        if (revision != modelRevision) { localFailed = false; modelRevision = revision }
        val prefs = settings.state.value
        val configured = CloudProvider.entries.filter { settings.config(it) != null }
        return when (val d = decide(tier, prefs.mode, prefs.cloudDefault, configured, isOnline(context), !localFailed && local != null && ai.sahu.heysahu.models.ModelManager.isInstalled(context, ai.sahu.heysahu.models.ModelCatalog.GEMMA))) {
            Decision.Local -> {
                SahuBus.chatSetupRequired.value = false
                SahuBus.replySource.value = ReplySource.ON_DEVICE.label
                flow {
                    try {
                        emitAll(local!!.reply(history, userText, facts, tools))
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        if (t !is Exception && t !is LinkageError) throw t
                        localFailed = true
                        throw BrainException("Offline brain could not load. Check the model in Settings > Storage, or configure a cloud brain in Auto mode.", cause = t)
                    }
                }
            }
            is Decision.Unavailable -> {
                SahuBus.replySource.value = ReplySource.ON_DEVICE.label
                SahuBus.chatSetupRequired.value = true
                throw BrainException("Chat setup needed · open Set up chat", setupRequired = true)
            }
            is Decision.Cloud -> {
                SahuBus.chatSetupRequired.value = false
                val config = settings.config(d.provider)!!
                val brain = OpenAiCompatibleBrain(config).also { cloud = it }
                SahuBus.replySource.value = d.provider.source.label
                Log.i(TAG, "reply via ${d.provider} (${config.model}); memories ${if (prefs.shareMemories) "shared" else "withheld"}")
                // Memories stay on the phone unless the user opted in.
                val cloudFacts = if (prefs.shareMemories) facts else emptyList()
                val fallback = if (d.fallbackToLocal && local != null) suspend { local.reply(history, userText, facts, tools) } else null
                withFallback(brain.reply(history, userText, cloudFacts), fallback) { e ->
                    Log.w(TAG, "${d.provider} failed before the first token; using the on-device brain", e)
                    SahuBus.replySource.value = ReplySource.ON_DEVICE.label
                    SahuBus.notice.value = "Cloud unavailable · on device"
                }
            }
        }
    }

    /** Fact extraction etc. stay on device (Gemma only); not offered to the cloud. */
    override suspend fun complete(system: String, prompt: String): String? {
        if (localFailed || !ai.sahu.heysahu.models.ModelManager.isInstalled(context, ai.sahu.heysahu.models.ModelCatalog.GEMMA)) return null
        return try {
            local?.complete(system, prompt)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            if (t !is Exception && t !is LinkageError) throw t
            localFailed = true
            SahuBus.notice.value = "Offline model unavailable. Check Storage or configure a cloud brain."
            Log.w(TAG, "Optional local operation unavailable", t)
            null
        }
    }

    override fun cancel() {
        local?.cancel()
        cloud?.cancel()
        cloud = null
    }

    override fun preload() {
        if (!ai.sahu.heysahu.models.ModelManager.isInstalled(context, ai.sahu.heysahu.models.ModelCatalog.GEMMA)) return
        try {
            local?.preload()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            if (t !is Exception && t !is LinkageError) throw t
            localFailed = true
            Log.w(TAG, "Offline preload unavailable", t)
        }
    }

    override fun unload() {
        local?.unload()
        localFailed = false
    }

    companion object {
        private const val TAG = "SahuBrain"

        fun isOnline(context: Context): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

        const val CLOUD_FALLBACK_SPEECH = "My cloud brain didn't answer, I'll use my on-device brain."
        const val OFFLINE_SPEECH = "I'm offline right now, so I can only do things on your phone, like setting an alarm or a timer, or calling someone."
        const val NOT_SET_UP_SPEECH = "Chat is not configured. Download Gemma in Storage for offline chat, or add a provider in Settings > Brain. Phone actions still work."
        const val NO_LOCAL_SPEECH = "This phone can't run my on-device brain. Switch Brain mode to Auto in Settings to use the cloud. I can still set alarms and timers."

        /**
         * [cloud], but if it fails before emitting anything (error, or no first token in time) and [fallback] exists,
         * the fallback's reply instead. A failure mid-reply is not retried (half an answer was already spoken).
         */
        fun withFallback(cloud: Flow<BrainOut>, fallback: (suspend () -> Flow<BrainOut>)?, onFallback: (Exception) -> Unit): Flow<BrainOut> = flow {
            var started = false
            try {
                cloud.collect {
                    started = true
                    emit(it)
                }
                // A reply that ends without any text is a failure too: never speak silence.
                if (!started) throw BrainException("My cloud brain didn't answer")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (started || fallback == null) throw (e as? BrainException) ?: BrainException("Cloud brain failed", cause = e)
                onFallback(e)
                emit(BrainOut.Text("$CLOUD_FALLBACK_SPEECH "))
                emitAll(fallback())
            }
        }

        /**
         * The routing rules. [configured]: providers with complete settings. [online]: a validated network.
         * FULL_LOCAL: On device → Gemma; Auto → cloud only if a cloud default is picked; Cloud only → cloud.
         * Both fall back to Gemma when the cloud isn't reachable. Other tiers: cloud when possible, else a spoken note.
         */
        fun decide(tier: BrainTier, mode: BrainMode, cloudDefault: CloudProvider?, configured: List<CloudProvider>, online: Boolean, localInstalled: Boolean = true): Decision {
            val hasLocal = tier == BrainTier.FULL_LOCAL && localInstalled
            val pick = cloudDefault?.takeIf { it in configured }
            if (hasLocal) {
                return when (mode) {
                    BrainMode.ON_DEVICE -> Decision.Local
                    BrainMode.AUTO -> if (pick != null && online) Decision.Cloud(pick, fallbackToLocal = true) else Decision.Local
                    BrainMode.CLOUD_ONLY -> {
                        val p = pick ?: configured.firstOrNull()
                        if (p != null && online) Decision.Cloud(p, fallbackToLocal = true) else Decision.Local
                    }
                }
            }
            if (mode == BrainMode.ON_DEVICE) return Decision.Unavailable(if (tier == BrainTier.FULL_LOCAL) "Install the offline brain in Settings > Storage, or switch Brain mode to Auto and configure a cloud provider." else NO_LOCAL_SPEECH)
            val p = pick ?: configured.firstOrNull() ?: return Decision.Unavailable(NOT_SET_UP_SPEECH)
            return if (online) Decision.Cloud(p, fallbackToLocal = false) else Decision.Unavailable(OFFLINE_SPEECH)
        }
    }
}
