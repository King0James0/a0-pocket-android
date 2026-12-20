package io.github.king0james0.a0pocket.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.king0james0.a0pocket.chats.MenuText
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import kotlinx.coroutines.launch

/**
 * B5a: one project folder of the Chats tab, as Agent Zero's web page shows it: the project's colour, its title and
 * how many chats it holds. A tap folds or unfolds it; the + starts a new chat in the project.
 */
@Composable
internal fun FolderRow(folder: MenuText.Folder, open: Boolean, onToggle: () -> Unit, onNewChat: () -> Unit) {
    val title = folder.project.title.ifBlank { folder.project.name }
    val tint = MenuText.color(folder.project.color)?.let { Color(it) } ?: A0PocketColors.TextSecondary
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = if (open) "Fold" else "Unfold", onClick = onToggle)
            .semantics { contentDescription = "Project $title, ${folder.chats.size} chats"; stateDescription = if (open) "Open" else "Folded" }
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (open) Icons.Outlined.ExpandMore else Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null,
            tint = A0PocketColors.TextSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(6.dp))
        Icon(Icons.Outlined.Folder, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(10.dp))
        Text(title, color = A0PocketColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.weight(1f))
        Text("${folder.chats.size}", color = A0PocketColors.TextSecondary, fontSize = 12.sp)
        IconButton(onClick = onNewChat) {
            Icon(Icons.Outlined.Add, contentDescription = "New chat in $title", tint = A0PocketColors.Primary)
        }
    }
}

/** B5a: the colours offered for a new project, from Agent Zero's own project colours (with their names). */
private val COLOURS = listOf("" to "No colour", "#3a86ff" to "Azure", "#06d6a0" to "Teal", "#2a9d8f" to "Jungle green",
    "#e9c46a" to "Saffron", "#fb5607" to "Orange peel", "#ff6b6b" to "Vibrant red", "#9b5de5" to "Amethyst", "#6c757d" to "Slate gray")

/**
 * B5a: "New project": a title, a description and a colour, made in Agent Zero through its own project code.
 * [make] answers null when it worked, or the server's sentence, which the box shows.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)     // FlowRow: the swatches wrap
@Composable
internal fun NewProjectDialog(onDismiss: () -> Unit, make: suspend (title: String, description: String, color: String) -> String?) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var colour by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("New project") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = title, onValueChange = { if (it.length <= 200) title = it },
                    singleLine = true, label = { Text("Title") })
                OutlinedTextField(value = description, onValueChange = { if (it.length <= 2000) description = it },
                    maxLines = 4, label = { Text("Description (optional)") })
                Text("Colour", color = A0PocketColors.TextSecondary, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    COLOURS.forEach { (hex, name) ->
                        val picked = colour == hex
                        val fill = MenuText.color(hex)?.let { Color(it) } ?: A0PocketColors.SurfaceVariant
                        Spacer(
                            Modifier.size(32.dp).clip(CircleShape).background(fill)
                                .border(if (picked) 3.dp else 1.dp, if (picked) A0PocketColors.TextPrimary else A0PocketColors.Divider, CircleShape)
                                .clickable(role = Role.RadioButton) { colour = hex }
                                .semantics { contentDescription = name; selected = picked }
                        )
                    }
                }
                said?.let { Text(it, color = A0PocketColors.Error, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank() && !busy, onClick = {
                busy = true; said = null
                scope.launch {
                    val error = make(title.trim(), description.trim(), colour)
                    busy = false
                    if (error == null) onDismiss() else said = error
                }
            }) { Text(if (busy) "Making…" else "Make") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}
