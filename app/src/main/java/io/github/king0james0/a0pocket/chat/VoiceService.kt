package io.github.king0james0.a0pocket.chat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import io.github.king0james0.a0pocket.MainActivity
import io.github.king0james0.a0pocket.R
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/**
 * B6: the app's one voice recording. Android sends silent audio to an app in the background unless a foreground
 * service of type `microphone` runs (measured on a real phone, 2026-12-07: about -87 dB after a minimize), so the
 * recorder lives here and not in the screen. [VoiceService] keeps it in the foreground until Stop (in the app or in
 * the notification) or [VoiceRecorder.MAX_BYTES]; the file then goes to the composer of the chat it was started in.
 */
object VoiceNote {
    /** The running recording: its chat ("" = a New chat) and when it started. */
    data class Now(val key: String, val startedAtMs: Long)

    private val _now = MutableStateFlow<Now?>(null)
    val now: StateFlow<Now?> = _now
    private val _done = MutableStateFlow<Map<String, List<File>>>(emptyMap())
    /** Finished notes their chat's composer has not taken yet, by chat. */
    val done: StateFlow<Map<String, List<File>>> = _done
    private var recorder: VoiceRecorder? = null

    /** A tap on Record, while the app is on the screen (Android starts a microphone service only then). */
    fun start(context: Context, key: String) {
        if (_now.value != null) return
        context.startForegroundService(Intent(context, VoiceService::class.java).putExtra(VoiceService.KEY, key))
    }

    @Synchronized
    internal fun begin(context: Context, key: String): Now? {
        _now.value?.let { return it }
        val rec = VoiceRecorder(context.applicationContext)
        rec.start(onFull = ::stop) ?: return null
        recorder = rec
        return Now(key, System.currentTimeMillis()).also { _now.value = it }
    }

    @Synchronized
    fun stop() {
        val now = _now.value ?: return
        val file = recorder?.stop()?.first
        recorder = null
        _now.value = null
        if (file != null) _done.value = _done.value + (now.key to _done.value[now.key].orEmpty() + file)
    }

    @Synchronized
    fun take(key: String): List<File> = _done.value[key].orEmpty().also { _done.value = _done.value - key }
}

/** B6: the foreground service of type `microphone` and its notification (the time recorded, Stop). */
class VoiceService : Service() {
    companion object {
        const val KEY = "key"
        const val STOP = "io.github.king0james0.a0pocket.voice.STOP"
        const val NOTIFICATION_ID = 7
        private const val CHANNEL = "voice_note"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            VoiceNote.stop()
            return START_NOT_STICKY
        }
        // DEFAULT, not LOW: a LOW one sits folded under "Silent" and its Stop shows only after a tap on the arrow
        // (measured on the rig emulator); no sound and no vibration, so it never alerts
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Voice recording", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
            })
        // in the foreground BEFORE the microphone opens, or the first second is already silent
        try {
            startForeground(NOTIFICATION_ID, notification(System.currentTimeMillis()), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: RuntimeException) {
            LogCollector.w("VoiceService", "startForeground refused: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        val now = VoiceNote.begin(this, intent?.getStringExtra(KEY).orEmpty())
        if (now == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(now.startedAtMs))
        scope.launch {
            VoiceNote.now.first { it == null }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        VoiceNote.stop()                       // the system ended the service: keep what was recorded
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(startedAtMs: Long): Notification {
        val stop = PendingIntent.getService(this, 0, Intent(this, VoiceService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_voice)
            .setContentTitle("Recording a voice note")
            .setContentText("Stop ends it. The note goes to its chat.")
            .setWhen(startedAtMs).setShowWhen(true).setUsesChronometer(true)
            .setOngoing(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }
}
