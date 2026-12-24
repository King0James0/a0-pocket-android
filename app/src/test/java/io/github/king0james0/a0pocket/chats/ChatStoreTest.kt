package io.github.king0james0.a0pocket.chats

import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.PocketHistory
import io.github.king0james0.a0pocket.api.models.PocketMessage
import io.github.king0james0.a0pocket.api.models.PocketSent
import io.github.king0james0.a0pocket.ui.chats.Row_
import io.github.king0james0.a0pocket.ui.chats.rowsOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** The chat store's guards: each test names the old app's fixed bug it keeps. */
class ChatStoreTest {
    private class Fake : ChatBackend {
        var running = false
        var historyError: PocketApiException? = null
        val messages = mutableListOf<PocketMessage>()
        val sent = mutableListOf<String>()
        var sendGate: CompletableDeferred<Unit>? = null
        var sendFails = false
        var histories = 0
        var error: String? = null

        override suspend fun history(contextId: String, beforeNo: Int?): PocketHistory {
            histories++
            historyError?.let { throw it }
            return PocketHistory(true, contextId, messages.toList(), "g1", 7, running, false, error)
        }

        override suspend fun send(contextId: String?, text: String, attachments: List<String>): PocketSent {
            sendGate?.await()
            if (sendFails) throw PocketApiException(500, "server_error", "down")
            sent += text
            return PocketSent(true, contextId ?: "new", "m")
        }

        override suspend fun intervene(contextId: String, text: String, attachments: List<String>) =
            PocketSent(true, contextId, "m", intervened = true)

        override suspend fun pause(contextId: String, paused: Boolean) {}
        override suspend fun stop(contextId: String) {}
        override fun drop(contextId: String) { sendGate!!.completeExceptionally(PocketApiException(0, "dropped", "")); sendGate = null }
    }

    /** M1: a message that waits for its chat's place can be taken back; the one behind it goes instead, with no error on screen. */
    @Test
    fun aWaitingMessageCanBeTakenBack() = runBlocking {
        val f = Fake().apply { sendGate = CompletableDeferred() }
        val s = ChatStore(f, this, subscribe = { _, _, _ -> })
        s.open("a")
        launch { s.send("a", "first") }
        repeat(3) { yield() }
        s.send("a", "second")
        s.unqueue("a", s.view("a").value.queue.last().key)
        assertEquals("CONTROL: one that is not on its way drops nothing", listOf("first"), s.view("a").value.queue.map { it.text })
        s.send("a", "third")
        s.unqueue("a", s.view("a").value.queue.first().key)
        repeat(10) { yield() }
        assertEquals(listOf("third"), f.sent)
        assertTrue(s.view("a").value.queue.isEmpty() && s.view("a").value.error == null)
    }

    /** E1: A0 Lite's first message fails before the chat's screen opens; the screen's first read must not wipe the reason. */
    @Test
    fun anErrorTheBackendKeepsStaysAfterTheChatIsRead() = runBlocking {
        val f = Fake().apply { error = "No model is set." }
        val s = ChatStore(f, this, subscribe = { _, _, _ -> })
        s.note("a", "No model is set.")
        s.open("a")
        assertEquals("No model is set.", s.view("a").value.error)
        f.error = null                                              // CONTROL: a server keeps none, so a read clears the old one
        s.reload("a")
        assertEquals(null, s.view("a").value.error)
    }

