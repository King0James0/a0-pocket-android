package io.github.king0james0.a0pocket.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import io.github.king0james0.a0pocket.ui.theme.LocalPocketMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import io.github.king0james0.a0pocket.chats.MenuText
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.king0james0.a0pocket.api.models.ChatContext
import io.github.king0james0.a0pocket.api.models.PocketProject
import androidx.compose.material.icons.outlined.CreateNewFolder
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.notifications.BellAction
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors

/**
 * App-wide navigation drawer. Replaces the former bottom navigation bar:
 * the hamburger on every screen opens this, and the bottom bar is gone so
 * Chat reclaims that vertical space.
 *
 * Layout (top to bottom): app title, the primary destinations (New chat /
 * Chats / Tasks / Terminal / Status), a divider, then a "Recent" list of
 * the 10 most-recently-active chats for one-tap return. The full chat
 * history (with delete) lives behind the "Chats" entry — see
 * [ChatHistoryScreen].
 */
@Composable
fun ChatDrawerContent(
    contexts: List<ChatContext>,
    activeContextId: String,
    onNewChat: () -> Unit,
    onOpenChats: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenStatus: () -> Unit,
    onSelectChat: (String) -> Unit,
    onRefresh: () -> Unit,
    onDeleteChat: (String) -> Unit = {},
    onOpenArchived: () -> Unit = {},
    onArchiveChat: (String, Boolean) -> Unit = { _, _ -> },   // N3: (chat id, archived)
) {
    LaunchedEffect(Unit) { onRefresh() }

    val statusBarPadding = WindowInsets.statusBars.asPaddingValues()
    val recent = MenuText.listed(contexts).take(10)                 // U3: pinned first, archived left out
    val archivedCount = contexts.count { it.archived }
    var shown by remember { mutableStateOf("" to Side.NONE) }       // U5 + N3: the one row whose button shows

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(A0PocketColors.Surface)
            .padding(top = statusBarPadding.calculateTopPadding())
    ) {
        Text(
            text = "A0 Pocket",
            color = A0PocketColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 12.dp)
        )

        DrawerNavItem(
            icon = Icons.Outlined.Add,
            label = "New chat",
            onClick = onNewChat,
            iconTint = A0PocketColors.Primary,
            labelColor = A0PocketColors.Primary,
        )
        DrawerNavItem(icon = Icons.AutoMirrored.Outlined.Chat, label = "Chats", onClick = onOpenChats)
        DrawerNavItem(icon = Icons.AutoMirrored.Outlined.Assignment, label = "Tasks", onClick = onOpenTasks)
        DrawerNavItem(icon = Icons.Outlined.Terminal, label = "Terminal", onClick = onOpenTerminal)
        DrawerNavItem(icon = Icons.Outlined.Settings, label = "Settings", onClick = onOpenStatus)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .height(1.dp)
                .background(A0PocketColors.Divider)
        )

        Text(
            text = "Recent",
            color = A0PocketColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 6.dp)
        )

        // N1: the end of the list clears the navigation bar (3-button bar or gesture line)
        LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            items(recent, key = { it.id }) { ctx ->
                RecentChatRow(
                    context = ctx,
                    isActive = ctx.id == activeContextId,
                    side = if (shown.first == ctx.id) shown.second else Side.NONE,
                    anySide = shown.second != Side.NONE,
                    onSide = { shown = ctx.id to it },
                    onSelect = { onSelectChat(ctx.id) },
                    onArchive = { onArchiveChat(ctx.id, true) },
                    onDelete = { onDeleteChat(ctx.id) },
                )
            }
            if (archivedCount > 0) item(key = "archived") {
                ArchivedRow(archivedCount, onClick = onOpenArchived, start = 20.dp)
            }
        }
    }
}

/** U3: the last row of a chat list: "Archived (n)" opens the archived chats. */
@Composable
private fun ArchivedRow(count: Int, onClick: () -> Unit, start: androidx.compose.ui.unit.Dp) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = start, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Archive, contentDescription = null, tint = A0PocketColors.TextSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(12.dp))
        Text("Archived ($count)", color = A0PocketColors.TextSecondary, fontSize = 14.sp)
    }
}

