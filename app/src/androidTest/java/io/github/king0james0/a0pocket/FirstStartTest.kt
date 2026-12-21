package io.github.king0james0.a0pocket

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.demo.DemoServer
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.live.PocketServer
import io.github.king0james0.a0pocket.pairing.ServerStore
import io.github.king0james0.a0pocket.ui.lock.AppLock
import io.github.king0james0.a0pocket.ui.settings.SettingsViewModel
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Stage 11 on the REAL screens: L4 and L11 (Screen 1, the two explanations, the agreement and its version), L12 (the
 * path card, the switch, a Disconnect that keeps A0 Lite) and L7 (the app lock). Screenshots go to `s8/` of the app's
 * external files folder. The lock test needs the argument `a0pocket_pin` with a PIN the rig set on the emulator;
 * without it, it checks the sentence for a phone with no screen lock. CONTROL: a piece that never shows fails its step.
 */
/** A phone that never ran the app: no server, no A0 Lite, no agreement, no lock. Each walk starts here, in any order. */
fun freshStart() {
    val ins = InstrumentationRegistry.getInstrumentation()
    ins.runOnMainSync { ServerStore.clear(); ConfigManager.forgetServer() }
    ConfigManager.liteMode = false
    ConfigManager.lockApp = false
    LiteModel.clear()
    ins.targetContext.getSharedPreferences("a0pocket_prefs", Context.MODE_PRIVATE).edit().remove("agreed_version").remove("agreed_at").commit()
    ins.runOnMainSync { AppLock.init() }
}

