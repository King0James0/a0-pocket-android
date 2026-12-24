package io.github.king0james0.a0pocket.notices

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.king0james0.a0pocket.MainActivity
import io.github.king0james0.a0pocket.R
import io.github.king0james0.a0pocket.api.models.PocketInboxRow
import io.github.king0james0.a0pocket.inbox.WhatsNewText
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * N1-N3: one notice when a reply or a scheduled task is ready while the app is not on the screen. It names the chat or
 * the task and shows no text of the result, for a lock screen shows it too. There is no switch (James, 2026-12-22).
 */
object Notices {
    const val READY = "Your reply is ready"
    const val STOPPED = "A0 Lite stopped. Open the app to see why."
    private const val CHANNEL = "ready"
    private const val CHAT = 20
    private const val TASK = 21
    private const val EXTRA_CHAT = "notice_chat"
    private const val EXTRA_LITE = "notice_lite"
    private const val EXTRA_TASK = "notice_task"

    /** Where a tapped notice leads; the main screen opens it, after the lock ("Lock the app"), and sets it back to null. */
    data class Open(val target: WhatsNewText.Target, val lite: Boolean)
    val open = MutableStateFlow<Open?>(null)

    fun taskTitle(row: PocketInboxRow) = (if (row.kind == "task_result") "Task done: " else "Task failed: ") + row.title

    /** True while the app's screen is in front. It asks Android, so A0 Lite's own processes can ask it too. */
    fun onScreen(context: Context): Boolean = context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
        .any { it.processName == context.packageName && it.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND }

    fun answer(context: Context, chat: String, name: String, lite: Boolean, failed: Boolean = false) {
        if (!onScreen(context)) post(context, chat, CHAT, if (failed) STOPPED else READY, name, tap(context, chat) {
            putExtra(EXTRA_CHAT, chat).putExtra(EXTRA_LITE, lite)
        })
    }

    fun task(context: Context, row: PocketInboxRow) =
        post(context, "${row.id}", TASK, taskTitle(row), null, tap(context, "task ${row.id}") { putExtra(EXTRA_TASK, row.taskUuid) })

    /** The chat is on the screen now: its notice has done its work. */
    fun seen(context: Context, chat: String) = manager(context).cancel(chat, CHAT)

    /** The start of the app by a tap on a notice; any other start leaves [open] as it is. */
    fun opened(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val chat = intent.getStringExtra(EXTRA_CHAT)
        val task = intent.getStringExtra(EXTRA_TASK)
        if (chat != null) open.value = Open(WhatsNewText.Target.Chat(chat), intent.getBooleanExtra(EXTRA_LITE, false))
        else if (task != null) open.value = Open(WhatsNewText.Target.Task(task), false)
    }

    /** The tap on a notice. [key] goes into the action: Android takes two that differ only in their extras for the same one. */
    fun tap(context: Context, key: String, more: Intent.() -> Intent = { this }): PendingIntent = PendingIntent.getActivity(context, 0,
        Intent(context, MainActivity::class.java).setAction("notice $key").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).more(),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    private fun post(context: Context, tag: String, id: Int, title: String, text: String?, tap: PendingIntent) {
        val m = manager(context)
        m.createNotificationChannel(NotificationChannel(CHANNEL, "Replies and tasks", NotificationManager.IMPORTANCE_DEFAULT))
        m.notify(tag, id, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_agent)
            .setContentTitle(title).setContentText(text).setContentIntent(tap).setAutoCancel(true).build())
    }
}
