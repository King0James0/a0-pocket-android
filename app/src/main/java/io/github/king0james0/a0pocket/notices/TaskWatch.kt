package io.github.king0james0.a0pocket.notices

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import io.github.king0james0.a0pocket.api.models.PocketInboxRow
import io.github.king0james0.a0pocket.api.models.PocketTask
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.live.PocketServer
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.OffsetDateTime

/**
 * N3: the result of a scheduled task of Agent Zero as a notice, also while the app is closed. The app knows each task's
 * next time from every task list it reads, and sets ONE alarm, for the earliest. The alarm starts an urgent job, because
 * a phone in deep sleep gives a request sent straight from an alarm no network (measured 2026-12-22). No task that is
 * turned on = no alarm and no request.
 */
object TaskWatch {
    /** What the phone keeps of a task: no name and no text. [since] = when this phone first saw that a run was due. */
    @Serializable
    data class Known(val uuid: String, val next: Long?, val running: Boolean, val since: Long? = null)

    private const val MIN = 60_000L
    private const val DAY = 24 * 60 * MIN
    private const val MOST = 120 * MIN                         // a run that takes longer is found by the next look
    private const val K_KNOWN = "known"
    private const val K_SEEN = "seen"
    private const val K_AT = "at"
    private const val K_FAILS = "fails"
    private const val JOB = 1

    /** The tasks that are turned on, with [before]'s start of a wait for a run that is due. */
    fun known(tasks: List<PocketTask>, before: List<Known>, now: Long): List<Known> = tasks.filter { it.state != "disabled" }.map { t ->
        val next = t.nextRun?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
        val running = t.state == "running"
        Known(t.uuid, next, running, if (running || next != null && next <= now) before.firstOrNull { it.uuid == t.uuid }?.since ?: now else null)
    }

    /**
     * When to look next, or null for never: a minute after the next run; while a run is due, after 3, 6 and 12 minutes and
     * then every 15, for 2 hours; and once a day for tasks that were made elsewhere.
     */
    fun wake(known: List<Known>, now: Long): Long? {
        if (known.isEmpty()) return null
        val times = known.mapNotNull { k ->
            val waited = k.since?.let { now - it }
            when {
                waited == null -> k.next?.plus(MIN)
                waited >= MOST -> k.next?.takeIf { it > now }?.plus(MIN)
                else -> now + if (waited < 3 * MIN) 3 * MIN else if (waited < 9 * MIN) 6 * MIN else if (waited < 21 * MIN) 12 * MIN else 15 * MIN
            }
        }
        return (times + (now + DAY)).min()
    }

    /** The task results of [rows] that this phone has not seen; [seen] = the newest row it knew, null = none yet. */
    fun news(rows: List<PocketInboxRow>, seen: Long?): List<PocketInboxRow> =
        if (seen == null) emptyList() else rows.filter { it.id > seen && !it.read && it.kind in setOf("task_result", "task_no_result") }.sortedBy { it.id }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private val prefs by lazy { app.getSharedPreferences("a0pocket_tasks", Context.MODE_PRIVATE) }
    private fun off() = ConfigManager.demoMode || ConfigManager.liteMode || PocketServer.url == null

    fun init(context: Context) { app = context.applicationContext }

    /** The app is on the screen: it learns the tasks, also those made on Agent Zero's web page. */
    fun refresh() {
        if (off()) clear() else scope.launch {
            runCatching {
                learn(ChatsHub.serverApi().tasksList().tasks)
                // what is there now is old, also when it is nothing: else the first result of all would count as old
                if (!prefs.contains(K_SEEN)) seen(ChatsHub.serverApi().inboxList().items)
            }.onFailure { LogCollector.w("TaskWatch", "no answer: ${it.message}") }
        }
    }

    /** Every task list the app reads comes here. */
    @Synchronized
    fun learn(tasks: List<PocketTask>) {
        if (off()) return clear()
        val now = System.currentTimeMillis()
        val all = known(tasks, kept(), now)
        prefs.edit().putString(K_KNOWN, Json.encodeToString(all)).putInt(K_FAILS, 0).apply()
        set(wake(all, now))
    }

    /** These rows of the what-is-new list are known; none of them gives a notice any more. */
    fun seen(rows: List<PocketInboxRow>) {
        val newest = rows.maxOfOrNull { it.id } ?: 0
        if (newest > prefs.getLong(K_SEEN, -1)) prefs.edit().putLong(K_SEEN, newest).apply()
    }

    /** No server ("Disconnect"), demo mode, or A0 Lite in use: nothing wakes the phone. */
    fun clear() {
        prefs.edit().clear().apply()
        set(null)
    }

    /** After a restart of the phone Android has no alarms: the kept time again. */
    fun again() {
        val at = prefs.getLong(K_AT, 0)
        if (at > 0) set(at)
    }

    /** One look, from the job. The tasks come first: reading them makes the server write the row of a run without a result. */
    suspend fun look() {
        if (off()) return clear()
        val done = withTimeoutOrNull(25_000) {
            while (true) {
                try {
                    val tasks = ChatsHub.serverApi().tasksList().tasks
                    val rows = ChatsHub.serverApi().inboxList().items
                    val new = news(rows, prefs.getLong(K_SEEN, -1).takeIf { it >= 0 })
                    seen(rows)
                    if (!Notices.onScreen(app)) new.forEach { Notices.task(app, it) }
                    learn(tasks)
                    LogCollector.i("TaskWatch", "looked: ${tasks.size} tasks, ${new.size} new results")
                    break
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogCollector.w("TaskWatch", "no answer: ${e.message}")
                    delay(2_000)
                }
            }
            true
        }
        if (done == null) missed()
    }

    /** The server did not answer: twice more, then at the next time of a task. No notice says so. */
    private fun missed() {
        val now = System.currentTimeMillis()
        val fails = prefs.getInt(K_FAILS, 0) + 1
        prefs.edit().putInt(K_FAILS, fails).apply()
        set(if (fails <= 2) now + 5 * MIN * fails
            else wake(kept().map { k -> k.copy(since = if (k.running || k.next != null && k.next <= now) now - MOST else null) }, now))
    }

    private fun kept(): List<Known> =
        prefs.getString(K_KNOWN, null)?.let { runCatching { Json.decodeFromString<List<Known>>(it) }.getOrNull() }.orEmpty()

    private fun set(at: Long?) {
        val alarms = app.getSystemService(AlarmManager::class.java)
        val wake = PendingIntent.getBroadcast(app, 0, Intent(app, TaskWakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        prefs.edit().putLong(K_AT, at ?: 0).apply()
        if (at == null) alarms.cancel(wake) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, wake)
    }

    /** The alarm: Android gives the urgent job the network. */
    fun start() {
        val job = JobInfo.Builder(JOB, ComponentName(app, TaskWatchJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        val jobs = app.getSystemService(JobScheduler::class.java)
        if (jobs.schedule(job.setExpedited(true).build()) != JobScheduler.RESULT_SUCCESS)        // Android's limit for urgent jobs
            jobs.schedule(job.setExpedited(false).build())
    }
}

/** The alarm of [TaskWatch]; and the phone's start or the app's update, after which it sets the alarm again. */
class TaskWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) TaskWatch.again()
        else TaskWatch.start()
    }
}

class TaskWatchJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch { TaskWatch.look(); jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true                                            // Android starts it again when it can
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
