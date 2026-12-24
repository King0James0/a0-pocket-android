package io.github.king0james0.a0pocket.ui.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.github.king0james0.a0pocket.api.models.PocketChatInfo
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.king0james0.a0pocket.chats.Bubble
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.chats.MenuText
import io.github.king0james0.a0pocket.chats.Queued
import io.github.king0james0.a0pocket.chats.paced
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.notifications.AskForNotices
import io.github.king0james0.a0pocket.ui.notifications.BellAction
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** One row of the message list: a day line, a message, a queued message, or the agent's working row. */
sealed interface Row_ {
    data class Day(val label: String) : Row_
    data class Message(val bubble: Bubble) : Row_
    data class Waiting(val queued: Queued) : Row_
    data class Working(val headings: List<String>) : Row_
}

/** Day lines between messages of different days (in the phone's zone); the working row LAST, IN the list (B20). */
fun rowsOf(messages: List<Bubble>, queue: List<Queued>, running: Boolean, activity: List<String>,
           zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): List<Row_> {
    val out = mutableListOf<Row_>()
    var day: LocalDate? = null
    for (m in messages) {
        val d = Instant.ofEpochMilli((m.timestamp * 1000).toLong()).atZone(zone).toLocalDate()
        if (d != day) {
            out += Row_.Day(dayLabel(d, today))
            day = d
        }
        out += Row_.Message(m)
    }
    if (running) out += Row_.Working(activity)
    queue.forEach { out += Row_.Waiting(it) }
    return out
}

/** B1: the "go to the newest message" button shows when the list's last row is not on screen. */
fun showGoToNewest(lastVisible: Int?, total: Int): Boolean = total > 0 && (lastVisible ?: -1) < total - 1

fun dayLabel(d: LocalDate, today: LocalDate): String = when (d) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}

