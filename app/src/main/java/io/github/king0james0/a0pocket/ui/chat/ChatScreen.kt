package io.github.king0james0.a0pocket.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import android.widget.Toast
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import io.github.king0james0.a0pocket.api.MobileApiClient
import io.github.king0james0.a0pocket.chat.AudioPlaybackController
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.files.FileOpener
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.king0james0.a0pocket.R
import io.github.king0james0.a0pocket.chat.PendingAttachment
import io.github.king0james0.a0pocket.chat.QueuedMessage
import io.github.king0james0.a0pocket.ui.components.CardSurface
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.notifications.BellAction
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun ChatScreen(
    onMenu: () -> Unit = {},
    viewModel: ChatViewModel = viewModel()
) {
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val streaming by viewModel.streaming.collectAsStateWithLifecycle()
    val activeTool by viewModel.activeTool.collectAsStateWithLifecycle()
    val turnTools by viewModel.currentTurnTools.collectAsStateWithLifecycle()
    val contexts by viewModel.contexts.collectAsStateWithLifecycle()
    val activeContextId by viewModel.activeContextId.collectAsStateWithLifecycle()
    val pendingAttachments by viewModel.pendingAttachments.collectAsStateWithLifecycle()
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    val pendingQueue by viewModel.pendingQueue.collectAsStateWithLifecycle()
    val paused by viewModel.paused.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val composing by viewModel.composingNewChat.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        viewModel.attach()
        onDispose { viewModel.detach() }
    }

    val lastAssistantEmpty = messages.lastOrNull()?.let {
        it.role == ChatRole.ASSISTANT && it.content.isEmpty()
    } ?: false
    val showTimeline = streaming && turnTools.isNotEmpty()
    val showPill = streaming && !showTimeline && (activeTool != null || lastAssistantEmpty)

    val activeTitle = contexts.firstOrNull { it.id == activeContextId }?.displayName
        ?: stringResource(R.string.tab_chat)

    val hasActiveContext = activeContextId.isNotBlank()

    A0PocketScaffold(
        title = activeTitle,
        onMenu = onMenu,
        actions = { BellAction() }
    ) { _ ->
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !hasActiveContext && !composing -> NoChatSelectedState(
                        onCreateChat = {
                            viewModel.createAndActivateChat()
                        }
                    )
                    messages.isEmpty() && pendingQueue.isEmpty() -> EmptyState()
                    else -> MessageList(
                        messages = messages,
                        queued = pendingQueue,
                        showTimeline = showTimeline,
                        turnTools = turnTools,
                        showPill = showPill,
                        activeTool = activeTool,
                    )
                }
            }
            if (hasActiveContext && streaming) {
                PauseStopPill(
                    paused = paused,
                    onToggle = { viewModel.togglePause() },
                    onStop = { viewModel.stopTurn() },
                )
            }
            if (hasActiveContext || composing) {
                Composer(
                    pendingAttachments = pendingAttachments,
                    recording = recording,
                    draft = draft,
                    onDraftChange = { viewModel.updateDraft(it) },
                    onPickFile = { uri -> viewModel.addAttachmentFromUri(uri) },
                    onRemoveAttachment = { viewModel.removeAttachment(it) },
                    onStartRecording = { viewModel.startRecording() },
                    onStopRecording = { viewModel.stopRecording() },
                    onCancelRecording = { viewModel.cancelRecording() },
                    onPrepareCamera = { video -> viewModel.prepareCameraCaptureUri(video) },
                    onCameraResult = { viewModel.onCameraCaptured(it) },
                    onSend = { viewModel.send(it) }
                )
            }
        }
    }
}

