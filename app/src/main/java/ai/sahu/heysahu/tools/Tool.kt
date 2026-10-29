package ai.sahu.heysahu.tools

/** LOW: run and report. MEDIUM: say what's about to happen, then run (tap the mic to cancel). HIGH: confirm card + yes/no. */
enum class Risk { LOW, MEDIUM, HIGH }

data class ToolParam(val name: String, val description: String, val required: Boolean = true)

/** A request to run [name] with string [args] (from the rule parser or the LLM). */
data class ToolCall(val name: String, val args: Map<String, String> = emptyMap())

/** [ok] = it really happened. [speech] is exactly what Sahu says; it never claims success when [ok] is false. */
data class ToolResult(val ok: Boolean, val speech: String)

/** Shown for HIGH-risk actions until the user says or taps yes / no. */
data class ConfirmCard(val title: String, val detail: String, val kind: Kind) {
    enum class Kind { CALL, MESSAGE }
}

/** What a tool will do with the given args, decided before anything runs. */
sealed interface Plan {
    /** [summary]: one line of what will happen ("Setting an alarm for 7:00 AM"). [card]: for HIGH risk. */
    class Ready(val summary: String, val card: ConfirmCard? = null, val execute: suspend () -> ToolResult) : Plan

    /** Several matches (e.g. contacts): ask [question]; each option carries the args to retry with. */
    class Choose(val question: String, val options: List<Option>) : Plan {
        data class Option(val label: String, val args: Map<String, String>)
    }

    class NeedsPermission(val permission: String, val why: String) : Plan
    class Fail(val speech: String) : Plan
}

interface Tool {
    /** snake_case, used for function calling. */
    val name: String
    val description: String
    val parameters: List<ToolParam>
    val risk: Risk

    /** Resolve args (look up contacts, parse times…) without side effects. */
    suspend fun prepare(args: Map<String, String>): Plan
}

class ToolRegistry(val tools: List<Tool>) {
    private val byName = tools.associateBy { it.name }
    operator fun get(name: String): Tool? = byName[name]
}
