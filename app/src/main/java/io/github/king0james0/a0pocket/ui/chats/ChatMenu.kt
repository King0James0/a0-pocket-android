package io.github.king0james0.a0pocket.ui.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.king0james0.a0pocket.api.models.PocketChatInfo
import io.github.king0james0.a0pocket.api.models.PocketCompactStats
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.chats.MenuText
import io.github.king0james0.a0pocket.chats.MenuText.Item
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** A round icon button with a soft tint of its own colour behind it (O1: Pause, and Stop in red). */
@Composable
fun RoundAction(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Box(Modifier.size(36.dp).background(tint.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
        }
    }
}

/** The context gauge (U1): a ring with the percent inside; a tap tells "N of M tokens (P%)". Hidden with no numbers. */
@Composable
fun GaugeRing(info: PocketChatInfo?) {
    val pct = MenuText.percent(info?.tokens, info?.contextWindow) ?: return
    val c = LocalPocket.current
    var told by remember { mutableStateOf(false) }
    val colour = when {
        pct >= 90 -> c.danger
        pct >= 75 -> c.warning
        else -> c.accent
    }
    Box(Modifier.size(48.dp).clickable { told = true }.semantics { contentDescription = "Context $pct percent" },
        contentAlignment = Alignment.Center) {
        CircularProgressIndicator(progress = { pct / 100f }, modifier = Modifier.size(32.dp), color = colour,
            trackColor = c.fill, strokeWidth = 3.dp)
        Text("$pct", fontSize = 10.sp, color = c.text, style = MaterialTheme.typography.labelSmall)
    }
    if (told) AlertDialog(
        onDismissRequest = { told = false },
        title = { Text("Context") },
        text = { Text(MenuText.gauge(info!!.tokens!!, info.contextWindow!!)) },
        confirmButton = { TextButton(onClick = { told = false }) { Text("OK") } },
    )
}

private sealed interface Open {
    data object Rename : Open
    data class Compact(val stats: PocketCompactStats) : Open
    data object Profiles : Open
    data object Presets : Open
    data object Delete : Open
    data class Said(val text: String) : Open
}

/**
 * The ⋮ menu of an open chat (U2). Each item runs the plugin's 1.1 routes; an item that cannot run says why (a
 * built-in plugin turned off, an old plugin) instead of hiding. [onChanged] gets the new chat_info.
 */
