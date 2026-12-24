package io.github.king0james0.a0pocket

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import io.github.king0james0.a0pocket.demo.DemoServer
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.models.PocketSchedule
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.live.PocketServer
import io.github.king0james0.a0pocket.config.ConfigManager
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * One walk through pairing, chat, tasks, the what-is-new list and settings, on the REAL screens.
 * - No arguments: the walk runs on demo mode (any emulator, no network).
 * - `a0pocket_url` and `a0pocket_code` (see BUILD_GATE.md): it pairs on the real "Type the code" screen with the
 *   throwaway door container, whose stub model answers every chat, so every screen talks to a real plugin.
 * It starts on Screen 1 (L4), so the app must have no data: `adb shell pm clear io.github.king0james0.a0pocket`.
 * The demo has no button on any first-start screen (L11): the walk reaches it by its test path, DemoServer.enter().
 * Its CONTROL: a reply that never comes, or a screen text that changed, fails the step that waits for it.
 */
@RunWith(AndroidJUnit4::class)
class WalkTest {
    @get:Rule val ui = createEmptyComposeRule()

    private val args = InstrumentationRegistry.getArguments()
    private val url: String? = args.getString("a0pocket_url")
    private val code: String? = args.getString("a0pocket_code")
    private val wait = 20_000L
    private var taskName = "Morning summary"                                // the demo's task, or the one made below