    private fun ev(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject
    private fun msg(no: Int, text: String, final: Boolean = true, ts: Double = 1_764_770_000.0) =
        PocketMessage(no, "id$no", if (no % 2 == 0) "user" else "assistant", text, ts, final)

    @Test
    fun deltasGrowAReplyAndReplaceSetsTheWholeText() {
        var b = listOf<Bubble>()
        b = ChatStore.delta(b, ev("""{"type":"delta","context_id":"c","message_id":"x","no":3,"replace":false,"text":"Two "}"""))
        b = ChatStore.delta(b, ev("""{"type":"delta","context_id":"c","message_id":"x","no":3,"replace":false,"text":"meet"}"""))
        assertEquals("Two meet", b.single().text)
        b = ChatStore.delta(b, ev("""{"type":"delta","context_id":"c","message_id":"x","no":3,"replace":true,"text":"Two meetings"}"""))
        assertEquals("Two meetings", b.single().text)
    }

    @Test
    fun aFinalMessageReplacesItsNoAndTakesNoLateDelta() {
        val b = ChatStore.merge(listOf(Bubble(3, "x", "assistant", "Two me", 1.0, false)), listOf(Bubble(3, "x", "assistant", "Two meetings.", 1.0, true)))
        assertEquals("Two meetings.", b.single().text)
        val after = ChatStore.delta(b, ev("""{"type":"delta","context_id":"c","no":3,"replace":false,"text":"!!"}"""))
        assertEquals("Two meetings.", after.single().text)
    }

    @Test
    fun anEventOfAnotherChatIsDropped() = runBlocking {
        val f = Fake()
        val s = ChatStore(f, this, subscribe = { _, _, _ -> })
        s.open("a")
        s.onEvent(ev("""{"type":"state","context_id":"b","running":true,"paused":false}"""))
        assertFalse(s.view("a").value.running)
        assertFalse(s.view("b").value.running)
    }

    /** B11: chat A's running state never shows on chat B. */
    @Test
    fun stateIsPerChat() = runBlocking {
        val f = Fake()
        val s = ChatStore(f, this, subscribe = { _, _, _ -> })
        s.open("a")
        s.onEvent(ev("""{"type":"state","context_id":"a","running":true,"paused":false,"log_version":8}"""))
        assertTrue(s.view("a").value.running)
        assertFalse(s.view("b").value.running)
    }

    /** B10: a queued message leaves the queue only after its send succeeded; a failed send keeps it. */
    @Test
    fun theQueueHeadStaysUntilItsSendSucceeded() = runBlocking {
        val f = Fake().apply { running = true }
        val s = ChatStore(f, this, subscribe = { _, _, _ -> })
        s.open("a")
        s.send("a", "first")
        assertEquals(listOf("first"), s.view("a").value.queue.map { it.text })      // CONTROL: running = queued, not sent
        assertTrue(f.sent.isEmpty())
        f.sendFails = true
        s.onEvent(ev("""{"type":"state","context_id":"a","running":false,"paused":false}"""))
        repeat(5) { yield() }
        assertEquals(listOf("first"), s.view("a").value.queue.map { it.text })
        f.sendFails = false
        s.onEvent(ev("""{"type":"state","context_id":"a","running":false,"paused":false}"""))
        repeat(5) { yield() }
        assertEquals(listOf("first"), f.sent)
        assertTrue(s.view("a").value.queue.isEmpty())
    }

    /** B10: cancelling the caller (a closed screen, a cut stream) does not drop a send already started. */
    @Test
    fun aStartedSendFinishesWhenItsCallerIsCancelled() = runBlocking {
        val f = Fake().apply { sendGate = CompletableDeferred() }
        val s = ChatStore(f, this, subscribe = { _, _, _ -> })
        s.open("a")
        val job = launch { s.send("a", "keep me") }
        repeat(3) { yield() }
        job.cancel()
        f.sendGate!!.complete(Unit)
        job.join()
        assertEquals(listOf("keep me"), f.sent)
        assertTrue(s.view("a").value.queue.isEmpty())
    }

    /** B19: on open, the server's `running` decides; a queue waiting on an idle chat is sent. */
    @Test
    fun openingAnIdleChatSendsItsQueue() = runBlocking {
        val f = Fake().apply { running = true }
        val s = ChatStore(f, this, subscribe = { _, _, _ -> })
        s.open("a")
        s.send("a", "later")
        assertTrue(f.sent.isEmpty())
        f.running = false
        s.open("a")
        assertEquals(listOf("later"), f.sent)
    }

    /** B23: a chat the server does not have gets no live subscription. */
    @Test
    fun anUnknownChatIsGoneAndNotSubscribed() = runBlocking {
        val f = Fake().apply { historyError = PocketApiException(404, "chat_not_found", "gone") }
        var subscribed = 0
        val s = ChatStore(f, this, subscribe = { _, _, _ -> subscribed++ })
        s.open("a")
        assertTrue(s.view("a").value.gone)
        assertEquals(0, subscribed)
        f.historyError = null
        s.open("b")
        assertEquals(1, subscribed)                                                  // CONTROL: a known chat is subscribed
    }

    @Test
    fun theSubscriptionStartsFromTheHistoryVersionAndAdvancesWithState() = runBlocking {
        val f = Fake()
        val seen = mutableListOf<Pair<String?, Int?>>()
        val advanced = mutableListOf<Int>()
        val s = ChatStore(f, this, subscribe = { _, g, v -> seen += g to v }, advance = { advanced += it })
        s.open("a")
        s.onEvent(ev("""{"type":"state","context_id":"a","running":true,"paused":false,"log_version":9}"""))
        assertEquals(listOf<Pair<String?, Int?>>("g1" to 7), seen)
        assertEquals(listOf(9), advanced)
    }

    @Test
    fun aResetDropsTheMessagesAndReadsTheHistoryAgain() = runBlocking {
        val f = Fake().apply { messages += msg(0, "hi") }
        val s = ChatStore(f, this, subscribe = { _, _, _ -> })
        s.open("a")
        val before = f.histories
        f.messages.clear()
        s.onEvent(ev("""{"type":"reset","context_id":"a","log_guid":"g2"}"""))
        repeat(5) { yield() }
        assertEquals(before + 1, f.histories)
        assertTrue(s.view("a").value.messages.isEmpty())
    }

    /** A growing reply (James's phone, 2026-12-24: a full core): few drawings, the first at once, and the end is never lost. */
    @Test
    fun aGrowingReplyIsDrawnAFewTimesASecond() = runBlocking {
        val chat = MutableStateFlow(ChatView("a"))
        val drawn = mutableListOf<ChatView>()
        val screen = launch { chat.paced().collect { drawn += it } }
        yield()
        for (n in 1..60) {
            chat.value = ChatView("a", listOf(Bubble(0, "m", "assistant", "x".repeat(n), 0.0, false)), running = true)
            delay(10)
            if (n == 1) assertEquals("the first piece shows at once", "x", drawn.last().messages.single().text)
        }
        chat.value = chat.value.copy(running = false)
        delay(600)
        screen.cancel()
        assertTrue("60 pieces, ${drawn.size} drawings", drawn.size in 3..10)
        assertEquals(60, drawn.last().messages.single().text.length)
        assertFalse(drawn.last().running)
    }

    /** B20: the working row is IN the list (after the messages), and day lines split the days. */
    @Test
    fun rowsHaveDayLinesAndTheWorkingRowInTheList() {
        val day1 = 1_764_770_000.0
        val day2 = day1 + 86_400
        val today = LocalDate.ofEpochDay((day2 / 86_400).toLong())
        val rows = rowsOf(listOf(Bubble(0, "a", "user", "x", day1, true), Bubble(1, "b", "assistant", "y", day2, true)),
            listOf(Queued(1, "q")), running = true, activity = listOf("Using tool"), zone = ZoneOffset.UTC, today = today)
        assertEquals(listOf("Day", "Message", "Day", "Message", "Working", "Waiting"), rows.map { it::class.simpleName })
        assertEquals("Today", (rows[2] as Row_.Day).label)
        assertEquals("Yesterday", (rows[0] as Row_.Day).label)
    }
}
