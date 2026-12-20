package io.github.king0james0.a0pocket

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.runtime.remember
import io.github.king0james0.a0pocket.ui.terminal.ConnectedView
import org.connectbot.terminal.TerminalEmulatorFactory
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B7a: the terminal's floor. "Copy all" puts the whole scrollback on the clipboard; Paste puts the clipboard
 * into the command box, and Run sends it. CONTROL: with no output yet "Copy all" is off, and the clipboard
 * holds the planted text until the button is pressed.
 */
@RunWith(AndroidJUnit4::class)
class TerminalCopyTest {
    @get:Rule val ui = createComposeRule()

    private val clipboard = InstrumentationRegistry.getInstrumentation().targetContext
        .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private fun clip(): String = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()

    @Test
    fun copyAllTakesTheScrollbackAndPastePutsTheClipboardInTheCommandBox() {
        val scrollback = "$ ls\nnotes.txt  photos\n$ echo done\ndone\n"
        val sent = mutableListOf<String>()
        ui.runOnUiThread { clipboard.setPrimaryClip(ClipData.newPlainText("t", "planted")) }
        ui.setContent {
            ConnectedView(scrollback = scrollback, emulator = remember { TerminalEmulatorFactory.create() },
                onSend = { sent += it }, onRaw = {}, onClear = {}, onDisconnect = {})
        }

        ui.runOnIdle { assertEquals("planted", clip()) }                     // CONTROL
        ui.onNodeWithText("Copy all").performClick()
        ui.runOnIdle { assertEquals(scrollback, clip()) }

        ui.runOnUiThread { clipboard.setPrimaryClip(ClipData.newPlainText("t", "uptime")) }
        ui.onNodeWithContentDescription("Paste").performClick()
        ui.onNodeWithText("uptime").assertExists()
        ui.onNodeWithText("uptime").performTextInput(" -p")                   // typing goes on after the paste
        ui.onNodeWithContentDescription("Run").performClick()
        ui.runOnIdle { assertEquals(listOf("uptime -p"), sent) }
    }

    @Test
    fun copyAllIsOffWithNoOutput() {
        ui.setContent {
            ConnectedView(scrollback = "", emulator = remember { TerminalEmulatorFactory.create() },
                onSend = {}, onRaw = {}, onClear = {}, onDisconnect = {})
        }
        ui.onNodeWithText("Copy all").assertIsNotEnabled()
    }
}
