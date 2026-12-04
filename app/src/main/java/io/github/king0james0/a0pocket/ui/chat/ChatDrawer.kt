package io.github.king0james0.a0pocket.ui.chat

import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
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
) {
    LaunchedEffect(Unit) { onRefresh() }

    val statusBarPadding = WindowInsets.statusBars.asPaddingValues()
    val recent = MenuText.listed(contexts).take(10)                 // U3: pinned first, archived left out
    val archivedCount = contexts.count { it.archived }
    var revealed by remember { mutableStateOf<String?>(null) }      // U5: the one row whose trash shows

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

        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            items(recent, key = { it.id }) { ctx ->
                RecentChatRow(
                    context = ctx,
                    isActive = ctx.id == activeContextId,
                    revealed = revealed == ctx.id,
                    anyRevealed = revealed != null,
                    onReveal = { open -> revealed = if (open) ctx.id else null },
                    onSelect = { onSelectChat(ctx.id) },
                    onDelete = { revealed = null; onDeleteChat(ctx.id) },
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

/**
 * U5: a Recent row. Swiped left it slides over a red trash button; a tap on the button deletes. Swiping back,
 * or a tap on any row while a trash shows, closes it and deletes nothing.
 */
@Composable
private fun RecentChatRow(
    context: ChatContext,
    isActive: Boolean,
    revealed: Boolean,
    anyRevealed: Boolean,
    onReveal: (Boolean) -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val trash = 72.dp
    val trashPx = with(LocalDensity.current) { trash.toPx() }
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(revealed) { x.animateTo(if (revealed) -trashPx else 0f) }
    // opaque, so the red button shows only where the row has moved away
    val bg = if (isActive) A0PocketColors.SurfaceVariant else A0PocketColors.Surface
    Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        // only while the row is moved: a hidden button would still reach a screen reader (it uses the menu's Delete)
        if (revealed || x.value < 0f) {
            Box(
                Modifier.align(Alignment.CenterEnd).width(trash).fillMaxHeight().background(A0PocketColors.Error)
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Delete, contentDescription = "Delete chat", tint = Color.White) }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(x.value.roundToInt(), 0) }
                .background(bg)
                .pointerInput(context.id, revealed) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val open = x.value < -trashPx / 2
                            if (open == revealed) scope.launch { x.animateTo(if (open) -trashPx else 0f) }
                            onReveal(open)
                        },
                        onDragCancel = { scope.launch { x.animateTo(if (revealed) -trashPx else 0f) } },
                        onHorizontalDrag = { change, dx ->
                            change.consume()                 // the drawer's own swipe-to-close stays out of it
                            scope.launch { x.snapTo((x.value + dx).coerceIn(-trashPx, 0f)) }
                        },
                    )
                }
                .clickable { if (anyRevealed) onReveal(false) else onSelect() }
                .padding(horizontal = 20.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PinMark(context.pinned)
            Text(
                text = context.displayName.ifBlank { context.id },
                color = if (isActive) A0PocketColors.TextPrimary else A0PocketColors.TextSecondary,
                fontSize = 14.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
        }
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
) {
    LaunchedEffect(Unit) { onRefresh() }

    val sorted = if (archivedView) MenuText.archived(contexts) else MenuText.listed(contexts)
    val archivedCount = contexts.count { it.archived }

    A0PocketScaffold(
        title = if (archivedView) "Archived" else "Chats",
        onMenu = if (archivedView) null else onMenu,
        onBack = if (archivedView) onBack else null,
        actions = {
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
            items(sorted, key = { it.id }) { ctx ->
                ContextRow(
                    context = ctx,
                    isActive = ctx.id == activeContextId,
                    onSelect = { onSelect(ctx.id) },
                    onDelete = { onDelete(ctx.id) }
                )
            }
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

@Composable
private fun ContextRow(
    context: ChatContext,
    isActive: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val bg = if (isActive) A0PocketColors.SurfaceVariant else A0PocketColors.Surface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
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
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = "Delete chat",
                tint = A0PocketColors.Error
            )
        }
    }
}
