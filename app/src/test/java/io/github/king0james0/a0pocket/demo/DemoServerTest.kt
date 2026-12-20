package io.github.king0james0.a0pocket.demo

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.PocketSchedule
import io.github.king0james0.a0pocket.live.LiveSocket
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList

/** A10: every screen's routes answer in demo mode, through the REAL client; a real server is never answered. */
class DemoServerTest {
    // Behind the demo: anything that reaches here was NOT answered by the demo.
    private val passed = Collections.synchronizedList(mutableListOf<String>())
    private val http = OkHttpClient.Builder().addInterceptor(DemoServer.interceptor).addInterceptor(Interceptor { c ->
        passed += c.request().url.toString()
        Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(599).message("passed")
            .body("".toResponseBody()).build()
    }).build()
    private val demo = PocketApi(DemoServer.URL, { DemoServer.KEY }, http)

    @Before fun on() { DemoServer.enabled = { true }; DemoServer.reset() }
    @After fun off() { DemoServer.enabled = { false } }

    @Test
    fun everyScreensRoutesAnswerWithTheContractsShapes() = runBlocking {
        assertEquals("1.2", demo.health().contract)
        assertEquals("Demo phone", demo.session().name)
        val chats = demo.chatsList().chats
        assertEquals(3, chats.size)
        assertEquals(2, demo.chatHistory(chats[0].id).messages.size)
        val made = demo.chatCreate().chat.id
        assertTrue(demo.chatPause(made, true).paused)
        assertEquals(false, demo.chatStop(made).stopped)
        assertEquals(3, demo.tasksList().tasks.size)
        val t = demo.taskCreate("Demo test task", "say hi", PocketSchedule("0", "9")).task
        assertEquals("disabled", demo.taskDisable(t.uuid).task.state)
        assertEquals("idle", demo.taskEnable(t.uuid).task.state)
        assertEquals("running", demo.taskRun(t.uuid).task.state)
        assertTrue(demo.taskGet(t.uuid).task.prompt!!.isNotEmpty())
        assertEquals(t.uuid, demo.taskDelete(t.uuid).taskId)
        val inbox = demo.inboxList()
        assertEquals(inbox.unread, demo.inboxUnreadCount().unread)
        assertEquals(1, demo.inboxMarkRead(all = true).changed)
        assertEquals(2, demo.inboxDelete(all = true).deleted)
        assertEquals("ph-demo00000000000", demo.unpair().deviceId)
        assertTrue(passed.isEmpty())
    }

    @Test
    fun theDemoHasOneProjectFolderAndMakesProjectsAndChatsInThem() = runBlocking {    // B5a
        val garden = demo.chatsList().chats.filter { it.project?.name == "garden" }.map { it.name }.toSet()
        assertEquals(setOf("Garden report", "Tomato watering"), garden)
        assertEquals(listOf("garden"), demo.projectsList().projects.map { it.name })
        val made = demo.projectCreate("Garden", "a second", "#3a86ff").project
        assertEquals("garden_2", made.name)                                   // the first is not changed
        val chat = demo.chatCreate("garden_2").chat.id
        assertEquals("garden_2", demo.chatsList().chats.single { it.id == chat }.project?.name)
        val refused = runCatching { demo.chatCreate("nope") }.exceptionOrNull() as PocketApiException
        assertEquals("project_not_found", refused.code)
        val bad = runCatching { demo.projectCreate("x", "", "blue") }.exceptionOrNull() as PocketApiException
        assertEquals("bad_request", bad.code)
        assertTrue(passed.isEmpty())
    }

    @Test
    fun theFilesAReplyNamesAreServedAndAnOutsidePathIsRefused() {    // B4: files_get in demo mode
        fun get(path: String) = http.newCall(demo.filesRequest(path)).execute()
        get("/a0/usr/workdir/garden-report.pdf").use { r ->
            assertEquals(200, r.code)
            assertTrue(r.body!!.string().startsWith("%PDF"))
        }
        get("/a0/usr/workdir/tomato.png").use { r -> assertEquals("image/png", r.body!!.contentType().toString()) }
        get("/root/garden-log.txt").use { r ->
            assertEquals(403, r.code)
            assertTrue(r.body!!.string().contains("path_forbidden"))
        }
        get("/a0/usr/workdir/gone.txt").use { r -> assertEquals(404, r.code) }
        assertTrue(passed.isEmpty())
    }

