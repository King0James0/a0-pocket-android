package io.github.king0james0.a0pocket

import android.app.NotificationManager
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.chat.VoiceNote
import io.github.king0james0.a0pocket.chat.VoiceService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B6: a voice note records in a foreground service of type `microphone` (0x80), the only kind Android lets hear
 * the microphone while the app is in the background, with a notification that shows the time and Stop. Stop
 * from the notification ends the service and gives the file, as long as the time recorded, to its chat.
 * CONTROL: before the start no service runs and no file waits; the service's type is read from the system.
 */
@RunWith(AndroidJUnit4::class)
class VoiceServiceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()   // the app is on the screen, as for a tap on Record

    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app = ins.targetContext

    private fun shell(cmd: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(cmd)).bufferedReader().readText()

    private fun service(): String = shell("dumpsys activity services ${app.packageName}")

    private fun waitFor(seconds: Int, check: () -> Boolean): Boolean {
        repeat(seconds * 10) { if (check()) return true; Thread.sleep(100) }
        return check()
    }

    @Test
    fun aVoiceNoteRecordsInAMicrophoneServiceAndStopsFromItsNotification() {
        ins.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.RECORD_AUDIO)
        ins.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val key = "voice-test"
        VoiceNote.take(key)
        assertNull(VoiceNote.now.value)                                        // CONTROL: nothing records yet
        assertTrue(!service().contains("VoiceService"))

        VoiceNote.start(app, key)
        assertTrue("the recording did not start", waitFor(5) { VoiceNote.now.value != null })
        val started = System.currentTimeMillis()
        val record = service()
        assertTrue(record, record.contains("isForeground=true") && record.contains("types=0x00000080"))

        val shown = app.getSystemService(NotificationManager::class.java).activeNotifications
            .firstOrNull { it.id == VoiceService.NOTIFICATION_ID }
        assertNotNull("no notification", shown)
        val note = shown!!.notification
        assertTrue("the notification shows no time", note.extras.getBoolean("android.showChronometer"))
        val stop = note.actions.single()
        assertEquals("Stop", stop.title.toString())

        Thread.sleep(3_000)
        stop.actionIntent.send()                                              // the notification's own Stop
        assertTrue("Stop did not end the recording", waitFor(5) { VoiceNote.now.value == null })
        val recorded = System.currentTimeMillis() - started
        assertTrue("the service still runs", waitFor(5) { !service().contains("VoiceService") })

        val file = VoiceNote.take(key).single()
        assertTrue(file.length() > 0)
        val ms = MediaMetadataRetriever().use { it.setDataSource(file.path); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() }
        assertTrue("the file is $ms ms for $recorded ms recorded", ms in (recorded - 1_500)..(recorded + 1_500))
        file.delete()
    }
}
