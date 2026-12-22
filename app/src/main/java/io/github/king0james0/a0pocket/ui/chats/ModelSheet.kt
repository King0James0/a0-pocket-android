package io.github.king0james0.a0pocket.ui.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.ChatGpt
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.lite.PhoneModel
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import kotlinx.coroutines.launch

/**
 * U3 (James, 2026-12-22): what the small model button opens. The models that are set up, one tap to switch; "Change"
 * gives the other models of the company in use; then the command mode, the tokens (L9) and, for a ChatGPT plan,
 * "Manage usage" (L6). [running]: a turn keeps its model, so nothing here switches it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSheet(contextId: String?, running: Boolean, onAdd: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalPocket.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val used by LiteModel.saved.collectAsStateWithLifecycle()
    val kept by LiteModel.kept.collectAsStateWithLifecycle()
    val mode by ConfigManager.commandModeFlow.collectAsStateWithLifecycle()
    val usage by LiteLink.usage.collectAsStateWithLifecycle()
    // a phone model is set up once its file is here; the page's own list has the same rule
    val phone = remember {
        if (!PhoneModel.available(context)) emptyList() else PhoneModel.fitting(context).filter { PhoneModel.file(context, it).isFile }
            .map { LiteModel.Choice(LiteModel.Kind.PHONE, "", it.name, "") }
    }
    var others by remember { mutableStateOf<List<String>?>(null) }     // "Change": the company's models
    var said by remember { mutableStateOf<String?>(null) }             // or why there are none yet

    fun use(choice: LiteModel.Choice) { if (choice == used || LiteLink.use(choice, contextId)) onDismiss() }
    fun change(choice: LiteModel.Choice) {
        said = "Loading the list..."
        scope.launch {
            runCatching { LiteModel.offered(choice) }
                .onSuccess { others = it; said = if (it.isEmpty()) "The list is empty." else null }
                .onFailure { said = if (it is ChatGpt.Refused) it.message else LiteModel.problem(choice.kind, choice.url, it) }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.cardTop) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Model", color = c.text, style = MaterialTheme.typography.titleLarge)
            (kept.filter { it.kind != LiteModel.Kind.PHONE } + phone).forEach { choice ->
                val current = choice == used
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).heightIn(min = PocketSize.touch).selectable(current, enabled = !running, role = Role.RadioButton) { use(choice) },
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = current, onClick = null)
                        Column {
                            Text(choice.kind.label, color = c.text, style = MaterialTheme.typography.titleSmall)
                            Text(choice.model, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (current && choice.kind != LiteModel.Kind.PHONE && !running) TextButton(onClick = { change(choice) }) { Text("Change") }
                }
                if (current && !running) {
                    said?.let { Text(it, color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 36.dp)) }
                    others?.forEach { name ->
                        Row(Modifier.fillMaxWidth().padding(start = 36.dp).heightIn(min = PocketSize.touch)
                            .clickable { use(choice.copy(model = name)) }, verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = if (name == choice.model) c.accent else c.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (running) Text("A reply is running. You can switch the model when it ends.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
            else TextButton(onClick = { onDismiss(); onAdd() }) { Text("+  Add a model") }
            HorizontalDivider(color = c.edge)
            Text("Commands", color = c.text, style = MaterialTheme.typography.titleSmall)
            when (mode) {
                ConfigManager.CommandMode.FREE -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Warning, contentDescription = null, tint = c.warning, modifier = Modifier.size(18.dp))
                    Text("Unrestricted is on: commands run without asking.", color = c.warning, style = MaterialTheme.typography.bodyMedium)
                }
                ConfigManager.CommandMode.PLAN -> Text("Plan only: the agent says what it would run and runs nothing.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
                ConfigManager.CommandMode.ASK -> Text("Restricted: each command waits for Allow or Deny.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            val tokens = usage?.takeIf { it.chat == contextId }?.line()
            val plan = used?.kind == LiteModel.Kind.CHATGPT
            if (tokens != null || plan) {
                HorizontalDivider(color = c.edge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tokens ?: "Your ChatGPT plan", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    if (plan) TextButton(onClick = { onDismiss(); ChatGpt.open(context, ChatGpt.USAGE) }) { Text("Manage usage") }
                }
            }
        }
    }
}