@RunWith(AndroidJUnit4::class)
class FirstStartTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app = ins.targetContext.applicationContext
    private val pin: String? = InstrumentationRegistry.getArguments().getString("a0pocket_pin")
    private val wait = 20_000L

    @Before fun fresh() = freshStart()

    private fun waitFor(what: String, ms: Long = wait, ok: () -> Boolean) {
        if (runCatching { ui.waitUntil(ms, ok) }.isFailure) { shot("s11-failed"); throw AssertionError("not seen in ${ms / 1000} s: $what") }
    }
    private fun shown(text: String) = ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = waitFor("\"$text\"") { shown(text) }
    private fun gone(text: String) { ui.waitForIdle(); if (shown(text)) throw AssertionError("still shown: \"$text\"") }
    private fun SemanticsNodeInteraction.inView(): SemanticsNodeInteraction {
        var p = fetchSemanticsNode().parent
        while (p != null) { if (SemanticsActions.ScrollBy in p.config) return performScrollTo(); p = p.parent }
        return this
    }
    private fun tap(text: String) {
        waitFor("\"$text\" to tap") { ui.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle(); ui.onNodeWithText(text).inView().performClick()
    }
    private fun settings() {
        waitFor("the drawer button") { ui.onAllNodes(hasContentDescription("Open chats")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Open chats").performClick(); tap("Settings")
    }
    private fun noDemo() {
        if (ui.onAllNodes(hasText("demo", substring = true, ignoreCase = true)).fetchSemanticsNodes().isNotEmpty())
            throw AssertionError("a first-start screen offers the demo")
    }
    private fun shell(cmd: String) = ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(cmd)).bufferedReader().readText()
    private fun shot(name: String) {
        val dir = File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        ins.uiAutomation.takeScreenshot()?.let { b -> File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    /** A page's picture after the change of screen and the press ripple end (the page check of section 6 reads these). */
    private fun page(name: String) { ui.waitForIdle(); Thread.sleep(1_000); shot(name) }
    /**
     * Home, then the recents view: is the middle of the app's card one colour (no text, no chat)? 95 % of the
     * pixels of the middle half must be the most common colour. Then back to the app. The picture is kept as [name].
     */
    private fun recentsCardIsBlank(name: String): Boolean {
        ins.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME); Thread.sleep(1_500)
        ins.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS); Thread.sleep(2_500)
        val b = ins.uiAutomation.takeScreenshot()
        shot(name)
        shell("am start -n ${app.packageName}/.MainActivity"); Thread.sleep(1_500)
        val counts = HashMap<Int, Int>()
        for (y in b.height * 3 / 10 until b.height * 7 / 10 step 4) for (x in b.width / 4 until b.width * 3 / 4 step 4)
            counts.merge(b.getPixel(x, y), 1, Int::plus)
        return counts.values.max() >= counts.values.sum() * 95 / 100
    }

    private fun until(what: String, ok: () -> Boolean) {
        repeat(100) { if (ok()) return; Thread.sleep(100) }
        if (!ok()) throw AssertionError("not true in 10 s: $what")
    }

    @Test fun theAgreementGatesBothPathsAndIsAskedAgainForANewText() {
        ActivityScenario.launch(MainActivity::class.java).use {
            see(FirstStartText.LITE); see(FirstStartText.LITE_LINE); see(FirstStartText.SERVER); see(FirstStartText.BOTH)
            noDemo(); page("s11-1-choose")
            tap(FirstStartText.LITE); see("What it cannot do on a phone."); see("There is no telemetry."); page("s11-2-about-lite")
            tap("Next")
            see("No warranty and no liability"); see("not liable for any loss"); see(FirstStartText.STORED); noDemo(); page("s11-3-agreement")
            tap("Not now"); see(FirstStartText.BOTH)                                       // no "I agree", no next page
            if (ConfigManager.agreedVersion != 0 || ConfigManager.agreedAt != null || ConfigManager.liteMode) throw AssertionError("Not now stored something")
            tap(FirstStartText.SERVER); see("What you need."); see("YOUR server only"); page("s11-4-about-server")
            tap("Next"); tap("I agree")
            see("Install the A0 Pocket plugin"); see("Scan the code"); see("Type the code"); noDemo(); page("s11-5-server-steps")
            if (ConfigManager.agreedVersion != FirstStartText.VERSION || ConfigManager.agreedAt == null) throw AssertionError("the agreement was not stored")
        }
        ActivityScenario.launch(MainActivity::class.java).use {                            // agreed once: A0 Lite goes to L5's page
            tap(FirstStartText.LITE); tap("Next")
            see("Model for A0 Lite"); gone("I agree")
            if (!ConfigManager.liteMode) throw AssertionError("the A0 Lite path did not turn A0 Lite on")
        }
        // a changed text (the version bump): a set-up phone is asked first, "Not now" closes the app and keeps the setup
        app.getSharedPreferences("a0pocket_prefs", Context.MODE_PRIVATE).edit().putInt("agreed_version", FirstStartText.VERSION - 1).commit()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            see("No warranty and no liability"); tap("Not now")
            until("the app closed after Not now") { s.state == Lifecycle.State.DESTROYED }
            if (!ConfigManager.liteMode) throw AssertionError("Not now dropped the setup")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            see("No warranty and no liability"); tap("I agree"); see("Message")
            if (ConfigManager.agreedVersion != FirstStartText.VERSION) throw AssertionError("the new version was not stored")
            settings(); tap("About A0 Pocket"); see("Your choice"); see("You agreed to version ${FirstStartText.VERSION}"); page("s11-13-about")
        }
    }

    @Test fun settingsShowsThePathSwitchesAndDisconnectKeepsA0Lite() {
        ConfigManager.agree(FirstStartText.VERSION)
        ConfigManager.liteMode = true
        ActivityScenario.launch(MainActivity::class.java).use {
            settings(); see("How you use A0 Pocket"); see("In use: ${FirstStartText.LITE}."); gone("Disconnect"); page("s11-6-settings-lite")
            tap("Set up ${FirstStartText.SERVER}"); see("What you need.")                // the other path's own first page
        }
        ins.runOnMainSync { DemoServer.enter() }                                          // a paired server (the demo) beside A0 Lite
        ConfigManager.liteMode = true
        ActivityScenario.launch(MainActivity::class.java).use {
            settings(); see("Contract"); tap("Switch to ${FirstStartText.SERVER}")
            until("Agent Zero in use") { !ConfigManager.liteMode }
            settings(); see("In use: ${FirstStartText.SERVER}."); see("Set up ${FirstStartText.LITE}"); page("s11-7-settings-server")
        }
        ConfigManager.liteMode = true
        ActivityScenario.launch(MainActivity::class.java).use {
            settings(); tap("Disconnect"); see("Disconnect?")
            ui.onNode(hasText("Disconnect") and hasAnyAncestor(isDialog())).performClick()
            waitFor("the server card gone") { !shown("Contract") }
            see("How you use A0 Pocket"); see("Set up ${FirstStartText.SERVER}")
            if (!ConfigManager.liteMode || PocketServer.url != null) throw AssertionError("Disconnect did more than remove the pairing")
        }
        ins.runOnMainSync { DemoServer.enter() }                                          // the server is told, from A0 Lite mode too
        ConfigManager.liteMode = true
        var told: Boolean? = null
        ins.runOnMainSync { SettingsViewModel().forget { told = it } }
        until("Disconnect finished") { told != null }
        if (told != true) throw AssertionError("Disconnect in A0 Lite mode did not tell the server")
    }

    @Test fun lockTheApp() {
        ConfigManager.agree(FirstStartText.VERSION)
        ConfigManager.liteMode = true
        val lock = hasContentDescription("Lock the app")
        ActivityScenario.launch(MainActivity::class.java).use {
            settings(); see("Lock the app")
            if (pin != null && recentsCardIsBlank("s11-9-recents-open")) throw AssertionError("CONTROL: the recents card is blank with the lock off")
            ui.onNode(lock).inView().performClick()
            if (pin == null) {                                                            // no screen lock on this phone
                see(AppLock.NO_LOCK); shot("s11-8-no-lock")
                if (ConfigManager.lockApp) throw AssertionError("the lock turned on with no screen lock")
                return
            }
            until("the lock on") { ConfigManager.lockApp }; gone(AppLock.NO_LOCK)
            ins.runOnMainSync {                                                           // 4 min 59 s away: open; 5 min: locked
                AppLock.onBackground(1_000); AppLock.onForeground(1_000 + AppLock.AWAY_MS - 1_000)
            }
            if (AppLock.locked.value) throw AssertionError("locked before 5 minutes away")
            if (!recentsCardIsBlank("s11-10-recents-locked")) throw AssertionError("the recents card shows the app with the lock on")
            see("How you use A0 Pocket")                                                  // back within 5 min: open
            if (AppLock.locked.value) throw AssertionError("locked after a short time away")
            ins.runOnMainSync { AppLock.onBackground(1_000); AppLock.onForeground(1_000 + AppLock.AWAY_MS) }
            if (!AppLock.locked.value) throw AssertionError("not locked after 5 minutes away")
            see("A0 Pocket is locked"); shot("s11-12-locked")
            val lockTexts = setOf("A0 Pocket is locked", "Use the phone's PIN, pattern, face or fingerprint to open it.", "Unlock")
            val texts = ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
                .fetchSemanticsNodes().flatMap { n -> n.config[SemanticsProperties.Text].map { it.text } }
            if (texts.isEmpty() || !lockTexts.containsAll(texts)) throw AssertionError("app content under the lock: ${texts - lockTexts}")
            if (ui.onAllNodes(hasContentDescription("Open chats")).fetchSemanticsNodes().isNotEmpty()) throw AssertionError("the drawer button under the lock")
            Thread.sleep(2_000); shot("s11-11-unlock-prompt")
            shell("input text $pin"); shell("input keyevent 66")
            until("unlocked with the PIN") { !AppLock.locked.value }
            see("Message")
        }
        ins.runOnMainSync { AppLock.init() }                                              // a cold start with the lock on asks
        if (!AppLock.locked.value) throw AssertionError("a cold start did not lock")
        ConfigManager.lockApp = false
        ins.runOnMainSync { AppLock.init() }
        if (AppLock.locked.value) throw AssertionError("locked with the switch off")
    }
}