/**
 * N4 (James's P3): working = a pulsing dot in the accent colour, paused = a grey dot, new reply = a green dot,
 * nothing new = no dot. With the phone's "remove animations" on, the working dot stays still.
 */
@Composable
private fun StatusMark(mark: MenuText.Mark) {
    val words = mark.words ?: return
    val color = when (mark) {
        MenuText.Mark.WORKING -> A0PocketColors.Primary
        MenuText.Mark.PAUSED -> A0PocketColors.TextDisabled
        else -> A0PocketColors.Success
    }
    val alpha = if (mark == MenuText.Mark.WORKING && !LocalPocketMotion.current.reduced) {
        rememberInfiniteTransition(label = "mark")
            .animateFloat(1f, 0.25f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse").value
    } else 1f
    Box(
        Modifier.padding(start = 8.dp).size(10.dp).graphicsLayer { this.alpha = alpha }.clip(CircleShape).background(color)
            .semantics { contentDescription = words }
    )
}

@Composable
private fun PinMark(pinned: Boolean) {
    if (pinned) Icon(Icons.Outlined.PushPin, contentDescription = "Pinned", tint = A0PocketColors.TextSecondary,
        modifier = Modifier.padding(end = 6.dp).size(14.dp))
}

@Composable
private fun DrawerNavItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    iconTint: Color = A0PocketColors.TextSecondary,
    labelColor: Color = A0PocketColors.TextPrimary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = iconTint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.size(16.dp))
        Text(
            text = label,
            color = labelColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** Which button of a [SwipeRow] shows: none, the trash (row moved left) or Archive (row moved right). */
private enum class Side { NONE, TRASH, ARCHIVE }

/**
 * U5 + N3: a chat row that slides. Swiped left (only where [onDelete] is set: the drawer) it shows a red trash
 * button; swiped right it shows Archive (Unarchive for an archived chat). A tap on the button acts. Swiping back,
 * or a tap on any row while a button shows, closes it and changes nothing. The row takes a drag only in a
 * direction it has a button for, so the Chats tab's own swipe left (close the list) still works.
 */
@Composable
private fun SwipeRow(
    context: ChatContext,
    background: Color,
    side: Side,
    anySide: Boolean,
    onSide: (Side) -> Unit,
    onSelect: () -> Unit,
    onArchive: () -> Unit,
    onDelete: (() -> Unit)?,
    padding: PaddingValues,
    content: @Composable RowScope.() -> Unit,
) {
    val button = 88.dp
    val px = with(LocalDensity.current) { button.toPx() }
    val min = if (onDelete != null) -px else 0f
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun at(s: Side) = when (s) { Side.TRASH -> -px; Side.ARCHIVE -> px; Side.NONE -> 0f }
    LaunchedEffect(side) { x.animateTo(at(side)) }
    Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        // only while the row is moved: a hidden button would still reach a screen reader (it uses the menu)
        if (x.value > 0f || side == Side.ARCHIVE) {
            Row(
                Modifier.align(Alignment.CenterStart).width(button).fillMaxHeight().background(A0PocketColors.Primary)
                    .clickable { onSide(Side.NONE); onArchive() },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label = if (context.archived) "Unarchive" else "Archive"
                Icon(if (context.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, contentDescription = null,
                    tint = A0PocketColors.Background, modifier = Modifier.size(18.dp))
                Text(label, color = A0PocketColors.Background, fontSize = 11.sp, maxLines = 1,
                    modifier = Modifier.padding(start = 4.dp).semantics { contentDescription = "$label chat" })
            }
        }
        if (onDelete != null && (x.value < 0f || side == Side.TRASH)) {
            Box(
                Modifier.align(Alignment.CenterEnd).width(button).fillMaxHeight().background(A0PocketColors.Error)
                    .clickable { onSide(Side.NONE); onDelete() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Delete, contentDescription = "Delete chat", tint = Color.White) }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(x.value.roundToInt(), 0) }
                .background(background)                  // opaque, so a button shows only where the row moved away
                .pointerInput(context.id, side, onDelete != null) {
                    awaitEachGesture {
                        // a swipe that starts on an open button can only close it, never open the other side
                        val lo = if (side == Side.ARCHIVE) 0f else min
                        val hi = if (side == Side.TRASH) 0f else px
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                            if (x.value != 0f || over > 0f || min < 0f) {
                                change.consume()         // a direction with no button is left to the list
                                scope.launch { x.snapTo((x.value + over).coerceIn(lo, hi)) }
                            }
                        } ?: return@awaitEachGesture
                        val ended = horizontalDrag(drag.id) { change ->
                            val dx = change.positionChange().x
                            change.consume()
                            scope.launch { x.snapTo((x.value + dx).coerceIn(lo, hi)) }
                        }
                        val next = when {
                            !ended -> side
                            x.value > px / 2 -> Side.ARCHIVE
                            x.value < -px / 2 -> Side.TRASH
                            else -> Side.NONE
                        }
                        if (next == side) scope.launch { x.animateTo(at(next)) }
                        onSide(next)
                    }
                }
                .clickable { if (anySide) onSide(Side.NONE) else onSelect() }
                .padding(padding),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** U5 + N3: a Recent row of the drawer: swipe left for the trash, swipe right for Archive. */
@Composable
private fun RecentChatRow(
    context: ChatContext,
    isActive: Boolean,
    side: Side,
    anySide: Boolean,
    onSide: (Side) -> Unit,
    onSelect: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    SwipeRow(
        context = context,
        background = if (isActive) A0PocketColors.SurfaceVariant else A0PocketColors.Surface,
        side = side, anySide = anySide, onSide = onSide, onSelect = onSelect, onArchive = onArchive, onDelete = onDelete,
        padding = PaddingValues(horizontal = 20.dp, vertical = 11.dp),
    ) {
            PinMark(context.pinned)
            Text(
                text = context.displayName.ifBlank { context.id },
                color = if (isActive) A0PocketColors.TextPrimary else A0PocketColors.TextSecondary,
                fontSize = 14.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                modifier = Modifier.weight(1f, fill = false),
            )
            StatusMark(context.mark)
    }
}

/**
 * Full chat history — the destination behind the drawer's "Chats" entry.
 * Lists every mobile-* context (newest first) with select + delete. The
 * drawer itself only shows the recent slice; this is the complete list.
 */
@Composable
fun ChatHistoryScreen(
    contexts: List<ChatContext>,
    activeContextId: String,
    onMenu: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onNewChat: () -> Unit,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    archivedView: Boolean = false,          // U3: the Archived list (from "Archived (n)"), with a back arrow
    onOpenArchived: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    onArchive: (String, Boolean) -> Unit = { _, _ -> },     // N3: (chat id, archived)
    projects: List<PocketProject>? = null,                  // B5a: the folders; null = the plain list
    foldersOff: String? = null,                             // B5a: the server's sentence when its folder view is off
    onNewChatIn: (String) -> Unit = {},                     // B5a: a new chat in this project
    onNewProject: suspend (String, String, String) -> String? = { _, _, _ -> null },
) {
    LaunchedEffect(Unit) { onRefresh() }

    val grouped = if (archivedView || projects == null) null else MenuText.folders(contexts, projects)
    val sorted = if (archivedView) MenuText.archived(contexts) else grouped?.second ?: MenuText.listed(contexts)
    val archivedCount = contexts.count { it.archived }
    var shown by remember { mutableStateOf("" to Side.NONE) }          // N3: the one row whose button shows
    var folded by remember { mutableStateOf(emptySet<String>()) }      // B5a: the folders the user folded
    var making by remember { mutableStateOf(false) }

    if (making) NewProjectDialog(onDismiss = { making = false }, make = onNewProject)

    A0PocketScaffold(
        title = if (archivedView) "Archived" else "Chats",
        onMenu = if (archivedView) null else onMenu,
        onBack = if (archivedView) onBack else null,
        actions = {
            if (grouped != null) IconButton(onClick = { making = true }) {
                Icon(Icons.Outlined.CreateNewFolder, contentDescription = "New project", tint = A0PocketColors.Primary)
            }
            if (!archivedView) IconButton(onClick = onNewChat) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "New chat",
                    tint = A0PocketColors.Primary,
                )
            }
            BellAction()                                            // B5: the bell on the Chats list too
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                // Swipe left to dismiss the list and return to the chat.
                .pointerInput(Unit) {
                    val thresholdPx = 80.dp.toPx()
                    var totalDx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDx = 0f },
                        onDragCancel = { totalDx = 0f },
                        onDragEnd = { if (totalDx <= -thresholdPx) onClose() },
                        onHorizontalDrag = { _, dragAmount -> totalDx += dragAmount },
                    )
                }
        ) {
            @Composable
            fun Chat(ctx: ChatContext, start: androidx.compose.ui.unit.Dp) = ContextRow(
                context = ctx,
                isActive = ctx.id == activeContextId,
                side = if (shown.first == ctx.id) shown.second else Side.NONE,
                anySide = shown.second != Side.NONE,
                onSide = { shown = ctx.id to it },
                onSelect = { onSelect(ctx.id) },
                onArchive = { onArchive(ctx.id, !ctx.archived) },
                onDelete = { onDelete(ctx.id) },
                start = start,
            )
            if (!archivedView && foldersOff != null) item(key = "folders_off") {
                Text(foldersOff, color = A0PocketColors.TextSecondary, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
            grouped?.first?.forEach { folder ->
                val name = folder.project.name
                item(key = "folder:$name") {
                    FolderRow(folder, open = name !in folded,
                        onToggle = { folded = if (name in folded) folded - name else folded + name },
                        onNewChat = { onNewChatIn(name) })
                }
                if (name !in folded) items(folder.chats, key = { it.id }) { ctx -> Chat(ctx, 44.dp) }
            }
            items(sorted, key = { it.id }) { ctx -> Chat(ctx, 16.dp) }
            if (!archivedView && archivedCount > 0) item(key = "archived") {
                ArchivedRow(archivedCount, onClick = onOpenArchived, start = 16.dp)
            }
            if (archivedView && sorted.isEmpty()) item(key = "none") {
                Text("No archived chats.", color = A0PocketColors.TextSecondary, fontSize = 14.sp,
                    modifier = Modifier.padding(16.dp))
            }
        }
    }
}

