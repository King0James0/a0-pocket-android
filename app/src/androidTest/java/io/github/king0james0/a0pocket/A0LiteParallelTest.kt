package io.github.king0james0.a0pocket

import android.app.ActivityManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.config.ConfigManager.CommandMode
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList

/**
 * M1 (James, 2026-12-23: a chat stopped when he used another one): chats work at the same time, each in its own process on
 * the pinned A0 Lite. The stub's "slow" reply has 40 pieces in 10 seconds, so a chat that was ended has fewer.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteParallelTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val small = File(A0Lite.root(app), "extensions/zz_small.py")
    private lateinit var stub: StubModel

    @Before fun setUp() {
        stub = StubModel()
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        runBlocking { LiteLink.restart() }
    }

    @After fun tearDown() {
        small.delete()
        ConfigManager.commandMode = CommandMode.FREE
        LiteModel.clear()
        runBlocking { LiteLink.restart() }
        stub.close()
    }

    private suspend fun say(chat: String?, text: String) = LiteBackend.send(chat, text, emptyList()).contextId
    private suspend fun wait(what: String, seconds: Long = 60, until: suspend () -> Boolean) {
        runCatching { withTimeout(seconds * 1000) { while (!until()) delay(50) } }.onFailure { throw AssertionError("waited $seconds s for: $what", it) }
    }
    private suspend fun last(chat: String) = LiteBackend.history(chat).messages.lastOrNull()?.takeIf { it.role == "assistant" }?.content.orEmpty()
    private suspend fun whole(chat: String) = last(chat).let { "slow0 " in it && "slow39" in it }
    private fun processes() = (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).runningAppProcesses.map { it.processName }.filter { ":a0lite" in it }.sorted()

    @Test fun threeChatsWorkAtTheSameTimeAndTheFourthWaits() = runBlocking {
        val events = Collections.synchronizedList(mutableListOf<JsonObject>())
        val job = launch(start = CoroutineStart.UNDISPATCHED) { LiteLink.events.collect { events += it } }
        val first = say(null, "slow one")
        val second = say(null, "slow two")
        val third = say(null, "slow three")
        val all = listOf(first, second, third)
        assertEquals("three chats", 3, all.toSet().size)
        wait("all three to run") { all.all(LiteLink::running) }
        assertEquals(listOf(":a0lite", ":a0lite2", ":a0lite3").map { app.packageName + it }, processes())
        assertTrue("the list marks them", LiteLink.chats().filter { it.running }.map { it.id }.containsAll(all))

        val fourth = async(Dispatchers.IO) { say(null, "slow four") }
        wait("the fourth to say that it waits", 5) { LiteLink.ALL_WORK in LiteLink.waits.value.values }
        assertTrue("nobody was ended for it", all.all(LiteLink::running))
        val last = fourth.await()
        assertTrue("it no longer waits", LiteLink.waits.value.isEmpty())
        wait("every reply") { (all + last).none(LiteLink::running) && (all + last).all { whole(it) } }
        job.cancel()
        assertTrue("no error: $events", events.toList().none { it.str("event") in setOf("error", "gone") })
        for (chat in all + last) assertEquals("each event names its chat; the model was asked ${stub.requests.size} times; $chat of ${all + last}: " +
            events.toList().filter { it.str("chat") == chat }.map { it.str("event") }.fold(mutableListOf<String?>()) { l, e -> if (l.lastOrNull() != e) l += e; l }, 40, events.toList().count { it.str("event") == "delta" && it.str("chat") == chat })
        wait("the memory of the others to come back", 15) { processes().size == 1 }
        assertEquals("the last one stays open", last, LiteLink.chat)
    }

    /** James's way through the app: he goes to other chats and back; opening one starts and stops nothing. */
    @Test fun lookingAtChatsStopsNone() = runBlocking {
        val done = turn(null, "list the files here").first
        val works = say(null, "slow one")
        wait("it to run") { LiteLink.running(works) }
        repeat(3) { for (chat in listOf(done, works)) { LiteLink.warm(chat); LiteBackend.history(chat) } }
        val (_, other) = turn(done, "list the files here")                      // the other chat gets a message and answers
        assertTrue("the other chat answers meanwhile", other.any { it.str("event") == "say" } && LiteLink.running(works))
        LiteBackend.stop(done)                                                  // Stop in one chat is not Stop in the other
        wait("the whole reply") { !LiteLink.running(works) && whole(works) }
    }

    /** A chat that was done before the next one opened gives its memory back too. */
    @Test fun aFinishedChatEndsWhenAnotherOpens() = runBlocking {
        val done = turn(null, "list the files here").first
        wait("its turn to end") { !LiteLink.running(done) }
        val next = turn(null, "list the files here").first
        assertTrue("two chats", done != next)
        wait("the first one to end", 15) { !LiteLink.holds(done) && processes().size == 1 }
        assertTrue("the open one stays", LiteLink.holds(next))
    }

    @Test fun eachChatAsksForItself()= runBlocking {
        ConfigManager.commandMode = CommandMode.ASK
        val yes = say(null, "list the files here")
        val no = say(null, "list the files here")
        wait("both questions") { LiteLink.asks.value.map { it.chat }.toSet() == setOf(yes, no) }
        val asks = LiteLink.asks.value.associateBy { it.chat }
        withContext(Dispatchers.IO) { LiteLink.answer(asks.getValue(no), false); }
        wait("the refusal") { "said no" in last(no) }
        assertEquals("the other question still waits", listOf(yes), LiteLink.asks.value.map { it.chat })
        withContext(Dispatchers.IO) { LiteLink.answer(asks.getValue(yes), true) }
        wait("the answer") { "The tool said" in last(yes) }
        assertFalse("said no" in last(yes))
    }

    /** A switch of the model is for the chat's next message; what works goes on with the model it has. */
    @Test fun aSwitchLeavesTheOtherChatItsModel() = runBlocking {
        LiteModel.save(LiteModel.Choice(LiteModel.Kind.OWN, stub.url, "stub-1", ""))
        LiteLink.restart()
        val works = say(null, "slow one")
        wait("it to run") { LiteLink.running(works) }
        assertTrue(LiteLink.use(LiteModel.Choice(LiteModel.Kind.OWN, stub.url, "stub-2", ""), null))
        val (_, new) = turn(null, "list the files here")
        assertTrue("a new chat has the new model", new.any { it.str("event") == "say" } && "stub-2" == stub.bodies.last().second.str("model"))
        wait("the whole reply of the old model") { !LiteLink.running(works) && whole(works) }
        turn(works, "list the files here")
        assertEquals("its next message has the new one", "stub-2", stub.bodies.last().second.str("model"))
    }

    /** Only one engine fits in a phone. The emulator has none, so a small window stands for the chat that uses it. */
    @Test fun thePhonesModelTakesOneChatAtATime() = runBlocking {
        small.apply { parentFile!!.mkdirs() }.writeText("from extensions import pocket\npocket.WINDOW = 32768\n")
        val works = say(null, "slow one")
        wait("it to run") { LiteLink.running(works) }
        LiteModel.save(LiteModel.Choice(LiteModel.Kind.PHONE, "", "Qwen3.5 0.8B", ""))
        val next = async(Dispatchers.IO) { runCatching { say(null, "hello") }.exceptionOrNull() as? PocketApiException }
        wait("the sentence", 5) { LiteLink.PHONE_WAITS in LiteLink.waits.value.values }
        LiteLink.drop(LiteLink.waits.value.keys.single())                      // the user takes the message back
        assertEquals("dropped", next.await()?.code)
        wait("the whole reply") { !LiteLink.running(works) && whole(works) }
    }

    /**
     * James's phone, 2026-12-23: new chats that waited behind the phone model could not be found. Each is in the list
     * while it waits, and each gets its answer when he changes the model.
     */
    @Test fun newChatsThatWaitAreInTheListAndAllGetTheirAnswer() = runBlocking {
        small.apply { parentFile!!.mkdirs() }.writeText("from extensions import pocket\npocket.WINDOW = 32768\n")
        val works = say(null, "slow long one")
        wait("it to run") { LiteLink.running(works) }
        small.delete()                                                         // the chats after it have another model
        LiteModel.save(LiteModel.Choice(LiteModel.Kind.PHONE, "", "Qwen3.5 0.8B", ""))
        val texts = (1..4).map { "list the files here $it" }
        val sent = texts.map { t -> async(Dispatchers.IO) { runCatching { say(null, t) } } }
        wait("the sentence", 5) { LiteLink.PHONE_WAITS in LiteLink.waits.value.values }
        delay(1_000)
        val names = LiteLink.chats().map { it.name }
        LiteLink.use(LiteModel.Choice(LiteModel.Kind.OWN, stub.url, "stub-1", ""), null)
        val ids = sent.map { it.await().getOrThrow() }
        assertEquals("four chats", 4, ids.toSet().size)
        wait("four answers", 90) { ids.all { "The tool said" in last(it) } }
        assertTrue("the chat of the phone model went on", LiteLink.running(works) || last(works).contains("slow159"))
        assertTrue("all are in the list", LiteLink.chats().map { it.id }.containsAll(ids))
        for (t in texts) assertTrue("\"$t\" was in the list while it waited: $names", names.any { it.endsWith(t) })
        LiteBackend.stop(works)
    }

    /**
     * James's phone, 2026-12-23: he said hello and got the weather. He goes from saved chats to new ones and changes the
     * model in between, with no pause: each message is in its own chat and in no other.
     */
    @Test fun eachMessageGoesToItsOwnChat() = runBlocking {
        fun model(n: Int) = LiteModel.Choice(LiteModel.Kind.OWN, stub.url, "stub-$n", "")
        LiteModel.save(model(1))
        val said = mutableMapOf<String, MutableList<String>>()                 // what each chat must hold
        suspend fun check(chat: String?, text: String) {
            val id = say(chat, text)
            if (chat != null) assertEquals("the chat he wrote in", chat, id) else assertTrue("\"$text\" went into the old chat $id: $said", id !in said)
            said.getOrPut(id) { mutableListOf() } += text
            wait("the answer to \"$text\"") { !LiteLink.running(id) && "The tool said" in last(id) }
        }
        check(null, "weather 0")
        for (n in 1..4) {
            check(said.keys.first(), "again $n")
            LiteLink.use(model(1 + n % 2), said.keys.first())
            check(null, "hello $n")
            if (n % 2 == 0) LiteLink.restart()
        }
        for ((chat, texts) in said) assertEquals(texts, LiteBackend.history(chat).messages.filter { it.role == "user" }.map { it.content })
    }

    /** Android ended the app's own process under a turn and the user opens the app again: the turn goes on. */
    @Test fun aTurnOutlivesTheAppsOwnProcess() = runBlocking {
        val works = say(null, "slow one")
        wait("it to run") { LiteLink.running(works) }
        fun field(name: String) = LiteLink::class.java.getDeclaredField(name).apply { isAccessible = true }
        (field("sessions").get(LiteLink) as CopyOnWriteArrayList<*>).clear()          // what a new process knows: nothing
        field("latest").set(LiteLink, null)
        field("adopted").set(LiteLink, false)
        assertFalse(LiteLink.running(works))
        assertEquals("it is taken over", works, LiteLink.open(works))
        assertTrue("and it still runs", LiteLink.running(works))
        wait("the whole reply") { !LiteLink.running(works) && whole(works) }
    }
}
