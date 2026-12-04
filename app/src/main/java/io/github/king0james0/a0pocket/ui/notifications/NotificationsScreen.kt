package io.github.king0james0.a0pocket.ui.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.king0james0.a0pocket.api.models.PocketInboxRow
import io.github.king0james0.a0pocket.inbox.WhatsNewText
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import kotlinx.coroutines.launch

/**
 * The what-is-new list (A8, CONTRACT P4). It reads the list each time it opens. A tap marks that one row
 * read and opens its chat or task; nothing is marked read only because the list was looked at.
 */
@Composable
fun WhatsNewDialog(onDismiss: () -> Unit, onOpen: (WhatsNewText.Target) -> Unit) {
    val inbox = Live.inbox
    val scope = rememberCoroutineScope()
    val items by inbox.items.collectAsStateWithLifecycle()
    val unread by inbox.unread.collectAsStateWithLifecycle()
    val notice by inbox.notice.collectAsStateWithLifecycle()
    var confirmAll by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { inbox.reload() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        A0PocketScaffold(
            title = if (unread > 0) "What is new · $unread" else "What is new",
            onBack = onDismiss,
            actions = {
                if (unread > 0) {
                    TextButton(onClick = { scope.launch { inbox.markAllRead() } }) {
                        Text("Mark all read", color = A0PocketColors.Primary, fontSize = 13.sp)
                    }
                }
                if (items.isNotEmpty()) {
                    TextButton(onClick = { confirmAll = true }) {
                        Text("Delete all", color = A0PocketColors.Error, fontSize = 13.sp)
                    }
                }
            }
        ) { pad ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { Text(WhatsNewText.NO_PUSH, color = A0PocketColors.TextSecondary, fontSize = 13.sp) }
                notice?.let { n -> item { Text(n, color = A0PocketColors.Error, fontSize = 13.sp) } }
                if (items.isEmpty()) {
                    item { Text("Nothing new.", color = A0PocketColors.TextSecondary, fontSize = 14.sp,
                        modifier = Modifier.padding(top = 24.dp)) }
                }
                items(items, key = { it.id }) { row ->
                    InboxRow(
                        row = row,
                        onTap = {
                            scope.launch { inbox.markRead(row) }
                            val target = WhatsNewText.target(row)
                            if (target != WhatsNewText.Target.Nothing) { onDismiss(); onOpen(target) }
                        },
                        onDelete = { scope.launch { inbox.delete(row) } }
                    )
                }
            }
        }
    }

    if (confirmAll) {
        val count = items.size
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text("Delete everything in the list?") },
            text = { Text(if (count == 1) "1 item is deleted from this phone's list." else "$count items are deleted from this phone's list.") },
            confirmButton = {
                TextButton(onClick = { confirmAll = false; scope.launch { inbox.deleteAll() } }) {
                    Text("Delete all", color = A0PocketColors.Error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun InboxRow(row: PocketInboxRow, onTap: () -> Unit, onDelete: () -> Unit) {
    val now = System.currentTimeMillis() / 1000.0
    PocketCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onTap)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!row.read) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(A0PocketColors.Primary))
                Spacer(Modifier.size(8.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("${WhatsNewText.kind(row)} · ${WhatsNewText.ago(row.createdAt, now)}",
                    color = when (row.level) {                    // an alert's kind line in its level's colour
                        "error" -> A0PocketColors.Error
                        "warning" -> A0PocketColors.Warning
                        "success" -> A0PocketColors.Success
                        else -> A0PocketColors.TextSecondary
                    }, fontSize = 12.sp)
                Text(row.title, color = A0PocketColors.TextPrimary, fontSize = 15.sp,
                    fontWeight = if (row.read) FontWeight.Normal else FontWeight.SemiBold, maxLines = 2)
                if (row.preview.isNotBlank()) {
                    Text(row.preview, color = A0PocketColors.TextSecondary, fontSize = 13.sp, maxLines = 3)
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete this item", tint = A0PocketColors.TextSecondary)
            }
        }
    }
}