/** A row of the Chats tab: its trash icon stays (D6 of plan 0.2.0); swipe right for Archive (N3). */
@Composable
private fun ContextRow(
    context: ChatContext,
    isActive: Boolean,
    side: Side,
    anySide: Boolean,
    onSide: (Side) -> Unit,
    onSelect: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    start: androidx.compose.ui.unit.Dp = 16.dp,             // B5a: a chat inside a project folder is indented
) {
    SwipeRow(
        context = context,
        background = if (isActive) A0PocketColors.SurfaceVariant else A0PocketColors.Surface,
        side = side, anySide = anySide, onSide = onSide, onSelect = onSelect, onArchive = onArchive, onDelete = null,
        padding = PaddingValues(start = start, end = 16.dp, top = 12.dp, bottom = 12.dp),
    ) {
        PinMark(context.pinned)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = context.displayName.ifBlank { context.id },
                color = A0PocketColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
            )
            if (context.id != context.displayName) {
                Text(
                    text = context.id,
                    color = A0PocketColors.TextDisabled,
                    fontSize = 10.sp
                )
            }
        }
        if (isActive) {
            Text(
                text = "Active",
                color = A0PocketColors.TextDisabled,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
        StatusMark(context.mark)
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = "Delete chat",
                tint = A0PocketColors.Error
            )
        }
    }
}
