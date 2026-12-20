package io.github.king0james0.a0pocket

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.terminal.ConnectedView
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B7: the real terminal. The extra-keys row sends what the emulator encodes (arrows follow vim's and htop's
 * cursor mode), Ctrl holds for one key, a pinch sets the text size and it is kept, a tap on a web link opens it.
 * CONTROLS: the arrow in normal mode before the cursor mode is switched; a one-finger swipe leaves the size;
 * nothing opens before the tap.
 */
@RunWith(AndroidJUnit4::class)
class TerminalKeysTest {
    @get:Rule val ui = createComposeRule()

    private val sent = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private lateinit var emulator: TerminalEmulator
    private var savedFont = 11f

    @Before
    fun setUp() {
        savedFont = ConfigManager.terminalFontSp
        ConfigManager.terminalFontSp = 11f
        ui.runOnUiThread { emulator = TerminalEmulatorFactory.create(onKeyboardInput = { sent += String(it, Charsets.ISO_8859_1) }, autoDetectUrls = true) }
        ui.setContent {
            val links = remember { object : UriHandler { override fun openUri(uri: String) { opened += uri } } }
            CompositionLocalProvider(LocalUriHandler provides links) {
                ConnectedView(scrollback = "", emulator = emulator, onSend = {}, onRaw = {}, onClear = {}, onDisconnect = {})
            }
        }
    }

    @After
    fun tearDown() { ConfigManager.terminalFontSp = savedFont }

    private fun keys(): String = sent.joinToString("").also { sent.clear() }

    @Test
    fun theExtraKeysSendWhatTheEmulatorEncodes() {
        ui.onNodeWithContentDescription("Up").performClick()
        ui.runOnIdle { assertEquals("\u001b[A", keys()) }                     // CONTROL: normal cursor mode
        ui.runOnUiThread { emulator.writeInput("\u001b[?1h".toByteArray()) }  // what vim and htop switch on
        ui.waitForIdle()
        ui.onNodeWithContentDescription("Up").performClick()
        ui.runOnIdle { assertEquals("\u001bOA", keys()) }
        ui.onNodeWithContentDescription("Esc").performClick()
        ui.onNodeWithContentDescription("Tab").performClick()
        ui.onNodeWithContentDescription("~").performScrollTo().performClick()  // the row scrolls on a phone
        ui.runOnIdle { assertEquals("\u001b\t~", keys()) }
        ui.onNodeWithText("Ctrl").performScrollTo().performClick()
        ui.onNodeWithContentDescription("|").performScrollTo().performClick()
        ui.onNodeWithContentDescription("|").performClick()                   // Ctrl held for one key only
        ui.runOnIdle { assertEquals("\u001b[124;5u|", keys()) }               // ";5" = Ctrl, in libvterm's key code
    }

    /** The terminal sits between the header and the extra-keys row. */
    private fun terminalArea(): Pair<Float, Float> = with(ui.density) {
        val top = ui.onNodeWithText("Copy all").getBoundsInRoot().bottom
        val bottom = ui.onNodeWithText("Ctrl").getBoundsInRoot().top
        (top + 8.dp).toPx() to (bottom - 8.dp).toPx()
    }

    @Test
    fun aPinchSetsTheTextSizeAndItIsKept() {
        val (top, bottom) = terminalArea()
        val mid = (top + bottom) / 2
        ui.onRoot().performTouchInput { swipe(Offset(centerX - 200f, mid), Offset(centerX + 200f, mid), 300) }
        ui.runOnIdle { assertEquals(11f, ConfigManager.terminalFontSp) }      // CONTROL: one finger
        ui.onRoot().performTouchInput {
            pinch(Offset(centerX - 40f, mid), Offset(centerX - 200f, mid), Offset(centerX + 40f, mid), Offset(centerX + 200f, mid), 400)
        }
        ui.runOnIdle { assertTrue("size ${ConfigManager.terminalFontSp}", ConfigManager.terminalFontSp > 20f) }
    }

    @Test
    fun aTapOnAWebLinkOpensIt() {
        ui.runOnUiThread { emulator.writeInput("https://example.org/a0\r\n".repeat(3).toByteArray()) }  // rows 0-2
        ui.waitForIdle()
        val (top, _) = terminalArea()
        ui.runOnIdle { assertTrue(opened.isEmpty()) }                          // CONTROL
        ui.onRoot().performTouchInput { click(Offset(with(ui.density) { 24.dp.toPx() }, top + with(ui.density) { 8.dp.toPx() })) }
        ui.waitForIdle()
        ui.runOnIdle { assertEquals(listOf("https://example.org/a0"), opened) }
    }
}
