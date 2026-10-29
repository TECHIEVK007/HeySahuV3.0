package ai.sahu.heysahu.brain

import android.content.Context
import android.os.SystemClock
import ai.sahu.heysahu.core.SahuLog as Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.tool
import org.json.JSONArray
import org.json.JSONObject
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
    /** Facts in [conversation]'s system prompt. */
    private var factsInPrompt = emptyList<String>()
    /** Tool names declared in [conversation]. */
    private var toolsInConversation = emptyList<String>()
    /** Cleared if the model/runtime rejects tool declarations; we then chat without function calling. */
    @Volatile private var toolsSupported = true
    @Volatile private var dirty = false
    private var unloaded = false

    private val modelFile: File get() = File(ai.sahu.heysahu.models.ModelManager.dir(context), MODEL_FILE)

    override fun preload() {
        synchronized(lock) { ensureEngine() }
    }

    override suspend fun reply(history: List<Turn>, userText: String, facts: List<String>, tools: List<ToolSpec>): Flow<BrainOut> {
        val conv = withContext(Dispatchers.IO) {
            synchronized(lock) { conversationFor(ensureEngine(), history, facts, tools) }
        }
        val start = SystemClock.elapsedRealtime()
        var firstAt = 0L
        var chunks = 0
        val text = StringBuilder()
        return conv.sendMessageAsync(Message.user(userText))
            .map { m ->
                val call = m.toolCalls.firstOrNull()
                if (call != null) {
                    Log.i(TAG, "tool call: ${call.name} ${call.arguments}")
                    dirty = true // the conversation now ends in an unanswered tool call; rebuild next turn
                    BrainOut.Call(call.name, call.arguments.mapValues { it.value.toString() })
                } else {
                    BrainOut.Text(m.toString())
                }
            }
            .onEach {
                if (firstAt == 0L) {
                    firstAt = SystemClock.elapsedRealtime()
                    Log.i(TAG, "time to first token ${firstAt - start} ms")
                }
                chunks++
                if (it is BrainOut.Text) text.append(it.text)
            }
            .onCompletion { cause ->
                if (cause == null && !dirty) {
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

    override suspend fun complete(system: String, prompt: String): String? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val engine = ensureEngine()
            val config = ConversationConfig(systemInstruction = Contents.of(system), maxOutputToken = 48)
            val conv = try {
                engine.createConversation(config)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Exception) {
                // The engine may allow only one live conversation: drop the chat one (rebuilt from history next turn).
                Log.w(TAG, "second conversation refused; closing the chat conversation", t)
                runCatching { conversation?.close() }
                conversation = null
                dirty = true
                engine.createConversation(config)
            }
            val t0 = SystemClock.elapsedRealtime()
            try {
                conv.sendMessage(Message.user(prompt)).toString().also {
                    Log.i(TAG, "one-shot answer in ${SystemClock.elapsedRealtime() - t0} ms: ${it.take(80)}")
                }
            } finally {
                runCatching { conv.close() }
            }
        }
    }

    override fun unload() {
        synchronized(lock) {
            val e = engine ?: return
            runCatching { conversation?.close() }
            runCatching { e.close() }
            conversation = null
            engine = null
            inConversation.clear()
            factsInPrompt = emptyList()
            toolsInConversation = emptyList()
            dirty = false
            unloaded = true
            Log.i(TAG, "model unloaded")
        }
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
        if (unloaded) Log.i(TAG, "reloading model after idle unload")
        val (e, backend) = try {
            init(file, Backend.GPU()) to "GPU"
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) { // no OpenCL / unsupported GPU / driver issue
            if (t !is Exception && t !is LinkageError) throw t
            Log.w(TAG, "GPU backend failed, falling back to CPU", t)
            try {
                init(file, Backend.CPU()) to "CPU"
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t2: Throwable) {
                if (t2 !is Exception && t2 !is LinkageError) throw t2
                throw BrainException("Brain failed to load", cause = t2)
            }
        }
        Log.i(TAG, "model loaded on $backend in ${SystemClock.elapsedRealtime() - t0} ms (${file.length() / 1_000_000} MB)")
        engine = e
        unloaded = false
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

    /**
     * Reuse the live conversation if it already holds [history] and exactly [facts]; otherwise rebuild it
     * from the last [MAX_TURNS] with [facts] in the system prompt. Most turns match no new facts, so the KV cache
     * usually survives.
     */
    private fun conversationFor(engine: Engine, history: List<Turn>, facts: List<String>, tools: List<ToolSpec>): Conversation {
        val live = conversation
        val toolNames = if (toolsSupported) tools.map { it.name } else emptyList()
        val inSync = !dirty && ConversationContext.matches(inConversation, history, factsInPrompt, facts) &&
            toolsInConversation == toolNames
        if (live != null && inSync && inConversation.size < REBUILD_AT) return live

        runCatching { live?.close() }
        inConversation.clear()
        inConversation += history.takeLast(MAX_TURNS)
        fun config(withTools: Boolean) = ConversationConfig(
            systemInstruction = Contents.of(Persona.system(facts)),
            initialMessages = inConversation.flatMap { listOf(Message.user(it.user), Message.model(it.assistant)) },
            tools = if (withTools) tools.map { tool(OpenApiSpec(it)) } else emptyList(),
            automaticToolCalling = false, // we run tools ourselves, under the risk rules
            maxOutputToken = MAX_OUTPUT_TOKENS,
        )
        val conv = try {
            engine.createConversation(config(toolNames.isNotEmpty()))
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Exception) {
            if (toolNames.isEmpty()) throw t
            Log.w(TAG, "tool declarations rejected; continuing without function calling", t)
            toolsSupported = false
            engine.createConversation(config(false))
        }
        toolsInConversation = if (toolsSupported) toolNames else emptyList()
        Log.i(TAG, "new conversation with ${inConversation.size} past turns, ${facts.size} facts")
        factsInPrompt = facts.toList()
        conversation = conv
        dirty = false
        return conv
    }

    private fun missingModelHelp(file: File) = if (!ai.sahu.heysahu.BuildConfig.DEBUG) BrainHelp(
        title = "Offline brain unavailable",
        body = "Open Settings > Storage to check the offline model. Downloads are disabled until hosting is configured. You can configure a cloud brain in Settings > Brain and use Auto mode.",
        command = null,
    ) else BrainHelp(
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

/** A [ToolSpec] as LiteRT-LM's OpenAPI-style function description. Never executed here (automaticToolCalling = false). */
private class OpenApiSpec(private val spec: ToolSpec) : OpenApiTool {
    override fun getToolDescriptionJsonString(): String = JSONObject()
        .put("name", spec.name)
        .put("description", spec.description)
        .put(
            "parameters",
            JSONObject()
                .put("type", "object")
                .put("properties", JSONObject().apply {
                    spec.params.forEach { (n, d, _) -> put(n, JSONObject().put("type", "string").put("description", d)) }
                })
                .put("required", JSONArray(spec.params.filter { it.third }.map { it.first })),
        )
        .toString()

    override fun execute(paramsJsonString: String): String = """{"error":"run by the app, not the model"}"""
}
