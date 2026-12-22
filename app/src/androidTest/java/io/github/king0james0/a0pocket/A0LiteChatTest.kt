package io.github.king0james0.a0pocket

import android.graphics.Bitmap
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.ChatGpt
import kotlin.concurrent.thread
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.ui.settings.LiteModelText
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * L3 on the REAL chat screen: an A0 Lite chat in the app's own bubbles, against the throwaway model ([StubModel],
 * 2 s before each answer so "Thinking" can be seen). It needs no app data: `adb shell pm clear` first.
 * Screenshots go to the app's external files folder, `s8/`. Its CONTROL: a piece that never shows fails its step.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteChatTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val stub = StubModel(delayMs = 2_000)
    private val wait = 60_000L

    @After fun tearDown() = stub.close()

    private fun waitFor(what: String, ms: Long = wait, ok: () -> Boolean) {
        if (runCatching { ui.waitUntil(ms, ok) }.isFailure) {
            shot("failed")
            throw AssertionError("not seen in ${ms / 1000} s: $what")
        }
    }
    private fun shown(text: String) = ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String, ms: Long = wait) = waitFor("\"$text\"", ms) { shown(text) }
    private fun tap(text: String) { see(text); settle(); ui.onNodeWithText(text, substring = true).performClick() }
    // a tap right after a screen or the keyboard moved was lost twice in Stage 9 (the Send button, the Unrestricted chip)
    private fun settle() { ui.waitForIdle(); Thread.sleep(500) }
    private fun back() = InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
    private fun say(text: String) { see("Message"); ui.onNodeWithText("Message").performTextInput(text); tap("Send") }

    private fun shot(name: String) {
        ui.waitForIdle()
        val dir = File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            ?.let { b -> File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun anA0LiteChatShowsInTheAppsBubbles() {
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        File(A0Lite.work(app), "marker-a0lite-l3.txt").writeText("l3")
        ConfigManager.liteMode = true
        ConfigManager.agree(FirstStartText.VERSION)                               // L4: agreed once, so the app opens on its chats
        ConfigManager.commandMode = ConfigManager.CommandMode.ASK                 // L8: the default
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        ActivityScenario.launch(MainActivity::class.java).use {
            say("list the files here")
            see("list the files here")                                    // the user's bubble
            see("A0 Lite wants to run this command"); see("$ ls; echo key-lines"); shot("s9-1-ask")   // L8: it waits
            if (shown("marker-a0lite-l3.txt")) throw AssertionError("the command ran before Allow")
            if (ui.onAllNodes(hasContentDescription("Pause")).fetchSemanticsNodes().isNotEmpty()) throw AssertionError("A0 Lite cannot pause: no Pause button")
            for (d in listOf("Add", "Record a voice note"))                  // M1: as in a server chat
                if (ui.onAllNodes(hasContentDescription(d)).fetchSemanticsNodes().isEmpty()) throw AssertionError("an A0 Lite chat does not offer $d")
            tap("Allow")
            see("Thinking"); shot("s8-1-thinking")                       // the working row, while the model reads the output
            see("The tool said")                                          // the reply, streamed into a bubble
            if (shown("Tokens: last reply")) throw AssertionError("the tokens take chat space")   // U1: only behind the small button
            tap("No model"); see(                                         // setUpLite writes A0 Lite's own config, not the app's setting
"Tokens: last reply 266 · this chat 266"); shot("s8-2-reply")   // L9
            back(); waitFor("the panel closed", 5_000) { !shown("Tokens: last reply") }
            // R8 (James: "user should only see results"): no command row (the stub's reply quotes the output itself)
            for (hidden in listOf("ls; echo key-lines", "Show all"))
                if (shown(hidden)) throw AssertionError("the chat shows \"$hidden\"")
            if (shown("1969")) throw AssertionError("the day line shows time 0")

            say("fail please")
            see("the stub refused this"); shot("s8-4-error")             // an error as a sentence

            say("slow please")
            see("slow0")
            ui.onNodeWithContentDescription("Stop").performClick()
            waitFor("the Stop button gone after Stop", 10_000) { ui.onAllNodes(hasContentDescription("Stop")).fetchSemanticsNodes().isEmpty() }
            Thread.sleep(3_000)
            if (shown("slow39")) throw AssertionError("the reply went on after Stop")
            shot("s8-5-stopped")

            ui.onNodeWithContentDescription("Open chats").performClick()   // the Chats list shows the saved chat
            see("list the files here")
            shot("s8-6-chats")
            // D1: the swipe asks first; Cancel keeps the chat, Delete removes it
            val saved = { A0Lite.chats(app).listFiles().orEmpty().count { File(it, "meta.json").isFile } }
            val row = hasText("list the files here", substring = true) and hasClickAction()
            fun swipeAway() {
                settle(); ui.onNode(row).performTouchInput { swipeLeft() }; settle()
                ui.onNodeWithContentDescription("Delete chat").performClick()
                see("Delete this chat?"); see("The chat is deleted from this phone."); shot("d1-question")
            }
            val before = saved()
            swipeAway(); tap("Cancel"); Thread.sleep(1_000)
            if (saved() != before) throw AssertionError("Cancel deleted the chat")
            swipeAway(); ui.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
            waitFor("the chat deleted", 10_000) { saved() == before - 1 }

            tap("Settings")                                               // L8: Unrestricted only through a warning box
            val chip = hasText("Unrestricted") and !hasAnyAncestor(isDialog())
            see("Commands on the phone"); settle(); ui.onNode(chip).performClick(); see("Unrestricted?"); shot("s9-2-warning")
            tap("Cancel")
            if (ConfigManager.commandMode != ConfigManager.CommandMode.ASK) throw AssertionError("Cancel turned Unrestricted on")
            settle(); ui.onNode(chip).performClick()
            see("Unrestricted?"); see(FirstStartText.UNRESTRICTED); settle(); ui.onNode(hasText("Turn on") and hasAnyAncestor(isDialog())).performClick()
            waitFor("the warning box closed", 10_000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
            settle()
            see("Unrestricted is on."); shot("s9-3-unrestricted-amber")
            if (ConfigManager.commandMode != ConfigManager.CommandMode.FREE) throw AssertionError("Unrestricted did not turn on")
        }
    }

    /** L5 on the real page: the http refusal, a refused key, PASS, Save, Reset (keeps nothing) and Remove key. */
    @Test fun theModelPageTestsSavesResetsAndRemoves() {
        val http = LiteModel.http
        val base = LiteModel.base
        LiteModel.http = stub.client()
        LiteModel.base = { stub.url }
        LiteModel.clear()
        ConfigManager.liteMode = true
        ConfigManager.agree(FirstStartText.VERSION)                               // L4: agreed once, so the app opens on its chats
        fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label, substring = label == "API key"))
        // a button by its exact words, scrolled into view first: the open keyboard covers the page's buttons
        fun press(text: String) { settle(); ui.onNodeWithText(text).performScrollTo().performClick() }
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                see("Message")
                ui.onNodeWithContentDescription("Open chats").performClick()
                tap("Settings")
                see("No model is set. A0 Lite on this phone needs one.")
                tap("Set up the model")
                see("No model is set. A0 Lite needs one.")
                see(LiteModelText.COST)                                       // L9: a key spends real money
                see("Claude Max, Ultra and Team plans include monthly API credits")
                tap("Gemini"); see("Google AI Pro and Ultra plans include monthly Google Cloud credits")

                press("Own server")
                settle(); field("Address").performTextInput("http://llm.example.com/v1")
                see(LiteModel.HTTP_REFUSED); shot("s10-1-http-refused")
                press("Test"); Thread.sleep(2_000)
                if (shown("PASS") || stub.heads.isNotEmpty()) throw AssertionError("an http:// address was tested")

                press("Claude")
                settle(); field("API key").performTextInput(StubModel.BAD_KEY)
                press("Test"); see("Claude refused the key (401): the stub refused this key"); shot("s10-2-refused")
                press("Save"); see("Press Test first.")
                if (LiteModel.saved.value != null) throw AssertionError("Save kept a key that did not pass")

                settle(); field("API key").performTextClearance(); field("API key").performTextInput(StubModel.PLANTED)
                press("Test"); see("PASS: Claude answered. Model: stub-1."); shot("s10-3-pass")
                press("Save"); see("Saved. A0 Lite uses stub-1 from Claude."); see("In use: Claude, stub-1."); shot("s10-4-saved")
                val kept = LiteModel.Choice(LiteModel.Kind.CLAUDE, stub.url, "stub-1", StubModel.PLANTED)
                if (LiteModel.saved.value != kept) throw AssertionError("kept ${LiteModel.saved.value?.copy(key = "...")}")
                if (shown(StubModel.PLANTED)) throw AssertionError("the key shows on the page")

                settle(); field("Model").performTextClearance(); field("Model").performTextInput("typed-but-not-saved")
                press("Reset")
                waitFor("Reset emptied the model field", 5_000) { !shown("typed-but-not-saved") }
                if (LiteModel.saved.value != kept) throw AssertionError("Reset changed what is kept")

                press("Remove key"); see("The key is removed. A0 Lite has no model now."); see("No model is set. A0 Lite needs one.")
                shot("s10-5-removed")
                if (LiteModel.saved.value != null) throw AssertionError("Remove key kept the model")
            }
        } finally {
            LiteModel.clear()
            LiteModel.http = http
            LiteModel.base = base
        }
    }

    /** L6 on the screens: the browser and OpenAI's page are [StubModel.Auth] (ChatGpt.open), everything else is the app. */
    @Test fun theModelPageSignsInWithChatGptAndSignsOut() {
        val http = LiteModel.http; val base = LiteModel.base; val issuer = ChatGpt.auth; val open = ChatGpt.open
        LiteModel.http = stub.client(); LiteModel.base = { stub.url }; ChatGpt.auth = stub.base
        ChatGpt.open = { _, url -> if ("/authorize?" in url) thread { stub.auth.signIn(url) } else opened += url }
        File(app.filesDir, "a0pocket_chatgpt.sealed").delete(); ChatGpt.init(app)
        LiteModel.clear()
        ConfigManager.liteMode = true
        ConfigManager.agree(FirstStartText.VERSION)                               // L4: agreed once, so the app opens on its chats
        fun press(text: String) { settle(); ui.onNodeWithText(text).performScrollTo().performClick() }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                see("Message")
                ui.onNodeWithContentDescription("Open chats").performClick()
                tap("Settings"); tap("Set up the model")
                press("ChatGPT plan")
                see("Uses your ChatGPT Plus or Pro plan instead of an API key.")
                if (ui.onAllNodes(hasSetTextAction() and hasText("API key", substring = true)).fetchSemanticsNodes().isNotEmpty())
                    throw AssertionError("a ChatGPT plan asks for no key")
                press("Test"); see("Continue with ChatGPT first.")
                shot("s10-6-chatgpt")
                press("Continue with ChatGPT")
                see("Signed in to ChatGPT as stub@example.com. Now press Test.")
                press("Test"); see("PASS: ChatGPT plan answered. Model: stub-1.")
                press("Save"); see("Saved. A0 Lite uses stub-1 from ChatGPT plan."); see("In use: ChatGPT plan, stub-1.")
                see("Stop using the plan"); if (shown("Remove key")) throw AssertionError("a plan has no key to remove")
                shot("s10-7-chatgpt-saved")
                if (LiteModel.saved.value != LiteModel.Choice(LiteModel.Kind.CHATGPT, stub.url, "stub-1", "")) throw AssertionError("kept ${LiteModel.saved.value}")
                press("Manage usage")
                waitFor("Manage usage opened ${ChatGpt.USAGE}", 5_000) { ChatGpt.USAGE in opened }
                repeat(2) { scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }; settle() }
                see("Message"); see("Using ChatGPT plan")                 // OpenAI's UI guidelines: near the composer, with Manage usage
                shot("s10-8-chatgpt-composer")
                opened.clear(); tap("Using ChatGPT plan"); tap("Manage usage")
                waitFor("Manage usage opened from the chat", 5_000) { ChatGpt.USAGE in opened }
                ui.onNodeWithContentDescription("Open chats").performClick()
                tap("Settings"); tap("Set up the model")
                press("Sign out"); see("Signed out of ChatGPT."); see("Continue with ChatGPT")
                shot("s10-9-chatgpt-signed-out")
                if (stub.auth.revoked.size != 1) throw AssertionError("revoked ${stub.auth.revoked.size} times")
            }
        } finally {
            LiteModel.clear()
            File(app.filesDir, "a0pocket_chatgpt.sealed").delete(); ChatGpt.init(app)
            LiteModel.http = http; LiteModel.base = base; ChatGpt.auth = issuer; ChatGpt.open = open
        }
    }

    private val opened = java.util.concurrent.CopyOnWriteArrayList<String>()
}
