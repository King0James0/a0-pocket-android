package io.github.king0james0.a0pocket.inbox

import io.github.king0james0.a0pocket.api.models.PocketInboxRow

/** The what-is-new list's words and where a row leads (A8), kept apart from Compose for the unit tests. */
object WhatsNewText {
    /** Option C: shown once at the top of the list, so nobody waits for a notification that never comes. */
    const val NO_PUSH = "The phone shows no notification while the app is closed. New items wait here."

    sealed interface Target {
        data class Chat(val contextId: String) : Target
        data class Task(val uuid: String) : Target
        data object Nothing : Target
    }

    fun kind(row: PocketInboxRow): String = when (row.kind) {
        "alert" -> when (row.level) {
            "error" -> "Error"
            "warning" -> "Warning"
            "success" -> "Done"
            else -> "Info"
        }
        "reply" -> "Reply"                                       // plugin 0.1.x still sends these
        "task_result" -> "Task result"
        "task_no_result" -> "Task ended with no result"
        else -> row.kind
    }

    /** A reply leads to its chat; a task row to its task (a task's own chat is not in the chat list). */
    fun target(row: PocketInboxRow): Target = when {
        row.taskUuid != null -> Target.Task(row.taskUuid)
        row.contextId != null -> Target.Chat(row.contextId)
        else -> Target.Nothing
    }

    /** `created_at` is in seconds (CONTRACT). */
    fun ago(createdAtS: Double, nowS: Double): String {
        val mins = ((nowS - createdAtS) / 60).toLong().coerceAtLeast(0)
        return when {
            mins < 1 -> "now"
            mins < 60 -> "${mins}m ago"
            mins < 60 * 24 -> "${mins / 60}h ago"
            else -> "${mins / (60 * 24)}d ago"
        }
    }

    fun badge(unread: Int): String? = when {
        unread <= 0 -> null
        unread > 99 -> "99+"
        else -> unread.toString()
    }
}
