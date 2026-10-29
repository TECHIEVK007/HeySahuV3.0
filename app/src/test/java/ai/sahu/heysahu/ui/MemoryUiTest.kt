package ai.sahu.heysahu.ui

import ai.sahu.heysahu.memory.*
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-320dpi")
class MemoryUiTest {
    @get:Rule val compose = createComposeRule()
    private val store get() = MemoryStore.get(ApplicationProvider.getApplicationContext<Context>())
    @Before fun reset() { runBlocking { store.forgetEverything() }; compose.mainClock.autoAdvance = true }
    private fun show() {
        compose.setContent { SahuTheme {
            CoreContent(ai.sahu.heysahu.core.SahuState.Idle, "", 0f, null, false, null, null, 0L, null, "System", Tab.You,
                onTab = {}, onTalk = {}, onToggleWake = {}, onDebugCycle = {})
        } }
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
    }
    private fun awaitText(text: String) {
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }
    @Test fun youTabShowsEmptyStateAndNavigation() {
        show(); awaitText("Nothing remembered yet.")
        compose.onNodeWithText("Memory").assertIsDisplayed()
        compose.onNodeWithText("Nothing remembered yet.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("You").assertIsDisplayed()
    }
    @Test fun youTabShowsSavedFactsAndSearch() {
        runBlocking { store.remember("you like morning walks", FactSource.USER_ASKED) }
        show(); awaitText("You like morning walks.")
        compose.onNodeWithText("You like morning walks.").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText("Search memories").performTextInput("missing")
        awaitText("No memories match")
        compose.onNodeWithText("You like morning walks.").assertDoesNotExist()
    }
    @Test fun missingChatSetupHasAnActionableHomeCard() {
        var opened = false
        compose.mainClock.autoAdvance = false
        compose.setContent { SahuTheme {
            CoreContent(ai.sahu.heysahu.core.SahuState.Idle, "", 0f, null, false, null, null, 0L, null, "System", Tab.Home,
                onTab = {}, onTalk = {}, onToggleWake = {}, onDebugCycle = {}, setupNeeded = true, onSettings = { opened = true })
        } }
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
        compose.onNodeWithText("Set up chat").assertIsDisplayed().performClick()
        assertTrue(opened)
    }

}
