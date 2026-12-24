package io.github.king0james0.a0pocket

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.service.notification.StatusBarNotification
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.models.PocketSchedule
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.live.PocketServer
import io.github.king0james0.a0pocket.notices.Notices
import io.github.king0james0.a0pocket.notices.ReplyWaitService
import io.github.king0james0.a0pocket.notices.TaskWakeReceiver
import io.github.king0james0.a0pocket.notices.TaskWatch
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.time.OffsetDateTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** N1-N3 on the phone: the app is really hidden (Home), and the notices are read from Android. */
@RunWith(AndroidJUnit4::class)
class NoticesOnPhoneTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app = ins.targetContext.applicationContext
    private val notes = app.getSystemService(NotificationManager::class.java)
    private var server: Agent? = null

    /** The few routes of the plugin that the notices use, on this phone; no live socket, so the app's own waits run too. */
    private class Agent {
        @Volatile var running = true
        @Volatile var tasks = ""
        @Volatile var rows = ""
        val asked = CopyOnWriteArrayList<String>()
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${socket.localPort}"

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val s = runCatching { socket.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { s.use {
                        val input = it.getInputStream().bufferedReader()
                        val head = generateSequence { input.readLine() }.takeWhile { l -> l.isNotEmpty() }.toList()
                        repeat(head.firstOrNull { l -> l.startsWith("Content-Length", true) }?.substringAfter(":")?.trim()?.toInt() ?: 0) { input.read() }
                        val route = head.first().split(" ")[1].substringAfterLast('/').substringBefore('?')
                        asked += route
                        val body = answer(route)
                        it.getOutputStream().write("HTTP/1.1 ${if (body == null) "404 no" else "200 OK"}\r\nContent-Type: application/json\r\nContent-Length: ${(body ?: "").toByteArray().size}\r\nConnection: close\r\n\r\n${body ?: ""}".toByteArray())
                    } } }
                }
            }
        }

        private fun answer(route: String): String? = when (route) {
            "chats_list" -> """{"ok": true, "chats": [{"id": "c1", "name": "Garden plan", "running": $running}]}"""
            "chat_send" -> """{"ok": true, "context_id": "c1", "message_id": "m1"}"""
            "chat_history" -> """{"ok": true, "context_id": "c1", "messages": [], "log_guid": "g", "log_version": 1, "running": $running, "paused": false}"""
            "tasks_list" -> """{"ok": true, "tasks": [$tasks]}"""
            "inbox_list" -> """{"ok": true, "items": [$rows], "unread": 0}"""
            else -> null
        }

        fun close() = socket.close()
    }

    @Before fun setUp() {
        ins.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        ConfigManager.agree(FirstStartText.VERSION)
        ConfigManager.lockApp = false
        Notices.open.value = null
        notes.cancelAll()
        Thread.sleep(1_500)                                          // the app counts as hidden 0.7 s after the last test's screen
    }

    @After fun tearDown() {
        ConfigManager.liteMode = false
        PocketServer.url = null
        PocketServer.key = null
        ChatsHub.awaited.clear()
        TaskWatch.clear()
        Live.line.stop()
        server?.close()
        notes.cancelAll()
    }

    private fun until(what: String, ms: Long = 30_000, ok: () -> Boolean) {
        // waitUntil also moves the screen's clock: with a plain sleep nothing on the screen goes on in a compose test
        if (runCatching { ui.waitUntil(ms, ok) }.isFailure)
            throw AssertionError("not in ${ms / 1000} s: $what; notices: ${posted().map { title(it) }}; asked: ${server?.asked}")
    }

    private fun title(n: StatusBarNotification) = n.notification.extras.getString(Notification.EXTRA_TITLE)
    private fun posted() = notes.activeNotifications.toList()
    private fun notice(title: String) = posted().firstOrNull { title(it) == title }
    private fun home() {
        ins.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        until("the app is hidden") { !Notices.onScreen(app) }
    }
    private fun has(text: String) = runCatching { ui.onAllNodes(hasText(text, substring = true) and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun tap(n: StatusBarNotification) = n.notification.contentIntent.send(app, 0, null, null, null, null, android.app.ActivityOptions.makeBasic()
        .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle())

    private fun pair() = Agent().also { server = it; PocketServer.url = it.url; PocketServer.key = "ph-test.key"; ConfigManager.liteMode = false }
    private fun alarm() = String(java.io.FileInputStream(ins.uiAutomation.executeShellCommand("dumpsys alarm").fileDescriptor).readBytes()).let { all ->
        all.substringAfter("pending alarms:").substringBefore("Removal history:").lines().any { it.contains("tag=") && it.contains("TaskWakeReceiver") }
    }

    @Test fun aReplyOfA0LiteWhileTheAppIsHidden() {
        val stub = StubModel()
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        ConfigManager.liteMode = true
        try {
            runBlocking { LiteLink.restart() }
            ActivityScenario.launch(MainActivity::class.java).use {
                val seen = runBlocking { LiteBackend.send(null, "hello on the screen", emptyList()).contextId }
                until("the reply on the screen", 90_000) { LiteLink.usage.value[seen]?.turned == true && !LiteLink.running(seen) }
                Thread.sleep(1_000)
                assertEquals("a reply on the screen makes no notice", null, notice(Notices.READY))

                val chat = runBlocking { LiteBackend.send(null, "slow garden story", emptyList()).contextId }
                until("it runs") { LiteLink.running(chat) }
                home()
                until("the notice", 60_000) { notice(Notices.READY) != null }
                val n = notice(Notices.READY)!!
                assertEquals("slow garden story", n.notification.extras.getString(Notification.EXTRA_TEXT))
                assertFalse("no text of the reply", n.notification.extras.keySet().any { "${n.notification.extras.get(it)}".contains("slow1") })

                runBlocking { LiteBackend.send(chat, "slow again", emptyList()) }
                until("it runs again") { LiteLink.running(chat) }
                notes.cancelAll()
                runBlocking { LiteBackend.stop(chat) }
                until("it stopped") { !LiteLink.running(chat) }
                Thread.sleep(1_000)
                assertEquals("Stop makes no notice", null, notice(Notices.READY) ?: notice(Notices.STOPPED))

                runBlocking { LiteBackend.send(chat, "fail please", emptyList()) }
                until("the notice of an error") { notice(Notices.STOPPED) != null }
                tap(notice(Notices.STOPPED)!!)
                until("the tap opens the chat") { Notices.onScreen(app) && ConfigManager.activeChatContext == chat && has("slow garden story") }
                until("a chat on the screen has no notice") { notice(Notices.STOPPED) == null }
            }
        } finally {
            runBlocking { LiteLink.restart() }
            stub.close()
            LiteModel.clear()
        }
    }

    @Test fun aReplyOfTheServerWhileTheAppIsHidden() {
        val agent = pair()
        ActivityScenario.launch(MainActivity::class.java).use {
            until("the app is open") { agent.asked.contains("chats_list") }
            val end = System.currentTimeMillis() + 3_000
            var service = false                                      // it would end itself at once: so look all the time
            val look = thread {
                val all = app.getSystemService(android.app.ActivityManager::class.java)
                @Suppress("DEPRECATION")
                while (System.currentTimeMillis() < end) if (all.getRunningServices(50).any { it.service.className == ReplyWaitService::class.java.name }) service = true
            }
            home()
            look.join()
            assertFalse("nothing sent, no service", service)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            until("the app is open again") { Notices.onScreen(app) }
            assertEquals("c1", runBlocking { ChatsHub.sendOnce("new") { ChatsHub.firstSend(app, "plan my garden", emptyList()) } })
            home()
            until("the quiet notice") { posted().any { it.id == ReplyWaitService.ID } }
            Thread.sleep(8_000)                                      // longer than the live line lives without it
            assertEquals("not before the reply", null, notice(Notices.READY))
            agent.running = false
            until("the notice", 40_000) { notice(Notices.READY) != null }
            assertEquals("Garden plan", notice(Notices.READY)!!.notification.extras.getString(Notification.EXTRA_TEXT))
            until("the wait is over") { posted().none { it.id == ReplyWaitService.ID } }
            tap(notice(Notices.READY)!!)
            until("the tap opens the chat") { Notices.onScreen(app) && ConfigManager.activeChatContext == "c1" }
            until("its notice is gone") { notice(Notices.READY) == null }

            agent.running = true
            runBlocking { ChatsHub.store.send("c1", "and the shed") }
            home()
            until("the quiet notice again") { posted().any { it.id == ReplyWaitService.ID } }
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            until("back in the app ends it") { Notices.onScreen(app) && posted().none { it.id == ReplyWaitService.ID } }
        }
    }

    /** Not a test of its own: pairs the app with a pretend server for a script that ends the app, sleeps or restarts the phone. */
    @Test fun keepTheServerOfAScript() {
        val url = InstrumentationRegistry.getArguments().getString("a0pocket_server")
        org.junit.Assume.assumeTrue(url != null)
        io.github.king0james0.a0pocket.pairing.ServerStore.save(url!!, "ph-test.key")
        ConfigManager.liteMode = false
    }

    /**
     * N1 and N3 with a REAL Agent Zero (the door gate's throwaway, its stub model on "slow"): its live line, its own "running"
     * and its scheduler, whose run the alarm finds. `a0pocket_url` and `a0pocket_code` as for the paired walk (BUILD_GATE.md).
     */
    @Test fun aRealServersReplyAndTask() {
        val given = InstrumentationRegistry.getArguments()
        val (url, code) = given.getString("a0pocket_url") to given.getString("a0pocket_code")
        org.junit.Assume.assumeTrue(url != null && code != null)
        val paired = runBlocking { PocketApi(url!!, { null }).pair(code!!, "notice test", "test") }
        PocketServer.url = url; PocketServer.key = "${paired.deviceId}.${paired.key}"
        ConfigManager.liteMode = false
        ActivityScenario.launch(MainActivity::class.java).use {
            until("the live line") { Live.line.state.value == io.github.king0james0.a0pocket.live.LineState.Live }
            val chat = runBlocking { ChatsHub.sendOnce("new") { ChatsHub.firstSend(app, "hello from the notice test", emptyList()) } }!!
            assertTrue("it runs for the server too", runBlocking { ChatsHub.serverApi().chatsList() }.chats.first { it.id == chat }.running)
            home()
            until("the quiet notice") { posted().any { it.id == ReplyWaitService.ID } }
            until("the notice", 60_000) { notice(Notices.READY) != null }
            assertEquals("the server's reply is over", false, runBlocking { ChatsHub.serverApi().chatsList() }.chats.first { it.id == chat }.running)
            tap(notice(Notices.READY)!!)
            until("the tap opens the chat with the reply") { Notices.onScreen(app) && ConfigManager.activeChatContext == chat && has("Door stub reply") }

            val at = java.time.ZonedDateTime.now().plusMinutes(2)
            runBlocking {
                ChatsHub.serverApi().taskCreate("Notice test", "say hello", PocketSchedule("${at.minute}", "${at.hour}", timezone = at.zone.id))
                TaskWatch.learn(ChatsHub.serverApi().tasksList().tasks)
            }
            home()
            until("the scheduler's run, found by the alarm", 8 * 60_000) { notice("Task done: Notice test") != null }
        }
    }

    private fun task(next: OffsetDateTime?, state: String = "idle") =
        """{"uuid": "t1", "name": "Morning news", "state": "$state", "type": "scheduled", "next_run": ${next?.let { "\"$it\"" }}}"""

    /** The alarm's own intent, as Android sends it at the time. */
    private fun wake() = PendingIntent.getBroadcast(app, 0, Intent(app, TaskWakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE).send()

    /** Found with a real Agent Zero (2026-12-24): with an empty list before it, the first result of all gave no notice. */
    @Test fun theFirstResultOfAllGivesANotice() {
        val agent = pair()
        TaskWatch.clear()
        agent.tasks = task(OffsetDateTime.now().plusHours(3))
        ActivityScenario.launch(MainActivity::class.java).use {
            until("the app learned the task") { alarm() }
            Thread.sleep(1_000)
            home()
            agent.rows = """{"id": 1, "kind": "task_result", "context_id": "t1", "task_uuid": "t1", "title": "Morning news", "preview": "x", "created_at": 1.0, "read": false}"""
            wake()
            until("the notice", 40_000) { notice("Task done: Morning news") != null }
        }
    }

    @Test fun aTaskSetsOneAlarmAndItsResultGivesOneNotice() {
        val agent = pair()
        TaskWatch.clear()
        runBlocking { TaskWatch.look() }
        assertFalse("no task, no alarm", alarm())
        agent.rows = """{"id": 4, "kind": "task_result", "context_id": "t1", "task_uuid": "t1", "title": "Old news", "preview": "x", "created_at": 1.0, "read": false}"""
        agent.tasks = task(OffsetDateTime.now().plusHours(3))
        ActivityScenario.launch(MainActivity::class.java).use {
            until("the app learned the task") { alarm() }
            until("and the list") { app.getSharedPreferences("a0pocket_tasks", 0).getLong("seen", -1) == 4L }
            home()
            agent.asked.clear()
            agent.rows = """{"id": 5, "kind": "task_result", "context_id": "t1", "task_uuid": "t1", "title": "Morning news", "preview": "secret text", "created_at": 1.0, "read": false},""" + agent.rows
            wake()
            until("the notice", 40_000) { notice("Task done: Morning news") != null }
            assertEquals("one notice, none for the old row", 1, posted().size)
            assertFalse(posted()[0].notification.extras.keySet().any { "${posted()[0].notification.extras.get(it)}".contains("secret") })
            assertEquals("one question each", listOf("tasks_list", "inbox_list"), agent.asked.filter { it in setOf("tasks_list", "inbox_list") })
            tap(posted()[0])
            until("the tap opens the task") { Notices.onScreen(app) && agent.asked.contains("task_get") }
        }
        TaskWatch.clear()                                            // Disconnect
        assertFalse("no server, no alarm", alarm())
    }
}
