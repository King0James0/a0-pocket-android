package io.github.king0james0.a0pocket

import android.graphics.Bitmap
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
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
import io.github.king0james0.a0pocket.lite.LiteFiles
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * P1-P3 on the real chat screen: the model draws a picture, looks at it and links it, a text file and a link that leads
 * out of the work folder ([StubModel], "draw a cat"). It needs no app data: `adb shell pm clear` first.
 */
@RunWith(AndroidJUnit4::class)
class A0LitePicturesTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val stub = StubModel()

    @After fun tearDown() = stub.close()

    private fun count(text: String) = ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size
    private fun described(text: String) = ui.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().size
    private fun waitFor(what: String, ok: () -> Boolean) {
        if (runCatching { ui.waitUntil(30_000, ok) }.isSuccess) return
        shot("failed")
        throw AssertionError("not seen: $what")
    }
    private fun shot(name: String) {
        ui.waitForIdle()
        val dir = File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            ?.let { b -> File(dir, "p-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun whatTheAgentMakesShowsInTheChat() {
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        ConfigManager.liteMode = true
        ConfigManager.agree(FirstStartText.VERSION)
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("the composer") { count("Message") > 0 }
            ui.onNodeWithText("Message").performTextInput("draw a cat")
            ui.waitForIdle()
            ui.onNodeWithText("Send").performClick()
            val picture = "Picture cat.png. Tap to open it full screen"
            waitFor("the reply") { count("Here is your cat.") > 0 }
            waitFor("the picture") { described(picture) > 0 }
            waitFor("the text file's row, with its size and Save") { described("Save notes.txt") > 0 && count("1 KB") > 0 }
            shot("1-cat")
            assertEquals("shown and linked twice: one picture", 1, described(picture))
            assertEquals("P1: A0 Lite's own picture note is no bubble", 0, count("Image /data"))
            assertEquals("a link that leads out of the work folder has no row", 0, described("Save secret.txt"))
            ui.onNodeWithContentDescription(picture).performClick()
            waitFor("the picture full screen") { described("Close") > 0 }
            shot("2-full")
            ui.onNodeWithContentDescription("Close").performClick()

            val refused = runCatching { LiteFiles.find(app, LiteLink.chat, "${A0Lite.work(app)}/secret.txt") }.exceptionOrNull()?.message
            assertTrue("the link was made", java.nio.file.Files.isSymbolicLink(File(A0Lite.work(app), "secret.txt").toPath()))
            assertEquals("house rule 35", "This file is outside A0 Lite's work folder.", refused)
            assertEquals("CONTROL", "milk\n", LiteFiles.find(app, LiteLink.chat, "notes.txt").readText())

            File(A0Lite.work(app), "cat.png").delete()
        }
        ActivityScenario.launch(MainActivity::class.java).use {                      // a picture that is gone says so
            waitFor("the composer again") { count("Message") > 0 }
            ui.onNodeWithContentDescription("Open chats").performClick()
            waitFor("the chat in the list") { count("draw a cat") > 0 }
            ui.onNodeWithText("draw a cat", substring = true).performClick()
            waitFor("why there is no picture") { count("cat.png: This file is no longer on the phone.") > 0 }
            shot("3-gone")
        }
    }

    /** An SVG is drawn; what it asks the web for, or a script in it, does nothing. */
    @Test fun anSvgDrawingIsAPicture() = kotlinx.coroutines.runBlocking {
        val file = File(app.cacheDir, "dog.svg")
        file.writeText("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100" onload="document.documentElement.innerHTML=''">
            <rect width="200" height="100" fill="#0000ff"/><circle cx="100" cy="50" r="30" fill="#ff0000"/>
            <script>document.documentElement.innerHTML=''</script><image href="${stub.url}/dog.png" x="170" y="70" width="30" height="30"/></svg>""")
        val b = io.github.king0james0.a0pocket.ui.chats.decodePicture(app, file)
        File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }.let { d -> File(d, "p-svg.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        fun at(x: Int, y: Int) = "%08x".format(b.getPixel(b.width * x / 100, b.height * y / 100))
        assertEquals("the circle, the field, the white around it", listOf("ffff0000", "ff0000ff", "ffffffff"), listOf(at(50, 50), at(10, 50), at(50, 5)))
        assertTrue("nothing was fetched", stub.heads.isEmpty())
        file.writeText("not a drawing")
        assertEquals("This picture cannot be shown.", runCatching { io.github.king0james0.a0pocket.ui.chats.decodePicture(app, file) }.exceptionOrNull()?.message)
    }
}
