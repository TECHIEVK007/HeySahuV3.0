package ai.sahu.heysahu.tools

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionAgentTest {
    private class FakeUi : ActionUi {
        val said = mutableListOf<String>()
        val cards = mutableListOf<ConfirmCard?>()
        val permissions = mutableListOf<String>()
        override suspend fun say(text: String): String? { said += text; return null }
        override fun showCard(card: ConfirmCard?) { cards += card }
        override fun askPermission(permission: String, why: String) { permissions += permission }
    }

    private class FakeTool(
        override val name: String,
        override val risk: Risk,
        val result: ToolResult = ToolResult(true, "Done it."),
        val plan: ((Map<String, String>, FakeTool) -> Plan)? = null,
    ) : Tool {
        override val description = name
        override val parameters = emptyList<ToolParam>()
        var runs = 0
        val runArgs = mutableListOf<Map<String, String>>()
        override suspend fun prepare(args: Map<String, String>): Plan = plan?.invoke(args, this)
            ?: Plan.Ready("Doing $name", ConfirmCard("Do $name?", "", ConfirmCard.Kind.CALL)) { runs++; runArgs += args; result }
    }

    private val low = FakeTool("low", Risk.LOW)
    private val medium = FakeTool("medium", Risk.MEDIUM, ToolResult(true, ""))
    private val high = FakeTool("high", Risk.HIGH, ToolResult(true, "I've opened the dialer."))
    private val failing = FakeTool("failing", Risk.MEDIUM, ToolResult(false, "There's no clock app."))
    private val agent = ActionAgent(ToolRegistry(listOf(low, medium, high, failing)))
    private val ui = FakeUi()

    @Test fun lowRunsImmediatelyAndReportsResult() = runBlocking {
        val o = agent.run(ToolCall("low"), ui)
        assertEquals(1, low.runs)
        assertEquals(listOf("Done it."), ui.said)
        assertFalse(o.listenForAnswer)
    }

    @Test fun mediumAnnouncesFirstThenRuns() = runBlocking {
        agent.run(ToolCall("medium"), ui)
        assertEquals(1, medium.runs)
        assertEquals(listOf("Doing medium."), ui.said) // the announcement; nothing claimed beyond it
    }

    @Test fun failureIsNeverReportedAsDone() = runBlocking {
        val o = agent.run(ToolCall("failing"), ui)
        assertEquals(listOf("Doing failing.", "There's no clock app."), ui.said)
        assertTrue(o.spoken.endsWith("There's no clock app."))
    }

    @Test fun highWaitsForYes() = runBlocking {
        val o = agent.run(ToolCall("high"), ui)
        assertEquals(0, high.runs)
        assertTrue(o.listenForAnswer)
        assertEquals("Do high?", ui.cards.single()?.title)

        val yes = agent.answerPending("yes please", ui)!!
        assertEquals(1, high.runs)
        assertNull(ui.cards.last()) // card dismissed
        assertEquals("I've opened the dialer.", yes.spoken)
    }

    @Test fun highNoOrUnrelatedNeverRuns() = runBlocking {
        agent.run(ToolCall("high"), ui)
        assertEquals("Okay, I won't.", agent.answerPending("no", ui)!!.spoken)
        assertEquals(0, high.runs)

        agent.run(ToolCall("high"), ui)
        assertNull(agent.answerPending("what's the weather", ui)) // not an answer → handled as a new message
        assertNull(agent.answerPending("yes", ui)) // and the question is gone
        assertEquals(0, high.runs)
    }

    @Test fun severalMatchesAskWhichOne() = runBlocking {
        val contact = FakeTool("call", Risk.HIGH, ToolResult(true, "Dialer open.")) { args, self ->
            if (args["number"] == null) {
                Plan.Choose(
                    "I found 2: Amma, mobile and Amma, home. Which one?",
                    listOf(
                        Plan.Choose.Option("Amma mobile", mapOf("number" to "111")),
                        Plan.Choose.Option("Amma home", mapOf("number" to "222")),
                    ),
                )
            } else {
                Plan.Ready("Call Amma", ConfirmCard("Call Amma?", args["number"]!!, ConfirmCard.Kind.CALL)) {
                    self.runs++; self.runArgs += args; self.result
                }
            }
        }
        val a = ActionAgent(ToolRegistry(listOf(contact)))
        assertTrue(a.run(ToolCall("call", mapOf("name" to "amma")), ui).listenForAnswer)
        a.answerPending("the second one", ui) // → confirm card for 222
        assertEquals("222", ui.cards.last()?.detail)
        assertEquals(0, contact.runs)
        a.answerPending("yes", ui)
        assertEquals(listOf(mapOf("number" to "222")), contact.runArgs)
    }

    @Test fun permissionIsAskedNotAssumed() = runBlocking {
        val needs = FakeTool("needs", Risk.HIGH) { _, _ -> Plan.NeedsPermission("android.permission.READ_CONTACTS", "I need your contacts.") }
        val a = ActionAgent(ToolRegistry(listOf(needs)))
        a.run(ToolCall("needs"), ui)
        assertEquals(listOf("android.permission.READ_CONTACTS"), ui.permissions)
        assertEquals(0, needs.runs)
    }

    @Test fun unknownToolAndCrashesAreHandled() = runBlocking {
        assertEquals("Sorry, I can't do that yet.", agent.run(ToolCall("nope"), ui).spoken)
        val boom = FakeTool("boom", Risk.LOW) { _, _ -> error("broken") }
        assertEquals("Sorry, something went wrong with that.", ActionAgent(ToolRegistry(listOf(boom))).run(ToolCall("boom"), ui).spoken)
    }

    @Test fun pickingOptions() {
        val opts = listOf(Plan.Choose.Option("Amma mobile", emptyMap()), Plan.Choose.Option("Amma home", emptyMap()))
        assertEquals(opts[0], ActionAgent.pick("the first one", opts))
        assertEquals(opts[1], ActionAgent.pick("home", opts))
        assertEquals(opts[1], ActionAgent.pick("last", opts))
        assertNull(ActionAgent.pick("amma", opts)) // still ambiguous
    }
}
