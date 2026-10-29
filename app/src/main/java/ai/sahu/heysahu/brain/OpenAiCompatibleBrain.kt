package ai.sahu.heysahu.brain

import ai.sahu.heysahu.BuildConfig
import android.os.SystemClock
import ai.sahu.heysahu.core.SahuLog as Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Streaming chat completions (SSE) against any OpenAI-compatible endpoint. Text only: the user's words, the
 * persona, recent turns and (if allowed) memory facts. No tools — device actions always stay on the phone.
 */
class OpenAiCompatibleBrain(
    private val config: CloudConfig,
    private val firstTokenTimeoutMs: Long = FIRST_TOKEN_TIMEOUT_MS,
) : Brain {
    @Volatile private var connection: HttpURLConnection? = null

    override suspend fun reply(history: List<Turn>, userText: String, facts: List<String>, tools: List<ToolSpec>): Flow<BrainOut> = flow {
        // Defense in depth: settings already refuse non-free OpenRouter models.
        if (config.provider == CloudProvider.OPENROUTER && !CloudProvider.isFreeOpenRouterModel(config.model)) {
            throw BrainException("Only free OpenRouter models are allowed")
        }
        val start = SystemClock.elapsedRealtime()
        val conn = (URL(config.baseUrl.trimEnd('/') + "/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = firstTokenTimeoutMs.toInt()
            readTimeout = firstTokenTimeoutMs.toInt()
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            if (config.provider == CloudProvider.SAHU_CLOUD && config.baseUrl == BuildConfig.SAHU_CLOUD_URL) {
                // Built-in Sahu Cloud: app token + random install ID (rate limiting). Never sent to a user's own server.
                setRequestProperty("X-Sahu-Token", BuildConfig.SAHU_CLOUD_TOKEN)
                setRequestProperty("X-Sahu-Device", config.apiKey)
            } else {
                setRequestProperty("Authorization", "Bearer " + config.apiKey)
            }
            if (config.provider == CloudProvider.OPENROUTER) setRequestProperty("X-Title", "HeySahu")
        }
        connection = conn
        try {
            conn.outputStream.use { it.write(requestBody(config, history, userText, facts).toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) throw BrainException(errorMessage(code), cause = IOException("HTTP $code"))
            var first = true
            var chunks = 0
            conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    currentCoroutineContext().ensureActive()
                    // OpenRouter sends ": PROCESSING" comments that keep the socket alive; still enforce the deadline.
                    if (first && SystemClock.elapsedRealtime() - start > firstTokenTimeoutMs) throw SocketTimeoutException("no first token")
                    when (val event = Sse.parseLine(line)) {
                        Sse.Event.Done -> break
                        is Sse.Event.Error -> throw BrainException("Cloud brain error", cause = IOException(event.message))
                        is Sse.Event.Delta -> {
                            if (first) {
                                first = false
                                Log.i(TAG, "${config.provider}: first token in ${SystemClock.elapsedRealtime() - start} ms")
                            }
                            chunks++
                            emit(BrainOut.Text(event.text))
                        }
                        null -> Unit
                    }
                }
            }
            Log.i(TAG, "${config.provider}: $chunks chunks in ${SystemClock.elapsedRealtime() - start} ms")
        } finally {
            conn.disconnect()
            connection = null
        }
    }.flowOn(Dispatchers.IO)

    override fun cancel() {
        connection?.disconnect() // unblocks the read; the flow then ends with an exception the caller ignores
    }

    private fun errorMessage(code: Int) = when (code) {
        401, 403 -> "Cloud key was rejected"
        402 -> "Cloud model isn't free"
        404 -> "Cloud model not found"
        429 -> "Cloud brain is busy or today's limit is reached"
        else -> "Cloud brain error ($code)"
    }

    companion object {
        private const val TAG = "SahuCloud"
        const val FIRST_TOKEN_TIMEOUT_MS = 10_000L
        const val MAX_TOKENS = 200

        /** The JSON body. Never contains the key. */
        fun requestBody(config: CloudConfig, history: List<Turn>, userText: String, facts: List<String>): String {
            val messages = JSONArray()
            messages.put(JSONObject().put("role", "system").put("content", Persona.system(facts)))
            history.forEach {
                messages.put(JSONObject().put("role", "user").put("content", it.user))
                messages.put(JSONObject().put("role", "assistant").put("content", it.assistant))
            }
            messages.put(JSONObject().put("role", "user").put("content", userText))
            val body = JSONObject()
                .put("model", config.model)
                .put("stream", true)
                .put("max_tokens", MAX_TOKENS)
                .put("messages", messages)
            if (config.provider == CloudProvider.OPENROUTER) {
                // One explicit free model; no provider fallbacks that might route elsewhere.
                body.put("provider", JSONObject().put("allow_fallbacks", false))
            }
            return body.toString()
        }
    }
}

/** Server-sent events from chat completions, one line at a time. */
object Sse {
    sealed interface Event {
        data class Delta(val text: String) : Event
        data class Error(val message: String) : Event
        data object Done : Event
    }

    /** null for blank lines, comments, keep-alives and chunks without text (e.g. the role-only first chunk). */
    fun parseLine(line: String): Event? {
        val l = line.trimEnd('\r')
        if (!l.startsWith("data:")) return null // ": comment", "event: …", "id: …", blank
        val data = l.removePrefix("data:").trim()
        if (data.isEmpty()) return null
        if (data == "[DONE]") return Event.Done
        val json = try {
            JSONObject(data)
        } catch (e: Exception) {
            return null
        }
        json.optJSONObject("error")?.let { return Event.Error(it.optString("message", "unknown error")) }
        val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: return null
        val text = choice.optJSONObject("delta")?.optString("content", "").orEmpty()
        return if (text.isEmpty()) null else Event.Delta(text)
    }
}
