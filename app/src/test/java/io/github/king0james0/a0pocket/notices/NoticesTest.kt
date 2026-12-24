package io.github.king0james0.a0pocket.notices

import io.github.king0james0.a0pocket.api.models.PocketChat
import io.github.king0james0.a0pocket.api.models.PocketInboxRow
import io.github.king0james0.a0pocket.api.models.PocketTask
import io.github.king0james0.a0pocket.live.Backoff
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** N1 and N3 without Android: when the phone looks, what it tells, and when it stops. */
class NoticesTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val t0 = Instant.parse("2026-12-24T08:00:00Z").toEpochMilli()
    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()
    private fun task(id: String, next: Long?, state: String = "idle") = PocketTask(id, "Task $id", state, "scheduled", nextRun = next?.let(::iso))
    private fun row(id: Long, kind: String, read: Boolean = false) = PocketInboxRow(id, kind, "c", "u$id", "Morning news", "secret text", 0.0, read)

    @Test fun noTaskThatIsOnMeansNoWakeUp() {
        assertNull(TaskWatch.wake(TaskWatch.known(emptyList(), emptyList(), t0), t0))
        assertNull(TaskWatch.wake(TaskWatch.known(listOf(task("a", t0 + hour, "disabled")), emptyList(), t0), t0))
    }

    @Test fun theEarliestTaskPlusAMinuteAndAtMostADay() {
        val two = TaskWatch.known(listOf(task("a", t0 + 5 * hour), task("b", t0 + 2 * hour)), emptyList(), t0)
        assertEquals(t0 + 2 * hour + min, TaskWatch.wake(two, t0))
        assertEquals(t0 + 24 * hour, TaskWatch.wake(TaskWatch.known(listOf(task("a", t0 + 90 * hour)), emptyList(), t0), t0))
        assertEquals(t0 + 24 * hour, TaskWatch.wake(TaskWatch.known(listOf(task("a", null)), emptyList(), t0), t0))
        // the server's own offset counts, not the phone's
        assertEquals(t0 + hour + min, TaskWatch.wake(TaskWatch.known(listOf(PocketTask("a", "x", "idle", "scheduled", nextRun = "2026-12-24T10:00:00+01:00")), emptyList(), t0), t0))
    }

    @Test fun aRunThatGoesOnIsAskedLessAndLessAndForTwoHours() {
        var now = t0
        var known = emptyList<TaskWatch.Known>()
        val gaps = mutableListOf<Long>()
        while (now - t0 < 5 * hour) {
            known = TaskWatch.known(listOf(task("a", t0 + 24 * hour, "running")), known, now)
            val at = TaskWatch.wake(known, now)!!
            gaps += (at - now) / min
            now = at
        }
        assertEquals(listOf(3L, 6L, 12L, 15L, 15L), gaps.take(5))
        assertTrue("it stops after 2 hours: $gaps", gaps.count { it < 60 } in 9..12 && gaps.last() > 60)
    }

    @Test fun aDayWithOneDailyTaskWakesThePhoneAtMostFourTimes() {
        var now = t0 - hour
        var known = emptyList<TaskWatch.Known>()
        var wakes = 0
        while (true) {
            val running = now in t0..(t0 + 2 * min)                              // the run takes 2 minutes
            known = TaskWatch.known(listOf(task("a", if (now < t0) t0 else t0 + 24 * hour, if (running) "running" else "idle")), known, now)
            now = TaskWatch.wake(known, now)!!
            if (now >= t0 + 23 * hour) break
            wakes++
        }
        assertTrue("$wakes wake-ups", wakes in 1..4)
    }

    @Test fun onlyNewUnreadTaskResultsGiveANotice() {
        val rows = listOf(row(9, "task_no_result"), row(8, "alert"), row(7, "task_result", read = true), row(6, "task_result"), row(5, "task_result"))
        assertEquals(listOf(6L, 9L), TaskWatch.news(rows, 5).map { it.id })
        assertTrue("the first look of a phone tells nothing old", TaskWatch.news(rows, null).isEmpty())
        assertEquals(listOf("Task done: Morning news", "Task failed: Morning news"), TaskWatch.news(rows, 5).map(Notices::taskTitle))
    }

    private fun chat(id: String, running: Boolean) = PocketChat(id, "Chat $id", running = running)
    private val quick get() = Backoff(1, 2)

    @Test fun eachChatThatEndsIsToldOnceAndThenTheWaitIsOver() = runBlocking {
        val awaited = ConcurrentHashMap(mapOf("a" to 1L, "b" to 1L, "gone" to 1L))
        val told = mutableListOf<String>()
        var n = 0
        ReplyWaitService.follow(awaited, { false }, {
            if (++n == 2) error("the network is lost")
            listOf(chat("a", n < 4), chat("b", n < 6), chat("other", false))
        }, { told += it.id }, look = 1, retry = quick, now = System::currentTimeMillis)
        assertEquals(listOf("a", "b"), told)
        assertTrue(awaited.isEmpty() && n == 6)
    }

    @Test fun aMessageThatGoesOutNowKeepsTheWaitAndAnEndlessTurnEndsIt() = runBlocking {
        var n = 0
        ReplyWaitService.follow(ConcurrentHashMap(), { n < 3 }, { n++; emptyList() }, {}, look = 1, retry = quick, now = System::currentTimeMillis)
        assertEquals("it waited for the send", 3, n)
        val awaited = ConcurrentHashMap(mapOf("a" to 1L))
        val told = mutableListOf<String>()
        ReplyWaitService.follow(awaited, { false }, { listOf(chat("a", true)) }, { told += it.id }, most = 50, look = 5, retry = quick, now = System::currentTimeMillis)
        assertTrue("an hour with no reply: silent", told.isEmpty())
        n = 0
        ReplyWaitService.follow(ConcurrentHashMap(), { false }, { n++; emptyList() }, {}, look = 1, retry = quick, now = System::currentTimeMillis)
        assertEquals("nothing sent, nothing asked", 0, n)
    }
}
