package io.github.king0james0.a0pocket.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
) {
    LaunchedEffect(Unit) { onRefresh() }

    val statusBarPadding = WindowInsets.statusBars.asPaddingValues()
    val recent = contexts.sortedByDescending { it.lastMessageAtMs }.take(10)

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
                    onSelect = { onSelectChat(ctx.id) },
                )
            }
        }
    }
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

@Composable
private fun RecentChatRow(
    context: ChatContext,
    isActive: Boolean,
    onSelect: () -> Unit,
) {
    val bg = if (isActive) A0PocketColors.SurfaceVariant else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(onClick = onSelect)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = context.displayName.ifBlank { context.id },
            color = if (isActive) A0PocketColors.TextPrimary else A0PocketColors.TextSecondary,
            fontSize = 14.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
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
) {
    LaunchedEffect(Unit) { onRefresh() }

    val sorted = contexts.sortedByDescending { it.lastMessageAtMs }

    A0PocketScaffold(
        title = "Chats",
        onMenu = onMenu,
        actions = {
            IconButton(onClick = onNewChat) {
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
