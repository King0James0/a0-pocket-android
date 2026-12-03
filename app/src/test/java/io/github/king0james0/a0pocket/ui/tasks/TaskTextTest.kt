package io.github.king0james0.a0pocket.ui.tasks

import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.PocketSchedule
import io.github.king0james0.a0pocket.api.models.PocketTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TaskTextTest {
    private val now = Instant.parse("2026-12-03T13:00:00Z")
    private fun task(state: String = "idle", type: String = "scheduled", readOnly: Boolean = false) =
        PocketTask("u", "Morning news", state, type, PocketSchedule("0", "8"), readOnly = readOnly)

    @Test
    fun contractTimesWithAnOffsetBecomeRelative() {
        assertEquals("in 5h", TaskText.relative("2026-12-03T19:00:00+01:00", now))
        assertEquals("2m ago", TaskText.relative("2026-12-03T13:58:00+01:00", now))
        assertEquals("—", TaskText.relative(null, now))
        assertEquals("—", TaskText.relative("not a time", now))
    }

    @Test
    fun aScheduledTaskShowsCronAndAWebUiTaskShowsItsKind() {
        assertEquals("0 8 * * *", TaskText.schedule(task()))
        assertEquals("Runs only when started", TaskText.schedule(task(type = "adhoc").copy(schedule = null)))
    }

    @Test
    fun theTaskCodesBecomePlainSentences() {
        assertEquals("This task is running now. Try again when it ends.",
            TaskText.refusal(PocketApiException(409, "task_busy", "server words")))
        assertEquals("server words", TaskText.refusal(PocketApiException(400, "bad_schedule", "server words")))
    }

    @Test
    fun runIsOfferedOnlyWhereTaskRunAccepts() {
        assertTrue(TaskText.canRun(task("idle")))
        assertTrue(TaskText.canRun(task("error")))
        assertFalse(TaskText.canRun(task("running")))             // 409 task_busy
        assertFalse(TaskText.canRun(task("disabled")))            // 409 task_disabled
        assertFalse(TaskText.canRun(task(readOnly = true)))       // another plugin's task
    }
}
