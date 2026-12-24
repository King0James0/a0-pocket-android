package io.github.king0james0.a0pocket.notices

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.king0james0.a0pocket.R
import io.github.king0james0.a0pocket.api.models.PocketChat
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.live.Backoff
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * N1: the user sent a message to Agent Zero and left the app before the reply was there. Android gives a hidden app no
 * network, so this service keeps the live line until the replies the user waits for are ready, 60 minutes at most. It
 * starts when the app leaves the screen, never later (Android refuses that) and never without a sent message.
 */
class ReplyWaitService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Waiting for a reply", NotificationManager.IMPORTANCE_LOW))
        try {
            startForeground(ID, Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_agent)
                .setContentTitle("Waiting for Agent Zero").setOngoing(true).setContentIntent(Notices.tap(this, "wait")).build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (e: RuntimeException) {
            LogCollector.w(TAG, "startForeground refused: ${e.message}")
            stopSelf()
        }
        running = this
        if (back) stopSelf()                                    // the user was back before Android started this
        else if (!started) {
            started = true
            Live.line.keep = true
            scope.launch {
                follow(ChatsHub.awaited, ChatsHub::sendsNow, { ChatsHub.serverApi().chatsList().chats }, { ChatsHub.answered(this@ReplyWaitService, it) }, ended)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = null
        scope.cancel()
        Live.line.keep = false
        if (!Notices.onScreen(this)) Live.line.onBackground()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ReplyWait"
        private const val CHANNEL = "waiting"
        const val ID = 9
        private const val MOST_MS = 60 * 60_000L
        private var running: ReplyWaitService? = null           // main thread, as all of Android's calls here
        private var back = true
        /** The live line says that a turn has ended: look at once. */
        val ended = Channel<Unit>(Channel.CONFLATED)

        /** The app's screen goes away (MainActivity.onPause, the last moment at which Android lets a service start). */
        fun leave(context: Context) {
            back = false
            if (ConfigManager.demoMode || ConfigManager.liteMode || ChatsHub.awaited.isEmpty() && !ChatsHub.sendsNow()) return
            try {
                context.startForegroundService(Intent(context, ReplyWaitService::class.java))
            } catch (e: RuntimeException) {
                LogCollector.w(TAG, "no service: ${e.message}")
            }
        }

        /** The app is on the screen again. A service that Android still starts sees [back] and ends itself. */
        fun back() {
            back = true
            running?.stopSelf()
        }

        /**
         * Asks for the chat list until no chat of [awaited] runs any more; [answered] gets each that ended. The phone's
         * processor may sleep between two looks, so the time goes by Android's clock; [ended] wakes it early.
         */
        suspend fun follow(awaited: MutableMap<String, Long>, sends: () -> Boolean, list: suspend () -> List<PocketChat>,
                           answered: suspend (PocketChat) -> Unit, ended: Channel<Unit> = Channel(), most: Long = MOST_MS,
                           look: Long = 5_000, retry: Backoff = Backoff(), now: () -> Long = android.os.SystemClock::elapsedRealtime) {
            val began = now()
            while (awaited.isNotEmpty() || sends()) {
                val last = now() - began >= most
                val chats = runCatching { list() }.getOrNull()
                if (chats != null) {
                    retry.reset()
                    awaited.keys.toList().forEach { id ->
                        val chat = chats.firstOrNull { it.id == id }
                        if (chat?.running == true) return@forEach
                        awaited -= id
                        if (chat != null) answered(chat)       // a chat that is gone says nothing
                    }
                }
                if (last) return
                if (awaited.isEmpty() && !sends()) return
                withTimeoutOrNull(if (chats == null) retry.next() else if (now() - began < 120_000) look else 3 * look) { ended.receive() }
                    ?.let { delay(minOf(look, 500)) }           // the list may be a moment behind the event
            }
        }
    }
}