@Composable
private fun ToolTimeline(tools: List<io.github.king0james0.a0pocket.chat.ToolActivity>) {
    CardSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            tools.forEachIndexed { index, t ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${index + 1}.",
                        color = A0PocketColors.TextDisabled,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = t.toolName,
                        color = A0PocketColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.weight(1f))
                    val durLabel = when {
                        t.inFlight -> "running…"
                        t.durationMs != null -> formatDuration(t.durationMs!!)
                        else -> ""
                    }
                    Text(
                        text = durLabel,
                        color = if (t.inFlight) A0PocketColors.Primary else A0PocketColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    if (ms < 1000) return "${ms}ms"
    val s = ms / 1000.0
    return if (s < 10) "%.1fs".format(s) else "${s.toInt()}s"
}

@Composable
private fun ActivityPill(toolName: String?) {
    val label = if (toolName != null) "Using $toolName…" else "Thinking…"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(A0PocketColors.SurfaceVariant)
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = label,
                color = A0PocketColors.TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PauseStopPill(
    paused: Boolean,
    onToggle: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    val label = if (paused) "Unpause" else "Pause"
    val icon = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause
    val containerColor = A0PocketColors.SurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(containerColor)
                .combinedClickable(
                    onClick = onToggle,
                    onLongClick = {
                        onStop()
                        Toast.makeText(context, "Stopping…", Toast.LENGTH_SHORT).show()
                    },
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = A0PocketColors.Primary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = A0PocketColors.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "long-press to stop",
            color = A0PocketColors.TextDisabled,
            fontSize = 10.sp,
        )
    }
}

@Composable
private fun MessageList(
    messages: List<ChatMessage>,
    queued: List<QueuedMessage> = emptyList(),
    showTimeline: Boolean = false,
    turnTools: List<io.github.king0james0.a0pocket.chat.ToolActivity> = emptyList(),
    showPill: Boolean = false,
    activeTool: String? = null,
) {
    val visible = messages.filterNot {
        it.role == ChatRole.ASSISTANT && !it.isFinal && it.content.isEmpty()
    }
    val listState = rememberLazyListState()

    // Interleave day-separator rows whenever the localized day changes
    // between consecutive messages. Always emits a separator above the
    // first bubble so the user has a date anchor at the top of the list.
    val withSeparators: List<MessageListItem> = remember(visible) {
        buildMessageListItems(visible)
    }

    // The in-turn tool activity (timeline or "thinking" pill) rides inside
    // the scroll as the final row instead of being pinned above the
    // composer. Pinned, it clipped the last message's attachments at the
    // viewport edge; inline, the whole conversation stays scrollable and
    // nothing is ever occluded.
    val showActivity = showTimeline || showPill
    val totalRows = withSeparators.size + queued.size + (if (showActivity) 1 else 0)
    LaunchedEffect(
        totalRows,
        visible.lastOrNull()?.content,
        queued.lastOrNull()?.localId,
        turnTools.size,
        turnTools.lastOrNull()?.inFlight,
        activeTool,
    ) {
        if (totalRows > 0) {
            listState.animateScrollToItem(totalRows - 1)
        }
    }

    // Column-wide SelectionContainer instead of per-bubble. A single tap
    // anywhere inside the column clears an active selection, which is what
    // users expect from a messaging app (#2). DisableSelection wraps any
    // bubble that shouldn't be selectable (streaming, queued).
    SelectionContainer {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Tight margins to maximize text width; the screen-edge padding
            // (6dp) plus this plus the bubble padding gives ~12dp net.
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(withSeparators, key = { it.key }) { item ->
                when (item) {
                    is MessageListItem.DaySeparator -> DaySeparator(label = item.label)
                    is MessageListItem.Message -> MessageBubble(message = item.message)
                }
            }
            items(queued, key = { it.localId }) { q ->
                QueuedBubble(item = q)
            }
            if (showActivity) {
                item(key = "turn-activity") {
                    DisableSelection {
                        TurnActivityRow(
                            showTimeline = showTimeline,
                            turnTools = turnTools,
                            activeTool = activeTool,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TurnActivityRow(
    showTimeline: Boolean,
    turnTools: List<io.github.king0james0.a0pocket.chat.ToolActivity>,
    activeTool: String?,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Avatar(isUser = false)
        Spacer(Modifier.height(6.dp))
        if (showTimeline) {
            ToolTimeline(tools = turnTools)
        } else {
            ActivityPill(toolName = activeTool)
        }
    }
}

private sealed class MessageListItem {
    abstract val key: String
    data class DaySeparator(val label: String, val dayKey: String) : MessageListItem() {
        override val key: String get() = "day-$dayKey"
    }
    data class Message(val message: ChatMessage) : MessageListItem() {
        override val key: String get() = message.id
    }
}

private fun buildMessageListItems(messages: List<ChatMessage>): List<MessageListItem> {
    if (messages.isEmpty()) return emptyList()
    val out = mutableListOf<MessageListItem>()
    var lastDayKey: String? = null
    val tz = TimeZone.getDefault()
    for (m in messages) {
        val dayKey = dayKeyFor(m.createdAtMs, tz)
        if (dayKey != lastDayKey) {
            out += MessageListItem.DaySeparator(
                label = daySeparatorLabel(m.createdAtMs, tz),
                dayKey = dayKey,
            )
            lastDayKey = dayKey
        }
        out += MessageListItem.Message(m)
    }
    return out
}

@Composable
private fun DaySeparator(label: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(A0PocketColors.SurfaceVariant.copy(alpha = 0.6f))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(
                text = label,
                color = A0PocketColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private fun dayKeyFor(ms: Long, tz: TimeZone): String {
    val cal = Calendar.getInstance(tz).apply { timeInMillis = ms }
    return "%04d-%02d-%02d".format(
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH),
    )
}

private fun daySeparatorLabel(ms: Long, tz: TimeZone): String {
    val today = Calendar.getInstance(tz)
    val msgCal = Calendar.getInstance(tz).apply { timeInMillis = ms }
    val sameYear = today.get(Calendar.YEAR) == msgCal.get(Calendar.YEAR)
    val daysAgo = daysBetween(msgCal, today)
    return when (daysAgo) {
        0 -> "Today"
        1 -> "Yesterday"
        in 2..6 -> SimpleDateFormat("EEEE", Locale.getDefault())
            .apply { timeZone = tz }
            .format(Date(ms))
        else -> {
            val pattern = if (sameYear) "MMM d" else "MMM d, yyyy"
            SimpleDateFormat(pattern, Locale.getDefault())
                .apply { timeZone = tz }
                .format(Date(ms))
        }
    }
}

private fun daysBetween(earlier: Calendar, later: Calendar): Int {
    val a = earlier.clone() as Calendar
    val b = later.clone() as Calendar
    a.set(Calendar.HOUR_OF_DAY, 0); a.set(Calendar.MINUTE, 0)
    a.set(Calendar.SECOND, 0); a.set(Calendar.MILLISECOND, 0)
    b.set(Calendar.HOUR_OF_DAY, 0); b.set(Calendar.MINUTE, 0)
    b.set(Calendar.SECOND, 0); b.set(Calendar.MILLISECOND, 0)
    val diffMs = b.timeInMillis - a.timeInMillis
    return (diffMs / (1000L * 60L * 60L * 24L)).toInt()
}

private fun formatTimeOfDay(ms: Long, tz: TimeZone = TimeZone.getDefault()): String =
    SimpleDateFormat("h:mm a", Locale.getDefault())
        .apply { timeZone = tz }
        .format(Date(ms))

@Composable
private fun QueuedBubble(item: QueuedMessage) {
    // Queued messages live in the same column-wide SelectionContainer; opt
    // out so dragging across one doesn't enter selection mode on a row
    // that's about to disappear when the drain fires.
    DisableSelection {
        QueuedBubbleBody(item)
    }
}

@Composable
private fun QueuedBubbleBody(item: QueuedMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.End
    ) {
        Column(
            modifier = Modifier.widthIn(max = 280.dp),
            horizontalAlignment = Alignment.End
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(A0PocketColors.SurfaceVariant.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = item.content,
                    color = A0PocketColors.TextSecondary,
                    fontSize = 14.sp
                )
            }
            Text(
                text = "queued",
                color = A0PocketColors.TextDisabled,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 2.dp, end = 4.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Avatar(isUser = true)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(message: ChatMessage) {
    val isUser = message.role == ChatRole.USER
    val bubbleColor = if (isUser) A0PocketColors.SurfaceVariant else A0PocketColors.Surface
    val hasText = message.content.isNotEmpty() || !message.isFinal
    val hasAttachments = message.attachments.isNotEmpty()
    val columnAlignment = if (isUser) Alignment.End else Alignment.Start
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    // Long-press is now reserved for native text selection (Compose's
    // SelectionContainer claims it). Copy-whole-message lives on the icon
    // button under final messages — exposed for both user and assistant
    // bubbles so partial-copy via selection and full-copy via icon are both
    // always available (fixes #3).
    val iconCopyable = message.isFinal && message.content.isNotEmpty()

    val copy: () -> Unit = {
        clipboard.setText(AnnotatedString(message.content))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            // Assistant responses fill the available width (like the
            // composer) so long markdown isn't squeezed into a narrow
            // column with a big empty right margin. User messages stay
            // compact, right-aligned bubbles capped at 280dp.
            modifier = if (isUser) Modifier.widthIn(max = 280.dp) else Modifier.weight(1f),
            horizontalAlignment = columnAlignment
        ) {
            if (!isUser) {
                // Avatar sits at the top of the message box so the response
                // text below it spans the full width (no left gutter).
                Avatar(isUser = false)
                Spacer(Modifier.height(6.dp))
            }
            if (hasText) {
                val bubbleModifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(bubbleColor)
                    // Assistant bubble background is ~invisible, so its
                    // horizontal padding just indents text — keep it minimal
                    // for max width. User bubbles keep the 12dp for shape.
                    .padding(horizontal = if (isUser) 12.dp else 4.dp, vertical = 8.dp)
                Box(modifier = bubbleModifier) {
                    val displayContent = if (!message.isFinal && message.content.isEmpty()) {
                        "…"
                    } else if (!message.isFinal) {
                        message.content + "▍"
                    } else {
                        message.content
                    }
                    // Streaming bubbles opt out of selection so the next
                    // delta append doesn't race a partial-copy gesture.
                    // The outer column-wide SelectionContainer (MessageList)
                    // does the rest.
                    if (message.isFinal) {
                        BubbleText(
                            text = displayContent,
                            enableLinks = !isUser,
                            context = context
                        )
                    } else {
                        DisableSelection {
                            BubbleText(
                                text = displayContent,
                                enableLinks = false,
                                context = context
                            )
                        }
                    }
                }
            }
            if (hasAttachments) {
                Column(
                    modifier = Modifier.padding(top = if (hasText) 6.dp else 0.dp),
                    horizontalAlignment = columnAlignment
                ) {
                    message.attachments.forEach { a ->
                        HistoricalAttachmentChip(a)
                    }
                }
            }
            if (iconCopyable) {
                IconButton(
                    onClick = copy,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "copy message",
                        tint = A0PocketColors.TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            if (message.isFinal && message.createdAtMs > 0L) {
                Text(
                    text = formatTimeOfDay(message.createdAtMs),
                    color = A0PocketColors.TextDisabled,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 2.dp, end = 4.dp),
                )
            }
        }
        if (isUser) {
            Spacer(Modifier.width(8.dp))
            Avatar(isUser = true)
        }
    }
}

/**
 * Bubble body renderer. For final assistant messages, scans the text for
 * absolute /a0/usr/{workdir,projects,a0_pocket}/ (server-reported roots)...filename.ext paths and
 * renders them as tappable underlined spans. Tap → FileOpener fetches the
 * file and fires ACTION_VIEW. Streaming and user bubbles use the plain
 * Text renderer to avoid mid-token re-tokenization.
 */
@Composable
private fun BubbleText(text: String, enableLinks: Boolean, context: android.content.Context) {
    if (!enableLinks) {
        Text(text = text, color = A0PocketColors.TextPrimary, fontSize = 14.sp)
        return
    }
    val matches = A0_PATH_REGEX.findAll(text).toList()
    if (matches.isEmpty()) {
        Text(text = text, color = A0PocketColors.TextPrimary, fontSize = 14.sp)
        return
    }
    // Render the prose around each matched path as plain text, and each path
    // itself as a tappable file chip (document icon + basename) rather than
    // dumping the full /a0/usr/... directory string into the bubble. Tapping
    // the chip runs the same FileOpener fetch the old text link did.
    val scope = rememberCoroutineScope()
    Column {
        var cursor = 0
        for (m in matches) {
            // Prose before the path. Strip the markdown/link wrapper glued to
            // the path so the chip stands on its own: "**[label](file:///",
            // "(file://", bare "file://", and any leftover bold "**".
            val pre = text.substring(cursor, m.range.first)
                .replace(Regex("""\*{0,2}\[[^\]\n]*]\(file:/+$"""), "")
                .replace(Regex("""\(?file:/+$"""), "")
                .replace(Regex("""\*{1,2}$"""), "")
            if (pre.isNotBlank()) {
                Text(
                    text = pre.trimEnd(),
                    color = A0PocketColors.TextPrimary,
                    fontSize = 14.sp
                )
            }
            A0FileChip(path = m.value, context = context, scope = scope)
            cursor = m.range.last + 1
        }
        // Trailing prose; drop a leftover ")" + bold "**" from the link close.
        val tail = text.substring(cursor).replaceFirst(Regex("""^\)?\*{0,2}"""), "")
        if (tail.isNotBlank()) {
            Text(
                text = tail.trimStart(),
                color = A0PocketColors.TextPrimary,
                fontSize = 14.sp
            )
        }
    }
}

// A drawn file-type badge: a short label + a banner color, keyed by the
// filename extension. Grouped so related types share a color (sheets green,
// code purple, media, etc.); unknown types fall back to a neutral badge.
private data class FileBadge(val label: String, val color: Color)

private fun fileBadgeFor(filename: String): FileBadge {
    val ext = filename.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "pdf" -> FileBadge("PDF", A0PocketColors.BadgePdf)
        "doc", "docx", "odt", "rtf" -> FileBadge("DOC", A0PocketColors.BadgeDoc)
        "xls", "xlsx", "ods" -> FileBadge("XLS", A0PocketColors.BadgeSheet)
        "csv" -> FileBadge("CSV", A0PocketColors.BadgeSheet)
        "tsv" -> FileBadge("TSV", A0PocketColors.BadgeSheet)
        "ppt", "pptx", "odp" -> FileBadge("PPT", A0PocketColors.BadgeSlides)
        "md", "markdown" -> FileBadge("MD", A0PocketColors.BadgeText)
        "txt", "text", "log" -> FileBadge("TXT", A0PocketColors.BadgeText)
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "heic" -> FileBadge("IMG", A0PocketColors.BadgeImage)
        "mp3", "wav", "m4a", "flac", "ogg", "aac" -> FileBadge("AUD", A0PocketColors.BadgeAudio)
        "mp4", "mov", "mkv", "webm", "avi" -> FileBadge("VID", A0PocketColors.BadgeVideo)
        "zip", "tar", "gz", "tgz", "7z", "rar" -> FileBadge("ZIP", A0PocketColors.BadgeArchive)
        "json" -> FileBadge("JSON", A0PocketColors.BadgeCode)
        "yaml", "yml" -> FileBadge("YML", A0PocketColors.BadgeCode)
        "xml", "html", "css", "js", "ts", "py", "kt", "kts", "sh", "rs", "go", "java", "c", "cpp" ->
            FileBadge(ext.uppercase().take(4), A0PocketColors.BadgeCode)
        else -> FileBadge(
            if (ext.isNotBlank() && ext.length <= 4) ext.uppercase() else "FILE",
            A0PocketColors.BadgeGeneric
        )
    }
}

/**
 * Draws a small document tile for a file-type badge: a light "paper" page with
 * a folded top-right corner, a few faux content lines, and a colored banner
 * across the lower portion bearing the type label (PDF, XLS, …). No image
 * assets — pure Canvas, so it scales cleanly and adds nothing to the APK.
 */
@Composable
private fun FileTypeBadge(badge: FileBadge, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val fold = w * 0.30f
        // Page body with a folded top-right corner.
        val page = Path().apply {
            moveTo(0f, 0f)
            lineTo(w - fold, 0f)
            lineTo(w, fold)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(page, A0PocketColors.BadgePage)
        drawPath(
            Path().apply {
                moveTo(w - fold, 0f)
                lineTo(w, fold)
                lineTo(w - fold, fold)
                close()
            },
            A0PocketColors.BadgePageFold
        )
        // Faux content lines (upper half), tinted with the type color.
        val lineColor = badge.color.copy(alpha = 0.32f)
        val lineH = h * 0.05f
        val lineX = w * 0.16f
        listOf(0.16f to 0.40f, 0.29f to 0.56f, 0.42f to 0.48f).forEach { (fy, fw) ->
            drawRoundRect(
                color = lineColor,
                topLeft = Offset(lineX, h * fy),
                size = Size(w * fw, lineH),
                cornerRadius = CornerRadius(lineH / 2f, lineH / 2f)
            )
        }
        // Colored type banner across the lower portion.
        val bannerTop = h * 0.60f
        drawRect(
            color = badge.color,
            topLeft = Offset(0f, bannerTop),
            size = Size(w, h - bannerTop)
        )
        // Type label, centered in the banner.
        val measured = measurer.measure(
            text = badge.label,
            style = TextStyle(
                color = Color.White,
                fontSize = (h * 0.19f).toSp(),
                fontWeight = FontWeight.Bold
            )
        )
        val bannerH = h - bannerTop
        drawText(
            textLayoutResult = measured,
            topLeft = Offset(
                x = (w - measured.size.width) / 2f,
                y = bannerTop + (bannerH - measured.size.height) / 2f
            )
        )
    }
}

/**
 * Tappable chip for an A0-produced file referenced by absolute server path.
 * Shows a type-specific document icon + the basename (not the full directory
 * string). Tap fetches the file via FileOpener and hands it to a viewer.
 */
@Composable
private fun A0FileChip(
    path: String,
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val filename = path.substringAfterLast('/').ifBlank { "file" }
    val ext = filename.substringAfterLast('.', "")
    val typeLabel = if (ext.isNotBlank() && ext.length <= 5) ext.uppercase() else "FILE"
    Row(
        modifier = Modifier
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(A0PocketColors.SurfaceVariant)
            .border(
                width = 1.dp,
                color = A0PocketColors.Primary.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable { scope.launch { FileOpener.openFromServer(context, path) } }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FileTypeBadge(
            badge = fileBadgeFor(filename),
            modifier = Modifier
                .size(width = 34.dp, height = 42.dp)
                .padding(end = 12.dp)
        )
        Column {
            Text(
                text = filename,
                color = A0PocketColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "$typeLabel · Tap to open",
                color = A0PocketColors.TextSecondary,
                fontSize = 11.sp
            )
        }
    }
}

// Matches absolute paths under one of the allowlisted A0 roots that look
// like files (have a basename + extension). Mirrors the server-side
// _FILE_GET_ROOTS so over-detection is impossible.
private val A0_PATH_REGEX = Regex(
    """/a0/usr/(?:workdir|projects|a0_pocket)/[A-Za-z0-9_./\-]+\.[A-Za-z0-9]{1,8}"""
)

@Composable
private fun Avatar(isUser: Boolean) {
    val avatarPath by ConfigManager.userAvatarPathFlow.collectAsStateWithLifecycle()
    val displayName by ConfigManager.displayNameFlow.collectAsStateWithLifecycle()
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(A0PocketColors.SurfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (isUser) {
            if (avatarPath != null) {
                val file = remember(avatarPath) { java.io.File(avatarPath!!) }
                AsyncImage(
                    model = file,
                    contentDescription = "you",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val letter = displayName?.takeIf { it.isNotBlank() }?.trim()
                    ?.first()?.uppercase() ?: "Y"
                Text(
                    text = letter,
                    color = A0PocketColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            AsyncImage(
                model = R.mipmap.ic_launcher,
                contentDescription = "Agent Zero",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun HistoricalAttachmentChip(a: io.github.king0james0.a0pocket.chat.ChatAttachmentRef) {
    when {
        a.mime.startsWith("image/") -> ImageAttachment(a)
        a.mime.startsWith("audio/") -> AudioAttachment(a)
        a.mime.startsWith("video/") -> VideoAttachment(a)
        else -> FileAttachmentChip(a)
    }
}

@Composable
private fun VideoAttachment(a: io.github.king0james0.a0pocket.chat.ChatAttachmentRef) {
    val url = remember(a.path) { MobileApiClient.attachmentUrl(a.path) }
    var showPlayer by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(A0PocketColors.SurfaceVariant)
            .size(width = 220.dp, height = 220.dp)
            .clickable(enabled = url != null) { showPlayer = true }
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = a.filename,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(52.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(A0PocketColors.Surface.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = "play",
                tint = A0PocketColors.TextPrimary,
                modifier = Modifier.size(32.dp)
            )
        }
    }
    if (showPlayer && url != null) {
        VideoPlayerDialog(url = url, onDismiss = { showPlayer = false })
    }
}

@Composable
private fun VideoPlayerDialog(url: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val exo = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(Unit) {
        onDispose { exo.release() }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(A0PocketColors.Surface)
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exo
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "close",
                    tint = A0PocketColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun AudioAttachment(a: io.github.king0james0.a0pocket.chat.ChatAttachmentRef) {
    val url = remember(a.path) { MobileApiClient.attachmentUrl(a.path) }
    val playerState by AudioPlaybackController.state.collectAsStateWithLifecycle()
    val isThis = playerState.id == a.path
    val isPlaying = isThis && playerState.isPlaying

    // Tick the playback position while this tile owns the player.
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            AudioPlaybackController.tickPosition()
            delay(200)
        }
    }

    val durationLabel = when {
        isThis && playerState.durationMs > 0 ->
            "${formatClock(playerState.positionMs)} / ${formatClock(playerState.durationMs)}"
        a.size > 0 -> formatSize(a.size)
        else -> "—"
    }
    val fraction: Float = if (isThis && playerState.durationMs > 0) {
        (playerState.positionMs.toFloat() / playerState.durationMs).coerceIn(0f, 1f)
    } else 0f

    Row(
        modifier = Modifier
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(A0PocketColors.SurfaceVariant)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .width(260.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = {
                val u = url ?: return@IconButton
                if (!isThis) AudioPlaybackController.play(a.path, u)
                else AudioPlaybackController.pauseOrResume(a.path)
            },
            enabled = url != null,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "pause" else "play",
                tint = if (url != null) A0PocketColors.Primary else A0PocketColors.TextDisabled
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = a.filename,
                color = A0PocketColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
            Spacer(Modifier.height(3.dp))
            LinearProgressIndicator(
                progress = { fraction },
                color = A0PocketColors.Primary,
                trackColor = A0PocketColors.Surface,
                modifier = Modifier.fillMaxWidth().height(3.dp)
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = durationLabel,
                color = A0PocketColors.TextSecondary,
                fontSize = 10.sp
            )
        }
    }
}

private enum class CameraMode { PHOTO, VIDEO }

private fun formatClock(ms: Int): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val mm = s / 60
    val ss = s % 60
    return "%d:%02d".format(mm, ss)
}

@Composable
private fun ImageAttachment(a: io.github.king0james0.a0pocket.chat.ChatAttachmentRef) {
    val url = remember(a.path) { MobileApiClient.attachmentUrl(a.path) }
    var showFull by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(A0PocketColors.SurfaceVariant)
            .size(width = 220.dp, height = 220.dp)
            .clickable(enabled = url != null) { showFull = true }
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = a.filename,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // No host configured (demo mode or setup incomplete) — fall back
            // to the plain file tile so the bubble isn't a blank square.
            FileAttachmentChip(a)
        }
    }
    if (showFull && url != null) {
        Dialog(
            onDismissRequest = { showFull = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(A0PocketColors.Surface)
                    .clickable { showFull = false },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = a.filename,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun FileAttachmentChip(a: io.github.king0james0.a0pocket.chat.ChatAttachmentRef) {
    Row(
        modifier = Modifier
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(A0PocketColors.SurfaceVariant)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = kindLabel(a.mime),
            color = A0PocketColors.TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(end = 8.dp)
        )
        Column {
            Text(
                text = a.filename,
                color = A0PocketColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = formatSize(a.size),
                color = A0PocketColors.TextSecondary,
                fontSize = 10.sp
            )
        }
    }
}

private fun kindLabel(mime: String): String = when {
    mime.startsWith("image/") -> "IMAGE"
    mime.startsWith("audio/") -> "AUDIO"
    mime.startsWith("video/") -> "VIDEO"
    mime == "application/pdf" -> "PDF"
    else -> "FILE"
}

@Composable
private fun NoChatSelectedState(onCreateChat: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = "No chat selected",
                color = A0PocketColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Open the drawer to pick an existing chat, or start a new one.",
                color = A0PocketColors.TextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(A0PocketColors.Primary)
                    .clickable(onClick = onCreateChat)
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "New chat",
                    color = A0PocketColors.Surface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = stringResource(R.string.chat_empty_title),
                color = A0PocketColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.chat_empty_body),
                color = A0PocketColors.TextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun Composer(
    pendingAttachments: List<PendingAttachment>,
    recording: Boolean,
    draft: String,
    onDraftChange: (String) -> Unit,
    onPickFile: (android.net.Uri) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onCancelRecording: () -> Unit,
    onPrepareCamera: (Boolean) -> android.net.Uri,
    onCameraResult: (Boolean) -> Unit,
    onSend: (String) -> Unit
) {
    val hint = stringResource(R.string.chat_composer_hint)
    val sendCd = stringResource(R.string.chat_send)
    val attachCd = stringResource(R.string.chat_attach)
    val micStartCd = stringResource(R.string.chat_mic_start)
    val micStopCd = stringResource(R.string.chat_mic_stop)

    val context = LocalContext.current

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: android.net.Uri? -> if (uri != null) onPickFile(uri) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) onStartRecording() }

    val photoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success -> onCameraResult(success) }

    val videoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success -> onCameraResult(success) }

    var pendingCameraMode by remember { mutableStateOf<CameraMode?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            when (pendingCameraMode) {
                CameraMode.PHOTO -> photoLauncher.launch(onPrepareCamera(false))
                CameraMode.VIDEO -> videoLauncher.launch(onPrepareCamera(true))
                null -> Unit
            }
        }
        pendingCameraMode = null
    }

    var cameraMenuOpen by remember { mutableStateOf(false) }

    val hasReadyAttachment = pendingAttachments.any {
        it.status == PendingAttachment.Status.READY
    }
    val hasUploadInFlight = pendingAttachments.any {
        it.status == PendingAttachment.Status.UPLOADING
    }
    val canSend = !recording && !hasUploadInFlight &&
        (draft.isNotBlank() || hasReadyAttachment)

    CardSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {

            if (recording) {
                RecordingPill(
                    onStop = onStopRecording,
                    onCancel = onCancelRecording
                )
            } else if (pendingAttachments.isNotEmpty()) {
                AttachmentStrip(
                    attachments = pendingAttachments,
                    onRemove = onRemoveAttachment
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        if (recording) return@IconButton
                        val permission = Manifest.permission.RECORD_AUDIO
                        val granted = ContextCompat.checkSelfPermission(context, permission) ==
                            PackageManager.PERMISSION_GRANTED
                        if (granted) onStartRecording() else micPermissionLauncher.launch(permission)
                    },
                    enabled = !recording
                ) {
                    Icon(
                        imageVector = if (recording) Icons.Outlined.Mic else Icons.Outlined.MicNone,
                        contentDescription = if (recording) micStopCd else micStartCd,
                        tint = if (!recording) A0PocketColors.TextSecondary else A0PocketColors.TextDisabled
                    )
                }
                Box {
                    IconButton(
                        onClick = { cameraMenuOpen = true },
                        enabled = !recording
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CameraAlt,
                            contentDescription = stringResource(R.string.chat_camera),
                            tint = if (!recording) A0PocketColors.TextSecondary else A0PocketColors.TextDisabled
                        )
                    }
                    DropdownMenu(
                        expanded = cameraMenuOpen,
                        onDismissRequest = { cameraMenuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_camera_photo)) },
                            onClick = {
                                cameraMenuOpen = false
                                val cam = Manifest.permission.CAMERA
                                val granted = ContextCompat.checkSelfPermission(context, cam) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (granted) photoLauncher.launch(onPrepareCamera(false))
                                else {
                                    pendingCameraMode = CameraMode.PHOTO
                                    cameraPermissionLauncher.launch(cam)
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_camera_video)) },
                            onClick = {
                                cameraMenuOpen = false
                                val cam = Manifest.permission.CAMERA
                                val granted = ContextCompat.checkSelfPermission(context, cam) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (granted) videoLauncher.launch(onPrepareCamera(true))
                                else {
                                    pendingCameraMode = CameraMode.VIDEO
                                    cameraPermissionLauncher.launch(cam)
                                }
                            }
                        )
                    }
                }
                IconButton(
                    onClick = { filePicker.launch("*/*") },
                    enabled = !recording
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AttachFile,
                        contentDescription = attachCd,
                        tint = if (!recording) A0PocketColors.TextSecondary else A0PocketColors.TextDisabled
                    )
                }
                Box(modifier = Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 10.dp)) {
                    if (draft.isEmpty()) {
                        Text(
                            text = hint,
                            color = A0PocketColors.TextDisabled,
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        enabled = !recording,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp, max = 120.dp),
                        textStyle = TextStyle(
                            color = A0PocketColors.TextPrimary,
                            fontSize = 14.sp
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(A0PocketColors.Primary)
                    )
                }
                IconButton(
                    onClick = { onSend(draft.trim()) },
                    enabled = canSend
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = sendCd,
                        tint = if (canSend) A0PocketColors.Primary else A0PocketColors.TextDisabled
                    )
                }
            }
        }
    }
}

@Composable
private fun AttachmentStrip(
    attachments: List<PendingAttachment>,
    onRemove: (String) -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(attachments, key = { it.id }) { a ->
            AttachmentChip(attachment = a, onRemove = { onRemove(a.id) })
        }
    }
}

