package ai.sahu.heysahu.tools

import ai.sahu.heysahu.memory.MemoryText
import kotlin.coroutines.cancellation.CancellationException

/** How the agent talks to the user. Implemented by the voice pipeline; faked in tests. */
interface ActionUi {
    /** Speak [text] and wait until it's done. Returns a short error if speaking failed. */
    suspend fun say(text: String): String?
    /** Show (or with null, hide) the HIGH-risk confirm card. */
    fun showCard(card: ConfirmCard?)
    fun askPermission(permission: String, why: String)
}

/**
 * Runs tool calls under the risk rules. Main thread only; holds at most one pending question
 * (confirm a HIGH-risk action, or pick between several matches).
 */
class ActionAgent(private val registry: ToolRegistry) {
    /** [spoken]: what Sahu said (for the chat log). [listenForAnswer]: a question is pending. */
    data class Outcome(val spoken: String, val listenForAnswer: Boolean = false, val ttsError: String? = null)

    private sealed interface Pending {
        class Confirm(val tool: Tool, val plan: Plan.Ready) : Pending
        class Choose(val tool: Tool, val plan: Plan.Choose) : Pending
    }

    private var pending: Pending? = null

    fun clearPending(ui: ActionUi) {
        if (pending is Pending.Confirm) ui.showCard(null)
        pending = null
    }

    /** Answer to a question the agent asked; null if nothing is pending or [text] isn't an answer (handle it normally). */
    suspend fun answerPending(text: String, ui: ActionUi): Outcome? {
        val p = pending ?: return null
        pending = null
        return when (p) {
            is Pending.Confirm -> {
                ui.showCard(null)
                when (MemoryText.answer(text)) {
                    true -> execute(p.plan, ui, announce = false)
                    false -> say(ui, "Okay, I won't.")
                    null -> null
                }
            }
            is Pending.Choose -> {
                val choice = pick(text, p.plan.options)
                when {
                    choice != null -> handle(p.tool, prepare(p.tool, choice.args), ui)
                    MemoryText.answer(text) == false -> say(ui, "Okay, never mind.")
                    else -> null
                }
            }
        }
    }

    /** Rule-based routing; null when no rule matches. */
    suspend fun handleRules(text: String, ui: ActionUi): Outcome? = RuleParser.parse(text)?.let { run(it, ui) }

    /** Run a call from the rule parser or the LLM. */
    suspend fun run(call: ToolCall, ui: ActionUi): Outcome {
        val tool = registry[call.name] ?: return say(ui, "Sorry, I can't do that yet.")
        return handle(tool, prepare(tool, call.args), ui)
    }

    private suspend fun prepare(tool: Tool, args: Map<String, String>): Plan = try {
        tool.prepare(args)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Plan.Fail("Sorry, something went wrong with that.")
    }

    private suspend fun handle(tool: Tool, plan: Plan, ui: ActionUi): Outcome = when (plan) {
        is Plan.Fail -> say(ui, plan.speech)
        is Plan.NeedsPermission -> {
            ui.askPermission(plan.permission, plan.why)
            say(ui, "${plan.why} Please allow it in the app.")
        }
        is Plan.Choose -> {
            pending = Pending.Choose(tool, plan)
            say(ui, plan.question, listen = true)
        }
        is Plan.Ready -> when (tool.risk) {
            Risk.LOW -> execute(plan, ui, announce = false)
            Risk.MEDIUM -> execute(plan, ui, announce = true)
            Risk.HIGH -> {
                val card = plan.card ?: ConfirmCard(plan.summary, "", ConfirmCard.Kind.CALL)
                pending = Pending.Confirm(tool, plan)
                ui.showCard(card)
                say(ui, card.title, listen = true)
            }
        }
    }

    /** MEDIUM: say what's about to happen first (a mic tap during it cancels), then run. Only success is reported as done. */
    private suspend fun execute(plan: Plan.Ready, ui: ActionUi, announce: Boolean): Outcome {
        if (announce) ui.say("${plan.summary}.")?.let { return Outcome("${plan.summary}.", ttsError = it) }
        val result = try {
            plan.execute()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolResult(false, "Sorry, that didn't work.")
        }
        val prefix = if (announce) "${plan.summary}. " else ""
        // MEDIUM + success: the announcement already said it; nothing more to add.
        if (announce && result.ok && result.speech.isEmpty()) return Outcome(prefix.trim())
        return say(ui, result.speech).let { it.copy(spoken = prefix + it.spoken) }
    }

    private suspend fun say(ui: ActionUi, text: String, listen: Boolean = false): Outcome {
        val err = ui.say(text)
        return Outcome(text, listenForAnswer = listen && err == null, ttsError = err)
    }

    companion object {
        // Ordinals first: in "the second one", "second" decides, not "one".
        private val ORDINALS = listOf(setOf("first", "1st"), setOf("second", "2nd"), setOf("third", "3rd"), setOf("fourth", "4th"), setOf("fifth", "5th"))
        private val CARDINALS = listOf(setOf("one", "1"), setOf("two", "2"), setOf("three", "3"), setOf("four", "4"), setOf("five", "5"))

        /** "the second one", "mobile", "amma home" → an option; null if unclear. */
        fun pick(text: String, options: List<Plan.Choose.Option>): Plan.Choose.Option? {
            val words = Fuzzy.normalize(text).split(' ')
            if ("last" in words) return options.lastOrNull()
            for (sets in listOf(ORDINALS, CARDINALS)) {
                sets.forEachIndexed { i, set -> if (words.any { it in set }) return options.getOrNull(i) }
            }
            return Fuzzy.best(text, options, { it.label }, min = 0.6).singleOrNull()
                ?: options.singleOrNull { opt -> Fuzzy.normalize(opt.label).split(' ').any { it.length > 2 && it in words } }
        }
    }
}
