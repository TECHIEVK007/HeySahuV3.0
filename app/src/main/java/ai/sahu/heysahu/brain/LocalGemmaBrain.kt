package ai.sahu.heysahu.brain

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import java.io.File

/** Gemma 4 E2B on device via LiteRT-LM. One engine and one conversation (KV cache) kept across turns. */
class LocalGemmaBrain(private val context: Context) : Brain {
    private val lock = Any()
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    /** Turns already inside [conversation]'s KV cache. */
    private val inConversation = mutableListOf<Turn>()
    @Volatile private var dirty = false

    private val modelFile: File get() = File(context.getExternalFilesDir("models"), MODEL_FILE)

    override fun preload() {
        synchronized(lock) { ensureEngine() }
    }

    override suspend fun reply(history: List<Turn>, userText: String): Flow<String> {
        val conv = withContext(Dispatchers.IO) {
            synchronized(lock) { conversationFor(ensureEngine(), history) }
        }
        val start = SystemClock.elapsedRealtime()
        var firstAt = 0L
        var chunks = 0
        val text = StringBuilder()
        return conv.sendMessageAsync(Message.user(userText))
            .map { it.toString() }
            .onEach {
                if (firstAt == 0L) {
                    firstAt = SystemClock.elapsedRealtime()
                    Log.i(TAG, "time to first token ${firstAt - start} ms")
                }
                chunks++
                text.append(it)
            }
            .onCompletion { cause ->
                if (cause == null) {
                    val secs = (SystemClock.elapsedRealtime() - firstAt).coerceAtLeast(1) / 1000.0
                    // Stream chunks are ~1 token each; LiteRT-LM's own counters need benchmark mode.
                    Log.i(TAG, "decode: $chunks chunks in %.2f s ≈ %.1f tokens/s".format(secs, chunks / secs))
                    synchronized(lock) { inConversation += Turn(userText, text.toString().trim()) }
                } else {
                    dirty = true // partial reply is in the KV cache; rebuild next turn
                    conv.cancelProcess()
                }
            }
            .flowOn(Dispatchers.IO)
    }

    override fun cancel() {
        dirty = true
        conversation?.cancelProcess()
    }

    private fun ensureEngine(): Engine {
        engine?.let { return it }
        val file = modelFile
        if (!file.exists()) throw BrainException("Brain model missing", missingModelHelp(file))
        val t0 = SystemClock.elapsedRealtime()
        val (e, backend) = try {
            init(file, Backend.GPU()) to "GPU"
        } catch (t: Throwable) { // no OpenCL / unsupported GPU / driver issue
            Log.w(TAG, "GPU backend failed, falling back to CPU", t)
            try {
                init(file, Backend.CPU()) to "CPU"
            } catch (t2: Throwable) {
                throw BrainException("Brain failed to load", cause = t2)
            }
        }
        Log.i(TAG, "model loaded on $backend in ${SystemClock.elapsedRealtime() - t0} ms (${file.length() / 1_000_000} MB)")
        engine = e
        return e
    }

    private fun init(file: File, backend: Backend): Engine {
        val e = Engine(EngineConfig(modelPath = file.absolutePath, backend = backend, maxNumTokens = MAX_TOKENS, cacheDir = context.cacheDir.absolutePath))
        try {
            e.initialize()
        } catch (t: Throwable) {
            runCatching { e.close() }
            throw t
        }
        return e
    }

    /** Reuse the live conversation if it already holds [history]; otherwise rebuild it from the last [MAX_TURNS]. */
    private fun conversationFor(engine: Engine, history: List<Turn>): Conversation {
        val live = conversation
        val inSync = !dirty && inConversation.lastOrNull() == history.lastOrNull()
        if (live != null && inSync && inConversation.size < REBUILD_AT) return live

        runCatching { live?.close() }
        inConversation.clear()
        inConversation += history.takeLast(MAX_TURNS)
        val conv = engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(Persona.SYSTEM_PROMPT),
                initialMessages = inConversation.flatMap { listOf(Message.user(it.user), Message.model(it.assistant)) },
                maxOutputToken = MAX_OUTPUT_TOKENS,
            )
        )
        Log.i(TAG, "new conversation with ${inConversation.size} past turns")
        conversation = conv
        dirty = false
        return conv
    }

    private fun missingModelHelp(file: File) = BrainHelp(
        title = "Brain model missing",
        body = "Sahu needs the Gemma 4 E2B model on this phone.\n\n" +
            "1. Download $MODEL_FILE (about 2.6 GB) from\n$MODEL_PAGE\n\n" +
            "2. With the phone connected over USB debugging, run:",
        command = "adb push $MODEL_FILE ${file.absolutePath}",
    )

    companion object {
        private const val TAG = "SahuBrain"
        const val MODEL_FILE = "gemma-4-E2B-it.litertlm"
        const val MODEL_PAGE = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm"
        /** Turns kept in context. */
        const val MAX_TURNS = 8
        /** Rebuild (trim back to MAX_TURNS) once the live conversation holds this many turns. */
        const val REBUILD_AT = 12
        const val MAX_TOKENS = 2048
        /** 1–3 spoken sentences; also stops a runaway reply. */
        const val MAX_OUTPUT_TOKENS = 160
    }
}
