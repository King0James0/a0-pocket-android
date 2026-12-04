package io.github.king0james0.a0pocket.inbox

import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import io.github.king0james0.a0pocket.util.LogCollector

/**
 * B4: the phone's own notification sound, once for a new what-is-new item while the app is open (James's
 * O3: no sound file in the app). It plays on the notification stream, so the phone's silent and vibrate
 * modes keep it quiet, and it needs no permission. Settings turns it off (ConfigManager.newItemSound).
 */
object Chime {
    fun play(context: Context) {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return
            val tone = RingtoneManager.getRingtone(context, uri) ?: return
            tone.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            tone.play()
            LogCollector.i("Chime", "new item: notification sound played")
        }.onFailure { LogCollector.w("Chime", "no sound: ${it.message}") }
    }
}
