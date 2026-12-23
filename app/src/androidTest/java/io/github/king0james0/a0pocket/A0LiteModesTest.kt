package io.github.king0james0.a0pocket

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.config.ConfigManager.CommandMode
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.A0LiteService
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * L8, L9, L10 below the screens, on the pinned A0 Lite with its bridge and the throwaway model ([StubModel], whose
 * first answer is a terminal command). CONTROL: with pocket.py's gate gone, "Restricted" runs the command before the
 * tap and the first test fails; with the service's startForeground gone, the last test fails.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteModesTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val key = "sk-throwaway-${System.nanoTime()}"
    private lateinit var stub: StubModel

    @Before fun setUp() {
        stub = StubModel()
        setUpLite(app, stub, key)
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        File(A0Lite.work(app), "marker-a0lite-l8.txt").writeText("l8")
    }

    @After fun tearDown() {
        ConfigManager.commandMode = CommandMode.FREE
        stub.close()
    }

    @Test fun askFirstRunsNothingBeforeTheTapAndDenyIsARefusal() = runBlocking {
        ConfigManager.commandMode = CommandMode.ASK
        val (id, denied) = turn(null, "list the files here") { events ->
            fun ran() = events.toList().any { it.str("event") == "result" }
            withTimeout(60_000) { while (LiteLink.asks.value.isEmpty() && !ran()) delay(50) }
            delay(3_000)
            assertTrue("nothing ran before the tap: ${output(events.toList())}", !ran())
            val ask = LiteLink.asks.value.single()
            assertTrue("the question shows the command: ${ask.command}", "seq 1 12" in ask.command)
            withContext(Dispatchers.IO) { LiteLink.answer(ask, false) }
        }
        val refused = output(denied)
        assertTrue("Deny reaches the model as a refusal: $refused", "said no" in refused && "marker-a0lite-l8.txt" !in refused)
        assertTrue("the model read the refusal", said(denied).contains("The tool said: The user said no"))
        assertTrue("no question is left", LiteLink.asks.value.isEmpty())
        val (_, allowed) = turn(id, "list the files here") {
            val ask = withTimeout(60_000) { while (LiteLink.asks.value.isEmpty()) delay(50); LiteLink.asks.value.single() }
            withContext(Dispatchers.IO) { LiteLink.answer(ask, true) }
        }
        assertTrue("Allow runs it: ${output(allowed)}", "marker-a0lite-l8.txt" in output(allowed) && "key-lines=0" in output(allowed))
    }

    @Test fun planOnlyRunsNothingAndTheModeIsKept() = runBlocking {
        ConfigManager.commandMode = CommandMode.PLAN
        val (id, planned) = turn(null, "list the files here")
        assertTrue("no question in Plan only", planned.none { it.str("event") == "ask" })
        assertTrue("nothing ran: ${output(planned)}", "Plan only is on" in output(planned) && "marker-a0lite-l8.txt" !in output(planned))
        ConfigManager.init(app)                         // the app starts again: the mode is read from its settings
        assertEquals("the mode survives a restart", CommandMode.PLAN, ConfigManager.commandMode)
        ConfigManager.commandMode = CommandMode.FREE    // a change reaches the running chat at once
        val (_, free) = turn(id, "list the files here")
        assertTrue("Unrestricted runs it without a question", free.none { it.str("event") == "ask" } && "marker-a0lite-l8.txt" in output(free))
    }

    @Test fun tokensShowPerTurnAndPerChat() = runBlocking {
        val (id, _) = turn(null, "list the files here")   // two model requests of 133 tokens each
        assertEquals(266L, LiteLink.usage.value[id]?.last)
        assertEquals(266L, LiteLink.usage.value[id]?.total)
        turn(id, "list the files here")
        assertEquals("Tokens: last reply 266 · this chat 532", LiteLink.usage.value[id]?.line())
        val (other, _) = turn(null, "nousage list the files here")
        assertEquals("Tokens: last reply not reported · this chat not reported", LiteLink.usage.value[other]?.line())
    }

    @Test fun aRunningTurnIsAForegroundServiceAndItsStopEndsIt() = runBlocking {
        val notes = app.getSystemService(NotificationManager::class.java)
        val (_, events) = turn(null, "slow please") { events ->
            val shown = withTimeout(20_000) {
                while (notes.activeNotifications.none { it.id == A0LiteService.NOTIFICATION_ID }) delay(100)
                notes.activeNotifications.first { it.id == A0LiteService.NOTIFICATION_ID }.notification
            }
            val services = shell("dumpsys activity services ${app.packageName}/.lite.A0LiteService")
            assertTrue("in the foreground as specialUse: $services", "isForeground=true" in services && "types=0x40000000" in services)
            assertTrue("the notification has Stop", shown.actions.orEmpty().any { it.title == "Stop" })
            assertTrue("a turn runs while it shows", events.toList().any { it.str("event") == "delta" })
            shown.actions.first { it.title == "Stop" }.actionIntent.send()
        }
        assertTrue("Stop from the notification ended the turn", events.any { it.str("event") == "busy" && it.bool("stopped") == true })
        assertTrue("the reply was cut: ${events.count { it.str("event") == "delta" }} of 40", events.count { it.str("event") == "delta" } < 40)
        withTimeout(5_000) { while (notes.activeNotifications.any { it.id == A0LiteService.NOTIFICATION_ID }) delay(100) }
        assertTrue("the service left the foreground", "isForeground=true" !in shell("dumpsys activity services ${app.packageName}/.lite.A0LiteService"))
        assertTrue("the chat is still open", LiteBackend.history(LiteLink.chat!!).messages.isNotEmpty())
    }

    private fun output(events: List<JsonObject>) = events.filter { it.str("event") == "result" }.joinToString("\n") { it.str("output").orEmpty() }
    private fun said(events: List<JsonObject>) = events.filter { it.str("event") == "say" }.joinToString("\n") { it.str("text").orEmpty() }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command))
            .bufferedReader().readText()
}