    private fun waitFor(what: String, ms: Long = wait, ok: () -> Boolean) {
        if (runCatching { ui.waitUntil(ms, ok) }.isFailure) throw AssertionError("not seen in ${ms / 1000} s: $what")
    }
    private fun shown(text: String, exact: Boolean) = ui.onAllNodes(hasText(text, substring = !exact)).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String, exact: Boolean = false, ms: Long = wait) = waitFor("\"$text\"", ms) { shown(text, exact) }

    /** Scrolls a node into view when it sits in a scrolling screen (Settings, Terminal and the pair screen are taller than a phone). */
    private fun SemanticsNodeInteraction.inView(): SemanticsNodeInteraction {
        var p = fetchSemanticsNode().parent
        while (p != null) { if (SemanticsActions.ScrollBy in p.config) return performScrollTo(); p = p.parent }
        return this
    }
    private fun tap(text: String) { see(text, exact = true); ui.onNodeWithText(text).inView().performClick() }
    private fun type(field: String, text: String) { see(field, exact = true); ui.onNodeWithText(field).inView().performTextInput(text) }

    /** The drawer opens with its button only: a swipe from the left edge is Android's Back gesture. */
    private fun drawer(item: String) { ui.onNodeWithContentDescription("Open chats").performClick(); tap(item) }

    /** Pairs through the REAL "Type the code" screen, then makes one task with the key that screen kept. */
    private fun pairOnScreen(url: String, code: String) {
        tap("Type")
        type("Address", url)
        type("Code", code)
        tap("Pair")
        waitFor("a kept key after Pair") { PocketServer.key != null }
        taskName = "walk task ${System.currentTimeMillis() % 1_000_000}"   // its own name: a rerun on the same server finds only its own card
        runBlocking { ChatsHub.api().taskCreate(taskName, "say hi", PocketSchedule("0", "3")) }
    }

    /** The task's card shows a run: "Running", or (on the server, where a stub run can end before the list reloads) a last run time. */
    private fun ran(): Boolean {
        val card = hasText(taskName)
        if (ui.onAllNodes(card and hasText("Running")).fetchSemanticsNodes().isNotEmpty()) return true
        return url != null && ui.onAllNodes(card and !hasText("Last: —", substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    /** L11: no first-start screen offers the demo. */
    private fun noDemo() {
        if (ui.onAllNodes(hasText("demo", substring = true, ignoreCase = true)).fetchSemanticsNodes().isNotEmpty())
            throw AssertionError("a first-start screen offers the demo")
    }

    @Before fun fresh() = freshStart()

    /**
     * W1: the A0 Lite path on the same screens: Screen 1, its page, the agreement, L5's model page, a chat with the
     * throwaway model ([StubModel]) where its one command waits for Allow (Restricted, the default), then Settings
     * shows A0 Lite in use. No server and no network: it runs in the demo walk and the paired walk alike.
     */
    @Test
    fun liteChatAndSettings() {
        val stub = StubModel()
        try {
            setUpLite(InstrumentationRegistry.getInstrumentation().targetContext.applicationContext, stub, "sk-throwaway-${System.nanoTime()}")
            ConfigManager.commandMode = ConfigManager.CommandMode.ASK
            grantNotices()
            ActivityScenario.launch(MainActivity::class.java).use {
                waitFor("Screen 1") { shown(FirstStartText.LITE, exact = true) }
                noDemo()
                tap(FirstStartText.LITE); see("What it can do on a phone.", exact = true); tap("Next")
                tap("I agree"); see("Model for A0 Lite", exact = true)
                ui.onNodeWithContentDescription("Back").performClick()
                type("Message", "list the files here"); tap("Send")
                see("A0 Lite wants to run this command", ms = 60_000); tap("Allow")
                see("The tool said", ms = 60_000)
                drawer("Settings"); see("In use: ${FirstStartText.LITE}.", exact = true)
                see("Set up ${FirstStartText.SERVER}", exact = true)
                if (shown("Disconnect", exact = true)) throw AssertionError("a server card with no server")
            }
        } finally { stub.close() }
    }

    /** The first turn asks for the notification permission (L10, N1); the tour shows that box, the walk grants it. */
    private fun grantNotices() = InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
        InstrumentationRegistry.getInstrumentation().targetContext.packageName, android.Manifest.permission.POST_NOTIFICATIONS)

    @Test
    fun chatTasksListAndSettings() {
        grantNotices()
        var scenario = ActivityScenario.launch(MainActivity::class.java)
        try { walk { scenario.close(); scenario = ActivityScenario.launch(MainActivity::class.java) } } finally { scenario.close() }
    }

    private fun walk(restart: () -> Unit) {
        waitFor("Screen 1; clear the app's data first (adb shell pm clear)") { shown(FirstStartText.LITE, exact = true) }
        noDemo()
        tap(FirstStartText.SERVER); see("What you need.", exact = true); tap("Next")
        see("No warranty and no liability", exact = true); noDemo()
        if (url == null || code == null) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { DemoServer.enter() }    // the demo's test path (L11)
            restart()
            tap("I agree")                                                   // a set-up phone that never agreed: asked first
        } else {
            tap("I agree"); see("Install the A0 Pocket plugin", exact = true); noDemo()
            pairOnScreen(url, code)
        }

        // chat: send one message and see the reply to its end; then the bell in the open chat opens the what-is-new list
        if (url == null) {
            drawer("Chats"); tap("Tomato watering")
            for (d in listOf("Add", "Record a voice note"))                  // R3's control: a server chat offers files
                if (ui.onAllNodes(hasContentDescription(d)).fetchSemanticsNodes().isEmpty()) throw AssertionError("a server chat has no $d button")
            type("Message", "hello"); tap("Send")
            see("Hello! This is a demo chat")
            whatIsNew()
            goToNewest()
        } else {
            see("Type a message to start this chat.")                        // a paired phone opens on a New chat
            type("Message", "hello"); tap("Send")
            see("End of the door stub reply", ms = 60_000)                   // tests/door/stub_model.py REPLY_TEXT
            whatIsNew()
            drawer("Chats"); see("Active", exact = true)                     // the new chat is in the list, as the open one
        }

        // tasks: the list, run the walk's task, and its card shows the run
        drawer("Tasks")
        waitFor("the task list") { ui.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(taskName))      // the server may hold more tasks
        see(taskName, exact = true)
        ui.onNode(hasContentDescription("Run now") and hasAnyAncestor(hasText(taskName))).performClick()
        for (i in 0 until 3) {
            if (runCatching { waitFor("a run of $taskName", 8_000) { ran() } }.isSuccess) break
            if (url == null || i == 2) throw AssertionError("the card of \"$taskName\" shows no run")
            drawer("Settings"); drawer("Tasks")                              // the list reloads each time it shows again
        }

        // settings: the path in use, the contract, then disconnect, which ends on Screen 1
        drawer("Settings"); see("In use: ${FirstStartText.SERVER}.", exact = true)
        see("Contract", exact = true); see(PocketApi.CONTRACT, exact = true)
        tap("Disconnect"); see("Disconnect?", exact = true)
        ui.onNode(hasText("Disconnect") and hasAnyAncestor(isDialog())).performClick()   // the box's own button, not the card's
        see(FirstStartText.SERVER, exact = true)
    }

    /**
     * B1: a chat longer than two screens. At the last row there is no "go to the newest message" button (CONTROL);
     * at the top it shows; one press brings the last row back and the button hides.
     */
    private fun goToNewest() {
        val button = hasContentDescription("Go to the newest message")
        for (i in 1..8) { type("Message", "walk line $i"); tap("Send"); see("walk line $i") }
        // the end of a reply scrolls the list to its last row, so the reply must end before the scroll up
        val stop = hasContentDescription("Stop")
        runCatching { waitFor("the last reply to start", 3_000) { ui.onAllNodes(stop).fetchSemanticsNodes().isNotEmpty() } }
        waitFor("the last reply to end") { ui.onAllNodes(stop).fetchSemanticsNodes().isEmpty() }
        waitFor("no button at the last row", 8_000) { ui.onAllNodes(button).fetchSemanticsNodes().isEmpty() }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        waitFor("the button away from the last row") { ui.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(button).performClick()
        waitFor("the button gone after one press") { ui.onAllNodes(button).fetchSemanticsNodes().isEmpty() }
        ui.onNode(hasText("walk line 8")).assertIsDisplayed()
    }

    /** The bell in the open chat's top bar opens the what-is-new list; Back returns to the chat. */
    private fun whatIsNew() {
        ui.onNode(hasContentDescription("What is new", substring = true)).performClick()
        see("When the app is closed, the phone shows a notice for the result of a task.")
        ui.onNodeWithContentDescription("Back").performClick()
    }
}
