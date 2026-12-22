package io.github.king0james0.a0pocket

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.chats.Bubble
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.ui.chats.Composer
import io.github.king0james0.a0pocket.ui.chats.LiteButton
import io.github.king0james0.a0pocket.ui.chats.MessageBubble
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** U1 and U2 (James, 2026-12-22): what an A0 Lite chat shows takes little of the chat's space. */
@RunWith(AndroidJUnit4::class)
class LiteLookTest {
    @get:Rule val ui = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val lite = ConfigManager.liteMode
    private val mode = ConfigManager.commandMode

    @Before fun setUp() {
        ConfigManager.liteMode = true
        LiteModel.save(LiteModel.Choice(LiteModel.Kind.CHATGPT, "https://example.com", "stub-1", ""))
    }

    @After fun tearDown() {
        ConfigManager.liteMode = lite; ConfigManager.commandMode = mode; LiteModel.clear()
    }

    private fun count(text: String) = ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size
    private fun described(text: String) = ui.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().size

    /** The widest name on a narrow phone with big letters: Send stays whole, and the sign is there only in Unrestricted. */
    @Test fun theSmallButtonLeavesSendWholeAndWarnsOnlyInUnrestricted() {
        var running by mutableStateOf(false)
        ConfigManager.commandMode = ConfigManager.CommandMode.ASK
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                androidx.compose.foundation.layout.Box(Modifier.width(360.dp)) {
                    Composer(null, running, false, { _, _, _ -> true }, { _, _, _ -> true }, middle = { LiteButton(null, it) {} })
                }
            }
        }
        assertEquals("Using ChatGPT plan is by the composer", 1, count("Using ChatGPT plan"))
        assertEquals("no sign in Restricted", 0, described("Unrestricted is on"))
        val send = ui.onNodeWithText("Send").getUnclippedBoundsInRoot()
        assertTrue("Send ends inside the phone: ${send.right}", send.right <= 360.dp)

        ConfigManager.commandMode = ConfigManager.CommandMode.FREE
        ui.waitForIdle()
        assertEquals("the sign in Unrestricted", 1, described("Unrestricted is on"))
        ui.onNodeWithText("Using ChatGPT plan").performClick()
        ui.waitForIdle()
        assertEquals(1, count("Unrestricted is on: commands run without asking."))
        assertEquals(1, count("Manage usage"))
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()

        running = true                                                        // "Send now" and "Send next" need the room
        ui.waitForIdle()
        assertEquals("only the signs", 0, count("Using ChatGPT plan"))
        val next = ui.onNodeWithText("Send next").getUnclippedBoundsInRoot()
        val now = ui.onNodeWithText("Send now").getUnclippedBoundsInRoot()
        assertTrue("both buttons on the phone, side by side: $now $next", next.right <= 360.dp && now.right <= next.left)
        ui.onNodeWithContentDescription("Using ChatGPT plan").assertHeightIsAtLeast(44.dp).performClick()
        ui.waitForIdle()
        assertEquals("the panel still has everything", 1, count("Manage usage"))
    }

    /** U3: a tap on the small button shows the models that are set up; one more tap puts another one in use. */
    @Test fun theSheetSwitchesTheModel() {
        val stub = StubModel()
        val http = LiteModel.http
        LiteModel.http = stub.client()
        val claude = LiteModel.Choice(LiteModel.Kind.CLAUDE, stub.url, "claude-old", "k")
        LiteModel.save(claude)
        LiteModel.save(LiteModel.Choice(LiteModel.Kind.CHATGPT, stub.url, "gpt-x", ""))
        var small by mutableStateOf(false)
        var added = 0
        fun open(name: String) { ui.onNodeWithText(name).performClick(); ui.waitForIdle() }
        try {
            ui.setContent { io.github.king0james0.a0pocket.ui.theme.PocketTheme(dark = true) { LiteButton(null, small) { added++ } } }
            open("Using ChatGPT plan")
            for (text in listOf("ChatGPT plan", "gpt-x", "Claude", "claude-old", "Add a model", "Commands")) assertTrue(text, count(text) >= 1)
            assertEquals("Change is for the one in use", 1, count("Change"))
            shot("sheet")
            open("claude-old")
            assertEquals(claude, LiteModel.saved.value)
            assertEquals("the sheet closed", 0, count("Add a model"))

            open("Claude")
            open("Change")
            ui.waitUntil(20_000) { count("stub-1") == 1 }                     // the company's own list
            open("stub-1")
            assertEquals(claude.copy(model = "stub-1"), LiteModel.saved.value)
            assertEquals("the plan stays set up", 2, LiteModel.kept.value.size)

            open("Claude"); open("+  Add a model")
            assertEquals("the page that sets up a model", 1, added)

            small = true                                                      // a turn runs
            ui.waitForIdle()
            ui.onNodeWithContentDescription("Claude").performClick()
            ui.waitForIdle()
            assertEquals(1, count("You can switch the model when it ends."))
            open("gpt-x")
            assertEquals("a running turn keeps its model", LiteModel.Kind.CLAUDE, LiteModel.saved.value?.kind)
        } finally {
            LiteModel.http = http
            stub.close()
        }
    }

    private fun shot(name: String) {
        val dir = File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            ?.let { b -> File(dir, "$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun top(text: String) = ui.onNodeWithContentDescription(text).getUnclippedBoundsInRoot().let { (it.top + it.bottom) / 2 }

    @Test fun copySitsBesideSaveUnderAPicture() {
        val work = A0Lite.work(app).apply { mkdirs() }
        val picture = File(work, "look.png")
        picture.outputStream().use { android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        var text by mutableStateOf("Here it is.\n\n![look](look.png)")
        try {
            ui.setContent { MessageBubble("", Bubble(1, "1", "assistant", text, 0.0, true)) }
            ui.waitUntil(10_000) { described("Save look.png") == 1 }
            assertEquals("one Copy", 1, described("Copy"))
            assertEquals("on Save's row", top("Save look.png").value, top("Copy").value, 6f)
            text = "Only words."                                              // CONTROL
            ui.waitForIdle()
            assertEquals("a reply with no picture keeps its Copy", 1, described("Copy"))
            assertEquals(0, described("Save look.png"))
        } finally {
            picture.delete()
        }
    }
}
