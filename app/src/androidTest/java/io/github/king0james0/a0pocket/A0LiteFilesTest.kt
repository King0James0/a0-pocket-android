package io.github.king0james0.a0pocket

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.ui.chats.ChatThreadScreen
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * M1-M3 on the real chat screen: "Add", "Files", Send, with the file picker's answer given by the test. The stub model's
 * log says what the model got. It needs no app data: `adb shell pm clear` first.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteFilesTest {
    @get:Rule val ui = createComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext.applicationContext
    private val stub = StubModel()
    private var chat by mutableStateOf<String?>(null)
    private var picked = emptyList<Uri>()
    private val picker = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                if (contract is ActivityResultContracts.GetMultipleContents) dispatchResult(requestCode, picked) else dispatchResult(requestCode, true)   // else: a permission
            }
        }
    }

    @Before fun setUp() {
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        File(A0Lite.work(app), "uploads").deleteRecursively()                 // the names of the test before
        ConfigManager.liteMode = true
        ConfigManager.commandMode = ConfigManager.CommandMode.ASK              // Restricted: a file needs no Allow
        ui.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                ChatThreadScreen(chat, "Chat", onMenu = {}, onCreated = { chat = it }, onModel = {})
            }
        }
    }

    @After fun tearDown() = stub.close()

    private fun count(text: String) = ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size
    private fun described(text: String) = ui.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().size
    private fun waitFor(what: String, ok: () -> Boolean) {
        val why = runCatching { ui.waitUntil(60_000, ok) }.exceptionOrNull() ?: return
        shot("failed")
        throw AssertionError("not seen: $what", why)
    }
    private fun shot(name: String) {
        ui.waitForIdle()
        val dir = File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        test.uiAutomation.takeScreenshot()?.let { b -> File(dir, "m-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    /** A file as another app gives it: a content address with a name, a type and a size. */
    private fun given(name: String, write: (File) -> Unit): Uri {
        val file = File(app.cacheDir, "downloads/given/$name").apply { parentFile!!.mkdirs() }.also(write)
        return FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
    }
    private fun photo(name: String, w: Int, h: Int) = given(name) { f ->
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(255, 128, 0)) }
        f.outputStream().use { b.compress(if (name.endsWith("png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private fun say(text: String, button: String = "Send") {
        ui.onNodeWithText("Message").performTextInput(text)
        ui.waitForIdle()
        ui.onNodeWithText(button).performClick()
    }

    private fun send(text: String, vararg files: Uri, button: String = "Send") {
        picked = files.toList()
        ui.onNodeWithContentDescription("Add").performClick()
        ui.onNodeWithText("Files").performClick()
        waitFor("the files in the box") { ui.onAllNodes(hasContentDescription("Remove ", substring = true)).fetchSemanticsNodes().size == files.size }
        say(text, button)
    }

    /** The parts of the last user message the model got. */
    private fun parts(): List<JsonObject> = stub.bodies.last().second["messages"]!!.jsonArray.last { it.jsonObject.str("role") == "user" }
        .jsonObject["content"]!!.jsonArray.map { it.jsonObject }
    private fun pictures() = parts().filter { it.str("type") == "image_url" }.map { p ->
        val url = p["image_url"]!!.jsonObject.str("url")!!
        val bytes = android.util.Base64.decode(url.substringAfter("base64,"), android.util.Base64.DEFAULT)
        url.substringBefore(";") to BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    @Test fun picturesAndFilesReachTheModelAndShowInTheChat() {
        val heic = given("shot.heic") { f -> test.context.assets.open("orange.heic").use { i -> f.outputStream().use(i::copyTo) } }
        send("what is this?", photo("big, one.jpg", 4000, 3000), photo("small.png", 300, 200), heic, given("notes.txt") { it.writeText("milk\n") })
        waitFor("the reply") { count("I see a picture.") > 0 }
        waitFor("the user's pictures") { listOf("big_ one.jpg", "small.png", "shot.jpg").all { described("Picture $it. Tap to open it full screen") == 1 } }
        ui.onNodeWithText("I see a picture.").assertIsDisplayed()                         // the pictures did not push it out of sight
        shot("1-files")
        assertEquals("the file's row", 1, count("notes.txt"))
        assertEquals("the file line is no words of the user's", 0, count("Files: "))
        assertTrue("the user's words stay", count("what is this?") > 0)

        assertEquals("what is this?\n\nFiles: uploads/big_ one.jpg, uploads/small.png, uploads/shot.jpg, uploads/notes.txt", parts().first().str("text"))
        val seen = pictures()
        assertEquals(listOf("data:image/jpeg", "data:image/png", "data:image/jpeg"), seen.map { it.first })
        assertEquals("a big photo goes smaller", listOf(2000 to 1500, 300 to 200, 320 to 240), seen.map { it.second.width to it.second.height })
        val c = seen[2].second.getPixel(100, 100)
        assertTrue("the HEIC picture is still orange", Color.red(c) > 200 && Color.green(c) in 90..170 && Color.blue(c) < 60)

        val uploads = File(A0Lite.work(app), "uploads")
        assertEquals("the agent has the whole file", 4000, BitmapFactory.decodeFile("$uploads/big_ one.jpg").width)
        assertEquals("milk\n", File(uploads, "notes.txt").readText())
        assertEquals("no copy stays behind", 0, File(app.cacheDir, "pictures").list().orEmpty().size)

        send("", given("notes.txt") { it.writeText("eggs\n") })                            // a file alone, with a name in use
        waitFor("the second reply") { count("I see no picture.") > 0 }
        assertEquals("milk\n", File(uploads, "notes.txt").readText())
        assertEquals("eggs\n", File(uploads, "notes-2.txt").readText())
        waitFor("its row") { count("notes-2.txt") == 1 }
        shot("2-file-alone")
        assertTrue("CONTROL: a model that sees gets no sentence", count(LiteLink.BLIND) == 0)
    }

    /** M4, M5 on the screen; what the model gets is A0LiteMediaTest's. */
    @Test fun aVideoAndAVoiceNoteShowAsTheirRows() {
        fun asset(name: String) = given(name) { f -> test.context.assets.open(name).use { i -> f.outputStream().use(i::copyTo) } }
        send("what is this?", asset("clip.mp4"), asset("tone.m4a"))
        waitFor("the reply") { count("I see a picture.") > 0 }
        waitFor("the rows") { described("Play the video") == 1 && described("Play the voice note") == 1 }
        assertTrue("what was sent", count("(video: 5 pictures from it") == 1)
        shot("6-video")
        ui.onNodeWithContentDescription("Play the video").performScrollTo().performClick()
        waitFor("the player") { described("Close") > 0 }
        ui.onNodeWithContentDescription("Close").performClick()
    }

    /** "Send now" (James, 2026-12-22: "it does not interrupt"): the running turn stops and this message is answered at once. */
    @Test fun sendNowStopsTheRunningTurn() {
        say("slow please")
        waitFor("the running reply") { count("slow0") > 0 && count("Send now") > 0 }
        send("and look here", photo("small.png", 300, 200), button = "Send now")
        waitFor("the answer to it") { count("I see a picture.") > 0 }
        val messages = stub.bodies.last().second["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals("the stopped reply stays, then the message", listOf("system", "user", "assistant", "user"), messages.map { it.str("role") })
        assertTrue("the reply was cut", messages[2].str("content")!!.let { "slow0" in it && "slow39" !in it })
        assertTrue("words and picture went as one message", messages[3].toString().let { "image_url" in it && "and look here" in it })
        waitFor("one picture, the user's") { described("Picture small.png. Tap to open it full screen") == 1 }
        waitFor("the user's words") { count("and look here") == 1 }
        shot("4-send-now")
    }

    @Test fun sendNowEndsACommandThatWaitsForAnAnswer() {
        say("list the files")
        waitFor("the question") { count("A0 Lite wants to run this command") > 0 && count("Send now") > 0 }
        say("slow please", "Send now")
        waitFor("the new reply") { count("slow0") > 0 }
        assertEquals("the question is gone", 0, count("A0 Lite wants to run this command"))
        ui.onNodeWithContentDescription("Stop").performClick()
    }

    /** F1: the model gets the PDF's text; the user's bubble shows the user's words and the file, also when the chat is read again. */
    @Test fun aPdfsTextReachesTheModelAndNotTheBubble() {
        val pdf = given("letter.pdf") { f ->
            val doc = android.graphics.pdf.PdfDocument()
            val page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create())
            page.canvas.drawText("MARMALADE 7341", 40f, 60f, android.graphics.Paint())
            doc.finishPage(page); f.outputStream().use(doc::writeTo); doc.close()
        }
        send("what does it say?", pdf)
        waitFor("the reply") { count("I see no picture.") > 0 }                            // the stub's words for a file with no picture
        val asked = stub.bodies.last().second["messages"]!!.jsonArray.last { it.jsonObject.str("role") == "user" }.jsonObject["content"].toString()
        assertTrue(asked, "what does it say?" in asked && "[page 1]" in asked && "MARMALADE 7341" in asked)
        shot("8-pdf")
        assertEquals("the file's row", 1, count("letter.pdf"))
        assertEquals("the document's text is not in the chat", 0, count("MARMALADE") + count("<document"))
        val read = A0Lite.messages(File(File(A0Lite.chats(app), chat!!), "messages.jsonl").readLines()).first { it.role == "user" }
        assertEquals("what does it say?" to listOf("uploads/letter.pdf"), read.content to read.attachments)
    }

    /** S1 on the screen; the three providers are A0LiteSearchTest's. */
    @Test fun aSearchedReplyShowsItsSourcesAsLinks() {
        LiteModel.save(LiteModel.Choice(LiteModel.Kind.OPENAI, stub.url, "stub-1", StubModel.PLANTED))
        try {
            say("what is the btc price?")
            waitFor("the reply") { count("BTC is up today.") > 0 && LiteLink.usage.value[LiteLink.chat]?.last != null }
            waitFor("its source") { count("Sources:") > 0 && count("BTC today") > 0 }
            shot("7-sources")
            assertEquals("a link, not its address", 0, count("example.com"))
        } finally {
            LiteModel.clear()
        }
    }

    @Test fun aModelThatCannotSeeSaysSoOnceAndStillAnswers() {
        stub.blind = true
        send("what is this?", photo("small.png", 300, 200))
        waitFor("the reply") { count("I see no picture.") > 0 }
        waitFor("why") { count(LiteLink.BLIND) == 1 }
        Thread.sleep(2_000)                                                                // a later read of the chat must not wipe it
        assertEquals(1, count(LiteLink.BLIND))
        shot("3-blind")
    }
}