@Composable
fun ChatMenuButton(contextId: String, info: PocketChatInfo?, infoError: String?,
                   onChanged: (PocketChatInfo) -> Unit, onDeleted: () -> Unit) {
    val c = LocalPocket.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Open?>(null) }

    fun change(field: String, value: kotlinx.serialization.json.JsonElement) = scope.launch {
        ChatsHub.change(contextId, field, value)
            .onSuccess(onChanged)
            .onFailure { open = Open.Said(MenuText.error(it)) }
    }

    fun pick(item: Item) {
        expanded = false
        MenuText.blocked(item, info, infoError)?.let { open = Open.Said(it); return }
        val i = info
        when (item) {
            Item.RENAME -> open = Open.Rename
            Item.PIN -> change("pinned", JsonPrimitive(!(i?.pinned ?: false)))
            Item.ARCHIVE -> change("archived", JsonPrimitive(!(i?.archived ?: false)))
            Item.COMPACT -> scope.launch {
                ChatsHub.compact(contextId, "stats")
                    .onSuccess { r -> open = r.stats?.let { Open.Compact(it) } ?: Open.Said("Agent Zero gave no numbers.") }
                    .onFailure { open = Open.Said(MenuText.error(it)) }
            }
            Item.PROFILE -> open = Open.Profiles
            Item.PRESET -> open = Open.Presets
            Item.DELETE -> open = Open.Delete
        }
    }

    IconButton(onClick = { expanded = true }) {
        Icon(Icons.Outlined.MoreVert, contentDescription = "Chat menu", tint = c.text)
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        Item.entries.forEach { item ->
            val off = item != Item.DELETE && MenuText.blocked(item, info, infoError) != null
            DropdownMenuItem(
                text = { Text(MenuText.label(item, info), color = when {
                    item == Item.DELETE -> c.danger
                    off -> c.textDisabled
                    else -> c.text
                }) },
                onClick = { pick(item) },
            )
        }
    }

    when (val o = open) {
        null -> {}
        is Open.Said -> AlertDialog(onDismissRequest = { open = null }, text = { Text(o.text) },
            confirmButton = { TextButton(onClick = { open = null }) { Text("OK") } })
        Open.Rename -> {
            // the old name starts selected: typing replaces it, a tap keeps it
            var name by remember { info?.name.orEmpty().let { mutableStateOf(TextFieldValue(it, TextRange(0, it.length))) } }
            AlertDialog(onDismissRequest = { open = null }, title = { Text("Rename") },
                text = { OutlinedTextField(value = name, onValueChange = { name = if (it.text.length > 200) name else it },
                    singleLine = true, label = { Text("Name") }) },
                confirmButton = { TextButton(enabled = name.text.isNotBlank(), onClick = {
                    open = null; change("name", JsonPrimitive(name.text.trim()))
                }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { open = null }) { Text("Cancel") } })
        }
        is Open.Compact -> AlertDialog(onDismissRequest = { open = null }, title = { Text("Compact this chat?") },
            text = { Text(MenuText.compactQuestion(o.stats.messageCount, o.stats.tokenCount, o.stats.modelName)) },
            confirmButton = { TextButton(onClick = {
                open = null
                scope.launch {
                    ChatsHub.compact(contextId, "compact")
                        .onSuccess { ChatsHub.info(contextId).onSuccess(onChanged) }
                        .onFailure { open = Open.Said(MenuText.error(it)) }
                }
            }) { Text("Compact") } },
            dismissButton = { TextButton(onClick = { open = null }) { Text("Cancel") } })
        Open.Profiles -> PickList("Agent profile", info?.agentProfiles.orEmpty().map { it.name to it.label.ifBlank { it.name } },
            chosen = info?.agentProfile, onDismiss = { open = null }) { open = null; change("agent_profile", JsonPrimitive(it)) }
        Open.Presets -> {
            val p = info?.modelPreset
            val rows = listOf("" to "Default (Agent Zero's setting)") + p?.names.orEmpty().map { it to it }
            PickList("Model preset", rows, chosen = if (p?.chosenHere == true) p.effective else "", onDismiss = { open = null }) {
                open = null; change("model_preset", if (it.isEmpty()) JsonNull else JsonPrimitive(it))
            }
        }
        Open.Delete -> DeleteChatDialog(onDismiss = { open = null }) {
            open = null
            scope.launch { if (ChatsHub.delete(contextId)) onDeleted() }
        }
    }
}

/** The one question before a chat is deleted, from its menu or by a swipe in a list. */
@Composable
fun DeleteChatDialog(onDismiss: () -> Unit, onDelete: () -> Unit) =
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Delete this chat?") },
        text = { Text((if (ConfigManager.liteMode) "The chat is deleted from this phone." else "The chat is deleted in Agent Zero too.") +
            " This cannot be undone.") },
        confirmButton = { TextButton(onClick = onDelete) { Text("Delete", color = LocalPocket.current.danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })

/** A short list to pick one from; the chosen one has a check mark. */
@Composable
private fun PickList(title: String, rows: List<Pair<String, String>>, chosen: String?, onDismiss: () -> Unit,
                     onPick: (String) -> Unit) {
    val c = LocalPocket.current
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                rows.forEach { (value, label) ->
                    Box(Modifier.fillMaxWidth().clickable { onPick(value) }.padding(vertical = 12.dp)) {
                        Text(label, color = c.text, modifier = Modifier.align(Alignment.CenterStart))
                        if (value == chosen) Icon(Icons.Outlined.Check, contentDescription = "Chosen", tint = c.accent,
                            modifier = Modifier.align(Alignment.CenterEnd))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
