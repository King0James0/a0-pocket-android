package io.github.king0james0.a0pocket.live

import io.github.king0james0.a0pocket.api.FakePlugin
import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.inbox.InboxRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackoffTest {
    @Test
    fun theOldRuleIsKept() {
        val b = Backoff()
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), List(7) { b.next() })
        b.reset()
        assertEquals(1_000L, b.next())
    }
}

/** A socket that connects at once and answers hello with Agent Zero's wrapped `ok` ([helloOk]) or a refusal. */
class FakeSocket(
    private val listener: LiveSocket.Listener,
    private val log: MutableList<String>,
    private val helloOk: Boolean = true,
) : LiveSocket {
    override fun connect() { log += "connect"; listener.onConnected() }
    override fun emit(name: String, data: JsonElement, ack: ((JsonElement?) -> Unit)?) {
        log += name
        ack?.invoke(buildJsonObject {
            putJsonArray("results") { add(buildJsonObject { put("ok", true); putJsonObject("data") { put("ok", helloOk) } }) }
        })
    }
    override fun close() { log += "close"; listener.onClosed("closed by the app") }
    fun push(data: JsonElement) = listener.onEvent("a0pocket", buildJsonObject { put("data", data) })
}

class LiveLineTest {
    private val log = mutableListOf<String>()
    private var sock: FakeSocket? = null
    private val fake = FakePlugin(mapOf(
        "inbox_list?limit=50" to (200 to """{"ok": true, "items": [], "unread": 4}"""),
        "client_info" to (200 to """{"ok": true, "tz": "UTC"}"""),
    ))

    private fun line(dropMs: Long, helloOk: Boolean = true) = LiveLine(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        api = { PocketApi("https://a0.example.com", { "d.k" }, fake.client) },
        key = { "d.k" },
        inbox = InboxRepository(),
        socket = { l -> FakeSocket(l, log, helloOk).also { sock = it } },
        dropAfterMs = dropMs,
    )

    private suspend fun until(what: () -> Boolean) = withTimeout(5_000) { while (!what()) delay(10) }

    @Test
    fun onOpenItReadsTheWhatIsNewListBeforeTheSocket() = runBlocking {
        val l = line(5_000)
        l.onForeground()
        until { l.state.value == LineState.Live }
        assertTrue(fake.seen.first().url.encodedPath.endsWith("/inbox_list"))
        assertEquals(listOf("connect", "hello"), log)
        l.stop()
    }

    @Test
    fun leavingDropsTheLineAfterTheDelayAndComingBackInTimeKeepsIt() = runBlocking {
        val l = line(200)
        l.onForeground(); until { l.state.value == LineState.Live }
        l.onBackground(); delay(50); l.onForeground(); delay(400)
        assertEquals(LineState.Live, l.state.value)                     // back within the delay: kept
        l.keep = true; l.onBackground(); delay(400)
        assertEquals("N1: a reply is awaited", LineState.Live, l.state.value)
        l.keep = false
        l.onBackground(); until { l.state.value == LineState.Off }
        assertTrue(log.last() == "close")                               // CONTROL: away longer: dropped
    }

    /**
     * W1, found on the rig: Disconnect clears the address while the line builds its next socket, and socket.io's
     * IO.socket throws on the empty address ("unable to parse the host from the authority"); uncaught, that ended
     * the app. A socket that cannot start is a failed try like any other: the line waits, nothing escapes.
     */
    @Test
    fun aSocketThatCannotStartWaitsAndNothingEscapes() = runBlocking {
        val escaped = mutableListOf<Throwable>()
        val l = LiveLine(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> escaped += e }),
            api = { PocketApi("https://a0.example.com", { "d.k" }, fake.client) },
            key = { "d.k" },
            inbox = InboxRepository(),
            socket = { _ -> object : LiveSocket {
                override fun connect() { log += "connect"; throw RuntimeException("unable to parse the host from the authority") }
                override fun emit(name: String, data: JsonElement, ack: ((JsonElement?) -> Unit)?) {}
                override fun close() {}
            } },
            dropAfterMs = 5_000,
        )
        l.onForeground()
        until { l.state.value is LineState.Waiting || escaped.isNotEmpty() }
        assertEquals(emptyList<Throwable>(), escaped)
        assertTrue((l.state.value as LineState.Waiting).reason.contains("unable to parse"))
        l.stop()
    }

    @Test
    fun aRefusedHelloWaitsAndTriesAgainInsteadOfHanging() = runBlocking {
        val l = line(5_000, helloOk = false)
        l.onForeground()
        until { l.state.value is LineState.Waiting }
        assertEquals(listOf("connect", "hello", "close"), log.take(3))
        l.stop()
    }

    @Test
    fun onlyTheSubscribedChatsEventsComeThrough() = runBlocking {
        val l = line(5_000)
        l.onForeground(); until { l.state.value == LineState.Live }
        l.subscribe("A", "g", 3)
        val got = mutableListOf<String>()
        val job = launch { l.events.collect { got += it["context_id"].toString() } }
        delay(50)
        sock!!.push(buildJsonObject { put("type", "state"); put("context_id", "B") })
        sock!!.push(buildJsonObject { put("type", "state"); put("context_id", "A") })
        until { got.isNotEmpty() }
        assertEquals(listOf(JsonPrimitive("A").toString()), got)
        job.cancel(); l.stop()
    }

    @Test
    fun anInboxEventReadsTheListAndIsNotAChatEvent() = runBlocking {    // B3/B4 (CONTRACT 1.1); CONTROL: 1 read at open
        val l = line(5_000)
        l.onForeground(); until { l.state.value == LineState.Live }
        l.subscribe("A", "g", 3)
        val got = mutableListOf<String>()
        val job = launch { l.events.collect { got += it.toString() } }
        fun reads() = fake.seen.count { it.url.encodedPath.endsWith("/inbox_list") }
        assertEquals(1, reads())
        sock!!.push(buildJsonObject { put("type", "inbox"); put("unread", 5); put("newest_id", 9) })
        until { reads() == 2 }
        delay(50)
        assertEquals(emptyList<String>(), got)
        job.cancel(); l.stop()
    }
}
