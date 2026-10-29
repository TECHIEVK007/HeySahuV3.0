package ai.sahu.heysahu.memory

import ai.sahu.heysahu.brain.Brains
import ai.sahu.heysahu.brain.CloudSettings
import ai.sahu.heysahu.core.SahuBus
import ai.sahu.heysahu.core.SahuPrefs
import ai.sahu.heysahu.service.WakeService
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

object MemoryExport {
    /** Plain, documented JSON: version, export time, facts and conversations (timestamps as ISO-8601 UTC). */
    fun toJson(facts: List<MemoryFact>, turns: List<ConversationTurn>, exportedAt: Long): String = JSONObject()
        .put("app", "HeySahu")
        .put("version", 1)
        .put("exportedAt", iso(exportedAt))
        .put("facts", JSONArray(facts.map {
            JSONObject().put("text", it.text).put("source", it.source.name).put("createdAt", iso(it.createdAt))
                .put("lastUsedAt", it.lastUsedAt?.let(::iso) ?: JSONObject.NULL)
        }))
        .put("conversations", JSONArray(turns.map {
            JSONObject().put("time", iso(it.createdAt)).put("user", it.user).put("sahu", it.assistant)
        }))
        .toString(2)

    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()
}

/** Settings › Privacy › Delete all data. Downloaded models are kept (Settings › Storage deletes those). Main thread. */
object DataReset {
    suspend fun deleteAll(context: Context) {
        val store = MemoryStore.get(context)
        store.forgetEverything()
        store.deleteChats()
        CloudSettings.get(context).clear() // includes encrypted keys
        WakeService.setWake(context, false)
        Brains.history.clear()
        Brains.get(context).cancel()
        SahuBus.lastWake.value = null
        SahuBus.crisisHelpline.value = null
        SahuBus.confirmCard.value = null
        SahuBus.notice.value = "All data deleted"
        SahuPrefs.get(context).clear() // last: shows onboarding again
    }
}
