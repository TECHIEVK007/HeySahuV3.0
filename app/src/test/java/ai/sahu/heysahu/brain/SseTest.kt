package ai.sahu.heysahu.brain

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SseTest {
    @Test fun deltasDoneAndNoise() {
        val stream = """
            : OPENROUTER PROCESSING

            data: {"id":"1","choices":[{"index":0,"delta":{"role":"assistant","content":""}}]}

            data: {"id":"1","choices":[{"index":0,"delta":{"content":"Hey"}}]}

            data: {"id":"1","choices":[{"index":0,"delta":{"content":" there!"},"finish_reason":null}]}
            event: ping
            data: {"id":"1","choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}

            data: [DONE]
        """.trimIndent().lines()
        val events = stream.mapNotNull(Sse::parseLine)
        assertEquals(listOf(Sse.Event.Delta("Hey"), Sse.Event.Delta(" there!"), Sse.Event.Done), events)
    }

    @Test fun crlfAndNoSpaceAfterColon() {
        assertEquals(Sse.Event.Delta("ok"), Sse.parseLine("data:{\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\r"))
        assertEquals(Sse.Event.Done, Sse.parseLine("data: [DONE]\r"))
    }

    @Test fun errorsInTheStream() {
        assertEquals(Sse.Event.Error("Rate limit exceeded"), Sse.parseLine("""data: {"error":{"message":"Rate limit exceeded","code":429}}"""))
    }

    @Test fun garbageIsIgnored() {
        assertNull(Sse.parseLine("data: {not json"))
        assertNull(Sse.parseLine("data: {\"choices\":[]}"))
        assertNull(Sse.parseLine(""))
        assertNull(Sse.parseLine("id: 42"))
    }

    @Test fun requestBodyHasNoKeyAndPinsTheFreeModel() {
        val config = CloudConfig(CloudProvider.OPENROUTER, CloudProvider.OPENROUTER_BASE_URL, "x/y:free", "test-key-not-real")
        val body = OpenAiCompatibleBrain.requestBody(config, listOf(Turn("hi", "hello")), "how are you", facts = emptyList())
        assertFalse(body.contains("test-key-not-real"))
        assertFalse(config.toString().contains("test-key-not-real"))
        val json = JSONObject(body)
        assertEquals("x/y:free", json.getString("model"))
        assertTrue(json.getBoolean("stream"))
        assertFalse(json.getJSONObject("provider").getBoolean("allow_fallbacks"))
        val roles = (0 until json.getJSONArray("messages").length()).map { json.getJSONArray("messages").getJSONObject(it).getString("role") }
        assertEquals(listOf("system", "user", "assistant", "user"), roles)
        assertFalse(json.getJSONArray("messages").getJSONObject(0).getString("content").contains("Things you know"))
    }

    @Test fun sahuCloudBodyHasNoOpenRouterOptions() {
        val config = CloudConfig(CloudProvider.SAHU_CLOUD, "https://sahu.example.com/v1", "sahu-1", "t")
        assertFalse(JSONObject(OpenAiCompatibleBrain.requestBody(config, emptyList(), "hi", listOf("your dog is bruno"))).has("provider"))
    }
}
