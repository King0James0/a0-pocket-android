package io.github.king0james0.a0pocket.ui.tasks

import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.PocketTask
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/** The task screens' words (A6), kept apart from Compose so the unit tests reach them. */
object TaskText {
    /** A CONTRACT time (ISO 8601 with an offset, or null) as "in 3h" / "5m ago" / "—". */
    fun relative(iso: String?, now: Instant): String {
        val at = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() } ?: return "—"
        val d = Duration.between(now, at)
        val mins = d.abs().toMinutes()
        val body = when {
            mins < 1 -> return "now"
            mins < 60 -> "${mins}m"
            mins < 60 * 24 -> "${mins / 60}h"
            else -> "${mins / (60 * 24)}d"
        }
        return if (d.isNegative) "$body ago" else "in $body"
    }

    /** What the schedule line says: cron for a scheduled task, the kind for one made in the web UI. */
    fun schedule(task: PocketTask): String = when (task.type) {
        "scheduled" -> task.schedule?.cron ?: "—"
        "adhoc" -> "Runs only when started"
        "planned" -> "Planned runs"
        else -> task.type
    }

    /** A refusal as one plain sentence. The CONTRACT codes first; else the server's own sentence. */
    fun refusal(e: Throwable): String = when ((e as? PocketApiException)?.code) {
        "task_busy" -> "This task is running now. Try again when it ends."
        "task_disabled" -> "This task is off. Turn it on first."
        "task_not_found" -> "This task is not on the server any more."
        else -> e.message ?: e.javaClass.simpleName
    }

    /** A task of another plugin is shown, but the phone does not change it (CONTRACT `read_only`). */
    fun canChange(task: PocketTask): Boolean = !task.readOnly

    /** `task_run` refuses a running task (task_busy) and a task that is off (task_disabled). */
    fun canRun(task: PocketTask): Boolean = canChange(task) && task.state != "running" && task.state != "disabled"
}
