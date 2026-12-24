package io.github.king0james0.a0pocket

import android.content.Context
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** E1, E2 on the pinned A0 Lite: helpers side by side, their question, their tools, their numbers, Stop, and a long document. */
@RunWith(AndroidJUnit4::class)
class A0LiteHelperTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private lateinit var stub: StubModel

    @Before fun setUp() {
        stub = StubModel()
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        runBlocking { LiteLink.restart() }
    }

    @After fun tearDown() {
        ConfigManager.commandMode = ConfigManager.CommandMode.FREE
        runBlocking { LiteLink.restart() }
        stub.close()
    }

    private fun helper(task: String, file: String? = null) =
        "call helper " + buildJsonObject { put("task", task); file?.let { put("file", it) } }
    private fun run(command: String) = "call terminal " + buildJsonObject { put("command", command) }
    /** What the main agent got back from its tools: the requests whose first user message is not a helper's own job. */
    private fun results(chat: String) = A0Lite.lines(File(A0Lite.chats(app), chat)).filter { "\"role\": \"tool\"" in it }
    private fun rows(chat: String) = runBlocking { LiteBackend.history(chat) }.messages.filter { it.role == A0Lite.HELPER }.map { it.content }
    private fun toolsOf(body: JsonObject) = body["tools"]?.jsonArray.orEmpty().map { it.jsonObject["function"]!!.jsonObject.str("name") }
    private fun total(e: JsonObject) = (e["usage"]!!.jsonObject["total_tokens"] as JsonPrimitive).longOrNull

    @Test fun twoHelpersWorkSideBySideWithTheirOwnToolsAndNumbers() = runBlocking {
        val (chat, events) = turn(null, helper(run("sleep 2; echo first-out") + "\nheavy") + "\n" + helper(run("sleep 2; echo second-out")))
        val got = results(chat)
        assertEquals(2, got.size)
        assertTrue("$got", "first-out" in got[0] && "second-out" in got[1])
        assertEquals(listOf(true, true), rows(chat).map { it.endsWith(" · done") })
        // the main agent's two answers ("heavy" is in its message too) and each helper's two, none lost and none doubled
        assertEquals(listOf(133L, 133L, 5000L, 5000L, 5000L, 5000L), events.filter { it.str("event") == "count" }.map(::total).sortedBy { it })
        assertEquals("the chat's numbers", 20_266L, LiteLink.usage.value[chat]?.total)
        val main = stub.bodies.first().second
        val jobs = stub.bodies.map { it.second }.filter { "You are a helper of another agent" in it["messages"].toString() }
        assertTrue("helper" in toolsOf(main) && "remember" in toolsOf(main))
        assertEquals("each helper asked twice", 4, jobs.size)
        assertTrue(jobs.all { "terminal" in toolsOf(it) && listOf("helper", "remember", "make_picture").none { no -> no in toolsOf(it) } })
        assertFalse("a helper knows nothing of the chat", jobs.any { "call helper" in it["messages"].toString() })
        val began = events.indexOfFirst { it.str("event") == "result" && "first-out" in it.str("output").orEmpty() }
        val tools = events.withIndex().filter { it.value.str("event") == "tool" && "sleep 2" in it.value.str("text").orEmpty() && !it.value.str("text")!!.startsWith("call") }
        assertTrue("both commands ran at the same time", tools.size == 2 && tools.all { it.index < began })
        // the light one answers twice while the heavy one's first answer is on its way: A0 Lite's one shared count mixed them
        val (_, mixed) = turn(chat, helper(run("echo a") + "\nheavy") + "\n" + helper(run("echo b")))
        assertEquals(listOf(133L, 133L, 5000L, 5000L, 5000L, 5000L), mixed.filter { it.str("event") == "count" }.map(::total).sortedBy { it })
    }

    @Test fun aHelpersCommandAsksInItsName() = runBlocking {
        ConfigManager.commandMode = ConfigManager.CommandMode.ASK
        val (chat, _) = turn(null, helper(run("echo helper-ran"))) {
            withTimeout(60_000) { while (LiteLink.asks.value.isEmpty()) delay(50) }
            val ask = LiteLink.asks.value.single()                              // giving the job itself asks nothing
            assertEquals("echo helper-ran" to true, ask.command to ask.helper)
            LiteLink.answer(ask, true)
        }
        assertTrue("${results(chat)}", "helper-ran" in results(chat).single())
        turn(chat, "list the files here") {
            withTimeout(60_000) { while (LiteLink.asks.value.isEmpty()) delay(50) }
            assertFalse("CONTROL: the agent's own command", LiteLink.asks.value.single().helper)
            LiteLink.answer(LiteLink.asks.value.single(), false)
        }
        Unit
    }

    /** The row while the helper works, and the question, on the real screen; the pictures go to `s8/`. */
    @Test fun theRowAndTheQuestionAreOnTheScreen() {
        fun has(text: String) = runCatching { ui.onAllNodes(hasText(text, substring = true) and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
        fun shot(name: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()!!.let { b ->
            File(File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }, "$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        ConfigManager.commandMode = ConfigManager.CommandMode.ASK
        ConfigManager.liteMode = true
        ConfigManager.agree(FirstStartText.VERSION)
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                val chat = runBlocking { LiteBackend.send(null, helper(run("ls; date")) + "\n" + helper("fail to read the second document"), emptyList()).contextId }
                ConfigManager.activeChatContext = chat
                ui.waitUntil(60_000) { has("A helper wants to run this command:") && has("Helper: fail to read the second document") }
                assertFalse("it still works", has("· done"))
                shot("e1-ask")
                runBlocking { LiteLink.answer(LiteLink.asks.value.single(), true) }
                ui.waitUntil(60_000) { has("· done") && has("Helper: fail to read the second document · failed") && !LiteLink.running }
                ui.waitForIdle(); shot("e1-done")
            }
        } finally {
            ConfigManager.liteMode = false
        }
    }

    @Test fun aHelperThatFailsOrWantsAHelperSaysSo() = runBlocking {
        val (chat, _) = turn(null, helper("fail please") + "\n" + helper(helper("more")))
        val got = results(chat)
        assertTrue("$got", "The helper failed: " in got[0] && "the stub refused this" in got[0])
        assertTrue("$got", "Unknown tool 'helper'" in got[1].replace("\\", ""))
        assertEquals(listOf("Helper: fail please · failed"), rows(chat).take(1))
        assertEquals("the chat goes on", "assistant", LiteBackend.history(chat).messages.last().role)
    }

    @Test fun stopEndsTheHelpers() = runBlocking {
        val (chat, events) = turn(null, helper("slow long one") + "\n" + helper("slow long two")) {
            withTimeout(60_000) { while (stub.bodies.size < 3) delay(50) }
            LiteBackend.stop(LiteLink.chat!!)
        }
        assertTrue(events.any { it.str("event") == "busy" && it.bool("stopped") == true })
        assertEquals(listOf("Helper: slow long one · failed", "Helper: slow long two · failed"), rows(chat))
        val asked = stub.bodies.size
        delay(3_000)
        assertEquals("nobody asks the model any more", asked, stub.bodies.size)
    }

    @Test fun aLongDocumentIsReadToItsEnd() = runBlocking {
        val book = File(A0Lite.work(app), "book.txt")
        book.writeText("a line of the book\n".repeat(8_000) + "the code is 4711\n" + "the end\n".repeat(5_000))
        val outside = File(app.filesDir, "outside.txt").apply { writeText("the code is 1234") }          // it is there, but not in the work folder
        try {
            val (chat, _) = turn(null, helper("What is the code?", "book.txt") + "\n" + helper("x", "../outside.txt") + "\n" + helper("x", "no.txt"))
            val got = results(chat)
            assertTrue("$got", "Part 3 of 4:" in got[0] && "code is 4711" in got[0] && "NOTHING" !in got[0])
            assertTrue("$got", "there is no file ../outside.txt in the work folder" in got[1] && "there is no file no.txt" in got[2])
            assertEquals("four parts, no tools", 4, stub.bodies.count { "<part>" in it.second["messages"].toString() && it.second["tools"] == null })
        } finally {
            book.delete(); outside.delete()
        }
    }
}