    @Test
    fun theMenuRoutesWorkInDemo() = runBlocking {                    // D1: every menu item on made-up data
        val id = demo.chatsList().chats[0].id
        val info = demo.chatInfo(id)
        assertTrue(info.tokens!! > 0 && info.contextWindow == 128000L)
        assertEquals("Walk", demo.chatUpdate(id, "name", JsonPrimitive("Walk")).name)
        assertTrue(demo.chatUpdate(id, "pinned", JsonPrimitive(true)).pinned)
        assertTrue(demo.chatUpdate(id, "archived", JsonPrimitive(true)).archived)
        val listed = demo.chatsList().chats.first { it.id == id }
        assertTrue(listed.pinned && listed.archived)
        assertEquals("researcher", demo.chatUpdate(id, "agent_profile", JsonPrimitive("researcher")).agentProfile)
        assertEquals(true, demo.chatUpdate(id, "model_preset", JsonPrimitive("Efficiency")).modelPreset?.chosenHere)
        assertEquals(false, demo.chatUpdate(id, "model_preset", JsonNull).modelPreset?.chosenHere)
        assertEquals(2, demo.chatCompact(id, "stats").stats!!.messageCount)
        assertTrue(demo.chatCompact(id, "compact").started)
        assertEquals(1, demo.chatHistory(id).messages.size)
        try { demo.chatCompact(id, "stats"); fail("no refusal") }                    // one message left: A0's sentence
        catch (e: PocketApiException) { assertEquals("agent_zero_refused", e.code) }
        try { demo.chatUpdate(id, "agent_profile", JsonPrimitive("nobody")); fail("no refusal") }
        catch (e: PocketApiException) { assertEquals(404, e.status) }
        assertTrue(passed.isEmpty())
    }

    @Test
    fun anAlertReachesTheSocketAsAnInboxEvent() = runBlocking {      // D1: the bell rings in demo too
        val events = CopyOnWriteArrayList<JsonObject>()
        val s = DemoServer.socket(object : LiveSocket.Listener {
            override fun onConnected() {}
            override fun onEvent(name: String, data: JsonElement?) { if (name == "a0pocket") events += data!!.jsonObject["data"]!!.jsonObject }
            override fun onClosed(reason: String) {}
        })
        s.connect()
        s.emit("hello", buildJsonObject { put("key", DemoServer.KEY); put("contract", "1.1") }, null)
        val first = demo.inboxList().items.maxOf { it.id }
        demo.chatSend(demo.chatsList().chats[0].id, "hello")
        val until = System.currentTimeMillis() + 15_000
        fun newest() = events.filter { it["type"]?.jsonPrimitive?.content == "inbox" }
            .maxOfOrNull { it["newest_id"]!!.jsonPrimitive.content.toLong() } ?: 0L
        while (System.currentTimeMillis() < until && newest() <= first) Thread.sleep(50)
        s.close()
        assertTrue(events.any { it["type"]?.jsonPrimitive?.content == "inbox" && it["context_id"] == null })
        assertTrue(newest() > first)
        val row = demo.inboxList().items.first()
        assertEquals("alert", row.kind); assertEquals("success", row.level)
        assertTrue(demo.inboxList().items.none { it.kind == "reply" })                // 0.2.0: replies make no row
    }

    @Test
    fun theDemoRefusesAsTheContractDoes() = runBlocking {
        try { demo.taskRun("demo-task-off"); fail("no refusal") }
        catch (e: PocketApiException) { assertEquals(409, e.status); assertEquals("task_disabled", e.code) }
        try { demo.chatHistory("nope"); fail("no refusal") }
        catch (e: PocketApiException) { assertEquals("chat_not_found", e.code) }
    }

    @Test
    fun aRealServerIsNeverAnswered() = runBlocking {                 // CONTROL for the test above
        val real = PocketApi("https://a0.example.com:8443", { "k" }, http)
        try { real.health(); fail("answered") } catch (e: PocketApiException) { assertEquals(599, e.status) }
        DemoServer.enabled = { false }
        try { demo.health(); fail("answered with demo mode off") } catch (e: PocketApiException) { assertEquals(599, e.status) }
        assertEquals(2, passed.size)
    }

    @Test
    fun aSentMessageGetsAReplyOverTheSocketThatStartsWithReplace() = runBlocking {
        val events = CopyOnWriteArrayList<JsonObject>()          // the demo appends from another thread while the test reads
        val acks = CopyOnWriteArrayList<JsonElement?>()
        val s = DemoServer.socket(object : LiveSocket.Listener {
            override fun onConnected() {}
            override fun onEvent(name: String, data: JsonElement?) { if (name == "a0pocket") events += data!!.jsonObject["data"]!!.jsonObject }
            override fun onClosed(reason: String) {}
        })
        s.connect()
        val id = demo.chatsList().chats[0].id
        s.emit("hello", buildJsonObject { put("key", DemoServer.KEY); put("contract", "1.0") }) { acks += it }
        s.emit("subscribe", buildJsonObject { put("context_id", id) }) { acks += it }
        demo.chatSend(id, "hello")
        val until = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < until && events.none { it["type"]?.jsonPrimitive?.content == "message" && it["role"]?.jsonPrimitive?.content == "assistant" }) Thread.sleep(50)
        s.close()
        val deltas = events.filter { it["type"]?.jsonPrimitive?.content == "delta" }
        assertTrue(deltas.size >= 2)
        assertTrue(deltas.first()["replace"]!!.jsonPrimitive.boolean)              // CONTRACT: the first delta replaces
        assertTrue(deltas.drop(1).none { it["replace"]!!.jsonPrimitive.boolean })
        val final = events.last { it["type"]?.jsonPrimitive?.content == "message" }["content"]!!.jsonPrimitive.content
        assertEquals(final, deltas.joinToString("") { it["text"]!!.jsonPrimitive.content })   // the app's rebuild
        assertEquals(false, events.last { it["type"]?.jsonPrimitive?.content == "state" }["running"]!!.jsonPrimitive.boolean)
        assertEquals(2, acks.size)
    }
}
