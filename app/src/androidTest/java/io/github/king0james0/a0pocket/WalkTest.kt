package io.github.king0james0.a0pocket

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * One walk through pairing, chat, tasks, the what-is-new list and settings, on the REAL screens.
 * - No arguments: the walk runs on demo mode (any emulator, no network).
 * - `a0pocket_url` and `a0pocket_code` (see BUILD_GATE.md): it pairs on the real "Type the code" screen with the
 *   throwaway door container, whose stub model answers every chat, so every screen talks to a real plugin.
 * It starts on the first screen, so the app must have no data: `adb shell pm clear io.github.king0james0.a0pocket`.
 * Its CONTROL: a reply that never comes, or a screen text that changed, fails the step that waits for it.
 */
@RunWith(AndroidJUnit4::class)
class WalkTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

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

    @Test
    fun chatTasksListAndSettings() {
        waitFor("the first screen; clear the app's data first (adb shell pm clear)") { shown("Try the demo", exact = true) }
        if (url == null || code == null) tap("Try") else pairOnScreen(url, code)

        // chat: send one message and see the reply to its end
        if (url == null) {
            drawer("Chats"); tap("Tomato watering")
            type("Message", "hello"); tap("Send")
            see("Hello! This is a demo chat")
        } else {
            see("Type a message to start this chat.")                        // a paired phone opens on a New chat
            type("Message", "hello"); tap("Send")
            see("End of the door stub reply", ms = 60_000)                   // tests/door/stub_model.py REPLY_TEXT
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

        // the what-is-new list: the bell (on Tasks, Terminal and Settings; not on the chat screens) opens it
        ui.onNode(hasContentDescription("What is new", substring = true)).performClick()
        see("The phone shows no notification while the app is closed.")
        ui.onNodeWithContentDescription("Back").performClick()

        // settings: the contract, then forget the server, which ends on the first screen
        drawer("Settings"); see("Contract", exact = true); see(PocketApi.CONTRACT, exact = true)
        tap("Forget this server"); tap("Forget")
        see("Scan the code")
    }
}
