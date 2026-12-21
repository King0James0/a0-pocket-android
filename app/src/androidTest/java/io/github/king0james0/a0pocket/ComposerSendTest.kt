package io.github.king0james0.a0pocket

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.chats.Composer
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * R9: the text leaves the box as soon as Send is tapped, before the send is done; a send that fails puts it back.
 * CONTROL: while the send waits, the box is already empty.
 */
@RunWith(AndroidJUnit4::class)
class ComposerSendTest {
    @get:Rule val ui = createComposeRule()

    private fun inBox(text: String) = ui.onAllNodes(hasText(text) and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()

    @Test fun theBoxEmptiesAtOnceAndAFailedSendPutsTheTextBack() {
        ConfigManager.clearDraft("probe-chat")
        val result = CompletableDeferred<Boolean>()
        ui.setContent { Composer(contextId = "probe-chat", running = false, paused = false, onSend = { _, _, _ -> result.await() }, onSteer = null) }
        ui.onNodeWithText("Message").performTextInput("will fail")
        ui.onNodeWithText("Send").performClick()
        ui.waitForIdle()
        assertTrue("the box is empty while the send waits", !inBox("will fail"))
        result.complete(false)
        ui.waitUntil(5_000) { inBox("will fail") }
        ConfigManager.clearDraft("probe-chat")
    }
}
