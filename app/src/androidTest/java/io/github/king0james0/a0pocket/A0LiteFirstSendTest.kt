package io.github.king0james0.a0pocket

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * R9 (James's phone: "pressing the send button has a delay"): the first message of a new A0 Lite chat waited 8.8 s on
 * the rig, the text still in the box, while A0 Lite started. Now the box empties and the message shows as a bubble
 * while "Starting A0 Lite" is on the screen, so before the chat exists; then the chat opens and the reply comes. (An
 * app log put the bubble on screen 0.15 to 0.22 s after the tap; the compose test tools cannot time it, as they wait
 * for the working row's moving bar to stop.)
 */
@RunWith(AndroidJUnit4::class)
class A0LiteFirstSendTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val stub = StubModel(delayMs = 2_000)

    @After fun tearDown() = stub.close()

    private fun has(m: SemanticsMatcher) = runCatching { ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)

    private fun wait(what: String, ms: Long, ok: () -> Boolean) {
        if (runCatching { ui.waitUntil(ms, ok) }.isSuccess) return
        val dir = java.io.File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { b ->
            java.io.File(dir, "r9-failed.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        throw AssertionError("not seen in ${ms / 1000} s: $what")
    }

    @Test fun theFirstMessageShowsBeforeTheChatIsMade() {
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        ConfigManager.liteMode = true
        ConfigManager.agree(FirstStartText.VERSION)
        ConfigManager.commandMode = ConfigManager.CommandMode.FREE
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        ActivityScenario.launch(MainActivity::class.java).use {
            val text = "first send hello"
            ui.waitUntil(60_000) { has(hasText("Message")) }
            ui.onNodeWithText("Message").performTextInput(text)
            ui.waitForIdle()
            ui.onNodeWithText("Send").performClick()
            wait("the bubble while A0 Lite starts", 5_000) {
                has(hasText("Starting A0 Lite")) && has(hasText(text) and !hasSetTextAction()) && !has(hasText(text) and hasSetTextAction())
            }
            wait("the reply", 90_000) { has(hasText("Tokens:", substring = true)) }      // the chat opened and answered
            assertTrue("the message is in the opened chat", has(hasText(text) and !hasSetTextAction()))
            assertTrue("the start row is gone", !has(hasText("Starting A0 Lite")))
        }
    }
}