/** A chat on the new contract (A5). [contextId] is null for a New chat that has no server chat yet (B22). */
@Composable
fun ChatThreadScreen(contextId: String?, title: String, onMenu: () -> Unit, onCreated: (String) -> Unit,
                     onModel: () -> Unit, onDeleted: () -> Unit = {}) {
    val c = LocalPocket.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(contextId) { LiteLink.warm(contextId) }
    if (contextId == null) {
        A0PocketScaffold(title = "New chat", onMenu = onMenu, actions = { BellAction() }) { pad ->
            Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding())) {
                // R9 (James's phone: A0 Lite's first send waited 8.8 s with the text still in the box): the message shows
                // at once, with a working row, while the chat is made
                var pending by remember { mutableStateOf<String?>(null) }
                val mine = remember { "new ${System.nanoTime()}" }                   // M1: a new chat that starts behind this one does not hold it up
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = pending?.let { Alignment.TopStart } ?: Alignment.Center) {
                    pending?.let { text ->
                        Column(Modifier.padding(horizontal = 4.dp, vertical = PocketSize.gutter), verticalArrangement = Arrangement.spacedBy(PocketSize.gap)) {
                            MessageBubble("", Bubble(0, "", "user", text, System.currentTimeMillis() / 1000.0, false))
                            WorkingRow(listOf("Sending"), paused = false)
                        }
                    } ?: Text("Type a message to start this chat.", color = c.textSecondary, style = MaterialTheme.typography.bodyLarge)
                }
                val failed by ChatsHub.error.collectAsStateWithLifecycle()          // B9: a failed create says so
                failed?.let { Text(it, color = c.danger, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = PocketSize.gutter)) }
                val uploads by ChatsHub.uploads.collectAsStateWithLifecycle()
                Composer(contextId = null, running = false, paused = false, uploading = uploads[""], onSend = { text, files, context ->
                    pending = text.ifEmpty { files.joinToString { it.name } }
                    ChatsHub.sendOnce(mine) { ChatsHub.firstSend(context, text, files) }?.let { onCreated(it); true } ?: false.also { pending = null }
                }, onSteer = null, middle = { if (ConfigManager.liteMode) LiteButton(null, it, onModel) })
            }
        }
        return
    }
    val state = ChatsHub.store.view(contextId)
    val view by remember(state) { state.paced() }.collectAsStateWithLifecycle(state.value)
    LaunchedEffect(contextId) { ChatsHub.store.open(contextId) }
    val rows = rowsOf(view.messages, view.queue, view.running, view.activity)
    val list = rememberLazyListState()
    LaunchedEffect(rows.size) { if (rows.isNotEmpty()) list.animateScrollToItem(rows.lastIndex) }
    val goToNewest by remember(list) {
        derivedStateOf { showGoToNewest(list.layoutInfo.visibleItemsInfo.lastOrNull()?.index, list.layoutInfo.totalItemsCount) }
    }

    // U1/U2: the gauge and the menu read chat_info, again after each turn and each change of the history
    var info by remember(contextId) { mutableStateOf<PocketChatInfo?>(null) }
    var infoError by remember(contextId) { mutableStateOf<String?>(null) }
    LaunchedEffect(contextId, view.running, view.messages.size) {
        ChatsHub.info(contextId).onSuccess { info = it; infoError = null }.onFailure { infoError = MenuText.error(it) }
    }

    A0PocketScaffold(title = title, onMenu = onMenu, actions = {
        if (view.running || view.paused) {                         // O1: round, softly tinted; Stop in red
            if (!ConfigManager.liteMode) RoundAction(if (view.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,   // A0 Lite cannot pause
                if (view.paused) "Go on" else "Pause", c.accent) { scope.launch { ChatsHub.store.pause(contextId, !view.paused) } }
            RoundAction(Icons.Outlined.Stop, "Stop", c.danger) { scope.launch { ChatsHub.store.stop(contextId) } }
        }
        GaugeRing(info)
        BellAction()                                                // B5: the bell in the open chat, top right
        ChatMenuButton(contextId, info, infoError, onChanged = { info = it }, onDeleted = onDeleted)
    }) { pad ->
        // the frame's side space is left out here: the list and the composer keep only their own 4 dp
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding())) {
            if (view.gone) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("This chat is no longer on the server.", color = c.textSecondary)
                }
                return@Column
            }
            // ONE selection area for the whole list: a tap anywhere clears a selection (B13). The weight sits on a
            // plain Box: on SelectionContainer itself the list took more than the space left, and the composer
            // was pushed under the gesture bar (MEASURED on the emulator, 12b run).
            Box(Modifier.weight(1f).fillMaxWidth()) { SelectionContainer {
                LazyColumn(state = list, modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(PocketSize.gap),
                    // James 2026-12-04: only a little space at the sides, so the bubbles get the width
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = PocketSize.gutter)) {
                    if (view.olderAvailable) item {
                        DisableSelection {
                            PocketButton("Show older", { scope.launch { ChatsHub.store.older(contextId) } }, quiet = true)
                        }
                    }
                    items(rows, key = ::rowKey) { r ->
                        when (r) {
                            is Row_.Day -> DisableSelection { DayLine(r.label) }
                            is Row_.Message -> MessageBubble(contextId, r.bubble)
                            is Row_.Waiting -> DisableSelection {
                                QueuedBubble(r.queued, view.paused, onRemove = { ChatsHub.store.unqueue(contextId, r.queued.key) })
                            }
                            is Row_.Working -> DisableSelection { WorkingRow(r.headings, view.paused) }
                        }
                    }
                }
            }
                if (goToNewest) Box(Modifier.align(Alignment.BottomEnd).padding(end = PocketSize.gutter, bottom = PocketSize.gap)
                    .background(c.background, CircleShape)) {                          // solid, so it reads over a bubble
                    RoundAction(Icons.Outlined.KeyboardArrowDown, "Go to the newest message", c.accent) {
                        scope.launch { list.animateScrollToItem(list.layoutInfo.totalItemsCount - 1) }
                    }
                }
            }
            view.error?.let { Text(it, color = c.danger, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = PocketSize.gutter)) }
            AskForNotices(view.running)
            if (ConfigManager.liteMode) LitePanel(contextId)
            val uploads by ChatsHub.uploads.collectAsStateWithLifecycle()
            Composer(contextId = contextId, running = view.running, paused = view.paused, uploading = uploads[contextId],
                middle = { if (ConfigManager.liteMode) LiteButton(contextId, it, onModel) },
                onSend = { text, files, context ->
                    ChatsHub.sendOnce(contextId) {
                        runCatching { ChatsHub.upload(context, contextId, files) }
                            .onFailure { ChatsHub.store.note(contextId, "Not sent: ${it.message}") }
                            .map { ChatsHub.store.send(contextId, text, it) }.isSuccess
                    } == true
                },
                onSteer = { text, files, context ->
                    ChatsHub.sendOnce(contextId) {
                        runCatching { ChatsHub.upload(context, contextId, files) }
                            .onFailure { ChatsHub.store.note(contextId, "Not sent: ${it.message}") }
                            .map { ChatsHub.store.steer(contextId, text, it) }.getOrDefault(false)
                    } == true
                })
        }
    }
}

private fun rowKey(r: Row_): String = when (r) {
    is Row_.Day -> "d:${r.label}"
    is Row_.Message -> "m:${r.bubble.no}"
    is Row_.Waiting -> "q:${r.queued.key}"
    is Row_.Working -> "w"
}

@Composable
private fun DayLine(label: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = LocalPocket.current.textSecondary)
    }
}