@Composable
private fun AttachmentChip(
    attachment: PendingAttachment,
    onRemove: () -> Unit
) {
    val isImageLike = attachment.mime.startsWith("image/") ||
        attachment.mime.startsWith("video/")
    if (isImageLike && attachment.localSource != null) {
        ThumbnailAttachmentChip(attachment, onRemove)
    } else {
        TextAttachmentChip(attachment, onRemove)
    }
}

@Composable
private fun ThumbnailAttachmentChip(
    attachment: PendingAttachment,
    onRemove: () -> Unit
) {
    val isFailed = attachment.status == PendingAttachment.Status.FAILED
    val isUploading = attachment.status == PendingAttachment.Status.UPLOADING
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(A0PocketColors.SurfaceVariant)
    ) {
        AsyncImage(
            model = attachment.localSource,
            contentDescription = attachment.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        if (isUploading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(A0PocketColors.Surface.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = A0PocketColors.Primary
                )
            }
        } else if (isFailed) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(A0PocketColors.Error.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Text("!", color = A0PocketColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        // Small close badge in the top-right.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(2.dp)
                .size(20.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(A0PocketColors.Surface.copy(alpha = 0.7f))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "remove",
                tint = A0PocketColors.TextPrimary,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

@Composable
private fun TextAttachmentChip(
    attachment: PendingAttachment,
    onRemove: () -> Unit
) {
    val isFailed = attachment.status == PendingAttachment.Status.FAILED
    val isUploading = attachment.status == PendingAttachment.Status.UPLOADING
    val background = when {
        isFailed -> A0PocketColors.Error.copy(alpha = 0.18f)
        else -> A0PocketColors.SurfaceVariant
    }
    val title = attachment.displayName
    val subtitle = when {
        isFailed -> attachment.errorMessage ?: "upload failed"
        isUploading -> formatProgress(attachment)
        else -> formatSize(attachment.sizeBytes)
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isUploading) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = A0PocketColors.Primary
            )
            Spacer(Modifier.width(8.dp))
        }
        Column {
            Text(
                text = title,
                color = A0PocketColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = if (isFailed) A0PocketColors.Error else A0PocketColors.TextSecondary,
                fontSize = 10.sp
            )
        }
        Spacer(Modifier.width(6.dp))
        IconButton(onClick = onRemove, modifier = Modifier.size(22.dp)) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "remove",
                tint = A0PocketColors.TextSecondary,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun RecordingPill(
    onStop: () -> Unit,
    onCancel: () -> Unit
) {
    var elapsedMs by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = System.currentTimeMillis()
        while (true) {
            elapsedMs = System.currentTimeMillis() - start
            delay(200)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(A0PocketColors.Error.copy(alpha = 0.18f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Mic,
            contentDescription = null,
            tint = A0PocketColors.Error,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "Recording · ${formatElapsed(elapsedMs)}",
            color = A0PocketColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "cancel",
                tint = A0PocketColors.TextSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onStop, modifier = Modifier.size(28.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Send,
                contentDescription = "stop and attach",
                tint = A0PocketColors.Primary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun formatProgress(a: PendingAttachment): String {
    if (a.sizeBytes <= 0L) return "uploading…"
    val pct = (a.progressFraction * 100).toInt()
    return "uploading ${pct}% · ${formatSize(a.sizeBytes)}"
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.0f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GB".format(gb)
}

private fun formatElapsed(ms: Long): String {
    val s = ms / 1000
    val mm = s / 60
    val ss = s % 60
    return "%d:%02d".format(mm, ss)
}
