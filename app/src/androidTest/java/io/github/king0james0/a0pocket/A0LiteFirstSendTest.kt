package io.github.king0james0.a0pocket

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import kotlinx.coroutines.runBlocking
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

    /** E1: with no model, the first message of a new chat ended with no reply and no reason (0.3.0, twice of three). */
    @Test fun withNoModelTheFirstMessageSaysWhy() {
        val root = A0Lite.root(app).apply { mkdirs() }
        java.io.File(root, ".env").delete()
        // a model was used and then removed: A0 Lite's own file still names it (James's phone, 2026-12-22)
        java.io.File(root, "config.json").writeText(LiteModel.configure(kotlinx.serialization.json.JsonObject(emptyMap()),
            LiteModel.Choice(LiteModel.Kind.PHONE, "https://127.0.0.1:9/v1", "Qwen3.5 0.8B", "")).toString())
        LiteModel.clear()
        ConfigManager.liteMode = true
        ConfigManager.agree(FirstStartText.VERSION)
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        repeat(3) { n ->
            runBlocking { LiteLink.restart() }
            ActivityScenario.launch(MainActivity::class.java).use {
                ui.waitUntil(60_000) { has(hasText("Message")) }
                ui.onNodeWithText("Message").performTextInput("hello $n")
                ui.waitForIdle()
                ui.onNodeWithText("Send").performClick()
                wait("the opened chat", 60_000) { has(hasText("hello $n") and !hasSetTextAction()) && !has(hasText("Starting A0 Lite")) }
                wait("why there is no reply", 20_000) { has(hasText("No model is set. Open Settings, then \"Model for A0 Lite\", and choose one.")) }
                Thread.sleep(2_000)                                  // a later read of the chat must not wipe it
                assertTrue("the reason stays", has(hasText("No model is set.", substring = true)))
            }
        }
    }

    /**
     * James's phone, 2026-12-23: "each time i tried to make a third send prompt, switch over to another chat, the third
     * chat would disappear". He sends in a new chat that must wait, goes to another chat, and finds it in the list.
     */
    @Test fun aNewChatThatWaitsIsThereWhenHeComesBack() {
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        ConfigManager.liteMode = true
        ConfigManager.agree(FirstStartText.VERSION)
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val small = java.io.File(A0Lite.root(app), "extensions/zz_small.py")
        val works = runBlocking {
            LiteLink.restart()
            small.apply { parentFile!!.mkdirs() }.writeText("from extensions import pocket\npocket.WINDOW = 32768\n")
            LiteBackend.send(null, "slow long one", emptyList()).contextId
        }
        try {
            small.delete()
            LiteModel.save(LiteModel.Choice(LiteModel.Kind.PHONE, "", "Qwen3.5 0.8B", ""))
            ConfigManager.activeChatContext = ""
            ActivityScenario.launch(MainActivity::class.java).use {
                fun rows(text: String) = hasText(text, substring = true) and !hasSetTextAction()
                fun drawer() { ui.waitForIdle(); ui.onNodeWithContentDescription("Open chats").performClick(); wait("the drawer", 10_000) { has(hasText("Recent")) } }
                for (text in listOf("waits one", "waits two", "waits three")) {
                    wait("the message box", 60_000) { has(hasText("Message")) }
                    ui.onNodeWithText("Message").performTextInput(text)
                    ui.waitForIdle()
                    ui.onNodeWithText("Send").performClick()
                    wait("the sentence", 10_000) { has(hasText(LiteLink.PHONE_WAITS)) }
                    drawer()
                    wait("\"$text\" in the list while it waits", 10_000) { has(hasText("Waiting: $text")) }
                    ui.onAllNodes(rows("slow long one")).onLast().performClick()          // he goes to the chat that works
                    wait("the other chat", 10_000) { !has(hasText(LiteLink.PHONE_WAITS)) }
                    drawer(); ui.onNodeWithText("New chat").performClick()
                    wait("an empty new chat", 10_000) { has(hasText("Type a message to start this chat.")) }
                }
                drawer(); ui.onNodeWithText("Waiting: waits one").performClick()
                wait("its message and why it waits", 10_000) { has(hasText("waits one")) && has(hasText(LiteLink.PHONE_WAITS)) }
                val third = LiteLink.chats().single { it.name == "Waiting: waits three" }.id
                runBlocking { ChatsHub.delete(third) }                                         // its message goes with it
                assertTrue("the first chat was not touched", LiteLink.running(works))
                LiteLink.use(LiteModel.Choice(LiteModel.Kind.OWN, stub.url, "stub-1", ""), null)
                wait("the answer", 90_000) { has(rows("The tool said")) }
                drawer()
                wait("both without \"Waiting\"", 60_000) { has(hasText("waits one")) && has(hasText("waits two")) && !has(rows("Waiting: ")) }
                assertTrue("the deleted one did not come back", !has(rows("waits three")) && LiteLink.chats().none { it.id == third } && LiteLink.waits.value.isEmpty())
            }
        } finally {
            runBlocking { LiteBackend.stop(works); LiteLink.restart() }
            LiteModel.clear()
        }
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
            wait("the reply", 90_000) { LiteLink.usage.value.values.any { it.last != null } && !has(hasText("Starting A0 Lite")) }   // the chat opened and answered
            assertTrue("the message is in the opened chat", has(hasText(text) and !hasSetTextAction()))
            assertTrue("the start row is gone", !has(hasText("Starting A0 Lite")))
        }
    }
}
