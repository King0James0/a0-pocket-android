package io.github.king0james0.a0pocket

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.config.ConfigManager.CommandMode
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteMemory
import io.github.king0james0.a0pocket.ui.settings.MemoryScreen
import io.github.king0james0.a0pocket.ui.settings.MemoryText
import io.github.king0james0.a0pocket.ui.theme.PocketTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** K1 and K2 on the pinned A0 Lite: the `remember` tool, the chat's small row, what a later chat knows, and the page. */
@RunWith(AndroidJUnit4::class)
class A0LiteMemoryTest {
    @get:Rule val ui = createComposeRule()
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val file = LiteMemory.file(app)
    private lateinit var stub: StubModel

    @Before fun setUp() {
        stub = StubModel()
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        LiteMemory.clear(file)
    }

    @After fun tearDown() {
        ConfigManager.commandMode = CommandMode.FREE
        LiteMemory.clear(file)
        stub.close()
    }

    private fun output(events: List<JsonObject>) = events.filter { it.str("event") == "result" }.joinToString("\n") { it.str("output").orEmpty() }
    private fun sent() = stub.bodies.last().second["messages"].toString()

    @Test fun whatOneChatKeepsTheNextOneKnows() = runBlocking {
        ConfigManager.commandMode = CommandMode.ASK
        val (first, events) = turn(null, """call remember {"text":"Lives in Rome."}""")
        assertEquals("Saved to memory: Lives in Rome.", output(events))
        assertTrue("it does not ask", events.none { it.str("event") == "ask" })
        assertEquals(listOf("user", A0Lite.MEMORY, "assistant"), LiteBackend.history(first).messages.map { it.role })
        assertEquals("Saved to memory: Lives in Rome.", LiteBackend.history(first).messages[1].content)

        LiteLink.restart()                                                     // the app starts A0 Lite anew: its files are copied again
        val (second, _) = turn(null, """call remember {"text":"rome","forget":true}""")
        assertTrue("a new chat is another chat", second != first)
        assertTrue("the new chat knows it: ${sent().take(300)}", ": Lives in Rome." in sent())
        assertEquals("Removed from memory: Lives in Rome.", LiteBackend.history(second).messages[1].content)
        assertFalse(file.exists())

        LiteMemory.add(file, "Likes tea.")                                      // the page, while the chat is open
        ConfigManager.commandMode = CommandMode.FREE                            // the stub answers this one with a command
        turn(second, "hello again")
        assertTrue("the open chat hears of a change", ": Likes tea." in sent())
        turn(second, """call remember {"text":"My password is hunter2"}""").let { (_, e) -> assertEquals(LiteMemory.SECRET, output(e)) }
        val shown = LiteBackend.history(second).messages
        assertEquals("a refusal is no row", 1, shown.count { it.role == A0Lite.MEMORY })
        assertEquals("A0 Lite's note about the change is not in the user's words", "hello again", shown.filter { it.role == "user" }[1].content)
    }

    @Test fun thePageShowsChangesAndForgets() {
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) { PocketTheme(dark = true) { MemoryScreen {} } }
        }
        fun see(text: String) = ui.waitUntil(5_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        fun gone(text: String) = ui.waitUntil(5_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
        fun type(text: String) = ui.onNode(hasSetTextAction()).performTextReplacement(text)
        see(MemoryText.EMPTY); see(MemoryText.TOP)
        assertEquals("nothing to forget yet", 0, ui.onAllNodesWithText("Forget everything").fetchSemanticsNodes().size)

        ui.onNodeWithText("Add").performClick(); type("the api key is abc"); ui.onNodeWithText("Save").performClick()
        see(LiteMemory.SECRET)                                                  // the box stays, with the reason
        type("Likes tea."); ui.onNodeWithText("Save").performClick(); see("Likes tea."); gone("Save")
        ui.onNodeWithText("Likes tea.").performClick(); type("Likes coffee."); ui.onNodeWithText("Save").performClick()
        see("Likes coffee."); gone("Save")
        assertEquals(listOf("Likes coffee."), LiteMemory.lines(file).map { it.text })
        ui.onNodeWithText("Add").performClick(); type("Lives in Rome."); ui.onNodeWithText("Save").performClick(); see("Lives in Rome."); gone("Save")
        picture("memory")

        ui.onNodeWithText("Likes coffee.").performClick(); ui.onNodeWithText("Delete").performClick(); gone("Likes coffee.")
        assertEquals(listOf("Lives in Rome."), LiteMemory.lines(file).map { it.text })
        ui.onNodeWithText("Forget everything").performScrollTo().performClick(); see(MemoryText.ALL)
        ui.onNodeWithText("Cancel").performClick(); gone(MemoryText.ALL)
        assertTrue("Cancel forgets nothing", file.exists())
        ui.onNodeWithText("Forget everything").performClick(); see(MemoryText.ALL)
        ui.onAllNodes(hasText("Forget everything")).fetchSemanticsNodes().size.let { assertEquals("the page's button and the box's", 2, it) }
        ui.onAllNodesWithText("Forget everything")[1].performClick(); see(MemoryText.EMPTY)
        assertFalse(file.exists())
    }

    private fun picture(name: String) {
        val folder = File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
