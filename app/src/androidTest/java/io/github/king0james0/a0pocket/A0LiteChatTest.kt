package io.github.king0james0.a0pocket

import android.graphics.Bitmap
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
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
        ConfigManager.commandMode = ConfigManager.CommandMode.ASK                 // L8: the default
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        ActivityScenario.launch(MainActivity::class.java).use {
            say("list the files here")
            see("list the files here")                                    // the user's bubble
            see("A0 Lite wants to run this command"); see("$ ls; echo key-lines"); shot("s9-1-ask")   // L8: it waits
            if (shown("marker-a0lite-l3.txt")) throw AssertionError("the command ran before Allow")
            if (ui.onAllNodes(hasContentDescription("Pause")).fetchSemanticsNodes().isNotEmpty()) throw AssertionError("A0 Lite cannot pause: no Pause button")
            tap("Allow")
            see("Thinking"); shot("s8-1-thinking")                       // the working row, while the model reads the output
            see("$ ls; echo key-lines")                                   // the command row
            see("marker-a0lite-l3.txt")                                   // with its output
            see("The tool said")                                          // the reply, streamed into a bubble
            see("Tokens: last reply 266 · this chat 266")                 // L9
            see("Show all"); shot("s8-2-reply-folded")                   // a long output is folded
            if (shown("1969")) throw AssertionError("the day line shows time 0")
            tap("Show all"); see("Show less"); shot("s8-3-output-open")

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

            tap("Settings")                                               // L8: Unrestricted only through a warning box
            val chip = hasText("Unrestricted") and !hasAnyAncestor(isDialog())
            see("Commands on the phone"); settle(); ui.onNode(chip).performClick(); see("Unrestricted?"); shot("s9-2-warning")
            tap("Cancel")
            if (ConfigManager.commandMode != ConfigManager.CommandMode.ASK) throw AssertionError("Cancel turned Unrestricted on")
            settle(); ui.onNode(chip).performClick()
            see("Unrestricted?"); settle(); ui.onNode(hasText("Unrestricted") and hasAnyAncestor(isDialog())).performClick()
            waitFor("the warning box closed", 10_000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
            settle()
            see("Unrestricted is on."); shot("s9-3-unrestricted-amber")
            if (ConfigManager.commandMode != ConfigManager.CommandMode.FREE) throw AssertionError("Unrestricted did not turn on")
        }
    }
}
