package io.github.king0james0.a0pocket.ui.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.king0james0.a0pocket.lite.LiteModel
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.king0james0.a0pocket.BuildConfig
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.config.ConfigManager.CommandMode
import io.github.king0james0.a0pocket.config.ConfigManager.ThemeMode
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.lock.AppLock
import io.github.king0james0.a0pocket.ui.notifications.BellAction
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import io.github.king0james0.a0pocket.ui.terminal.TargetCard
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors

/**
 * Settings (A9): the server, the look, the sound and the terminal's server. No setting here needs the
 * server, and no value can hide this screen: the drawer always opens it.
 */
@Composable
fun SettingsScreen(onMenu: () -> Unit, onForgotten: () -> Unit, onAbout: () -> Unit, onModel: () -> Unit, onMemory: () -> Unit,
                   onSetup: (lite: Boolean) -> Unit = {}, onSwitched: () -> Unit = {}, viewModel: SettingsViewModel = viewModel()) {
    LaunchedEffect(Unit) { viewModel.refresh() }
    var paired by remember { mutableStateOf(viewModel.address().isNotBlank()) }
    A0PocketScaffold(title = "Settings", onMenu = onMenu, actions = { BellAction() }) { pad ->
        Column(
            modifier = Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PathCard(paired, onSetup, onSwitched)
            if (paired) ServerCard(viewModel) { if (ConfigManager.isConfigured()) paired = false else onForgotten() }
            PocketCard(modifier = Modifier.fillMaxWidth()) {
                val model by LiteModel.saved.collectAsStateWithLifecycle()
                Title("Model for A0 Lite", model?.let { "In use: ${it.kind.label}, ${it.model}." } ?: "No model is set. A0 Lite on this phone needs one.")
                PocketButton(text = "Set up the model", onClick = onModel, quiet = true, modifier = Modifier.fillMaxWidth())
            }
            PocketCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onMemory)) {     // K2
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Title("Memory", "What A0 Lite remembers about you.") }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = A0PocketColors.TextSecondary)
                }
            }
            CommandsCard()
            LockCard()
            LookCard()
            AlertsCard()
            TargetCard(viewModel::saveTarget)
            PocketCard(modifier = Modifier.fillMaxWidth()) {
                Title("About", "The app's version, its credit to Agent Zero, and the licences of its libraries.")
                PocketButton(text = "About A0 Pocket", onClick = onAbout, quiet = true, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Title(text: String, hint: String) {
    Text(text, color = A0PocketColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Text(hint, color = A0PocketColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun Line(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, color = A0PocketColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = A0PocketColors.TextPrimary, fontSize = 13.sp)
    }
}

/** L12: the path in use, and the other one: switch to it when it is set up, else set it up (each keeps its own data). */
@Composable
private fun PathCard(paired: Boolean, onSetup: (lite: Boolean) -> Unit, onSwitched: () -> Unit) {
    val model by LiteModel.saved.collectAsStateWithLifecycle()
    val lite = ConfigManager.liteMode
    val other = if (lite) FirstStartText.SERVER else FirstStartText.LITE
    val ready = if (lite) paired else model != null
    PocketCard(modifier = Modifier.fillMaxWidth()) {
        Title("How you use A0 Pocket", "In use: ${if (lite) FirstStartText.LITE else FirstStartText.SERVER}.")
        Line("App", BuildConfig.VERSION_NAME)
        Spacer(Modifier.size(8.dp))
        PocketButton(text = if (ready) "Switch to $other" else "Set up $other", quiet = true, modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (!ready) onSetup(!lite)
                else { ConfigManager.liteMode = !lite; ConfigManager.activeChatContext = ""; onSwitched() }
            })
    }
}

/** L7: "Lock the app". A phone with no screen lock cannot turn it on, and is told the fix. */
@Composable
private fun LockCard() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(ConfigManager.lockApp) }
    var noLock by remember { mutableStateOf(false) }
    PocketCard(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Title("Lock the app", "Ask for the phone's PIN, face or fingerprint when the app starts and after 5 minutes away.")
            }
            Switch(checked = on, modifier = Modifier.semantics { contentDescription = "Lock the app" }, onCheckedChange = {
                noLock = it && !AppLock.canLock(context)
                if (!noLock) { ConfigManager.lockApp = it; on = it }
            })
        }
        if (noLock) Text(AppLock.NO_LOCK, color = A0PocketColors.Error, fontSize = 12.sp)
    }
}

@Composable
private fun ServerCard(viewModel: SettingsViewModel, onForgotten: () -> Unit) {
    val context = LocalContext.current
    val line by viewModel.line.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val sessionError by viewModel.sessionError.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    PocketCard(modifier = Modifier.fillMaxWidth()) {
        Title("Server", "The Agent Zero server this phone is paired with.")
        Line("Address", viewModel.address().ifBlank { "—" })
        Line("State", SettingsText.line(line))
        Line("This phone", session?.name ?: "—")
        Line("Plugin", session?.plugin ?: "—")
        Line("Contract", session?.contract ?: "—")
        Line("Agent Zero", session?.agentZero ?: "—")
        sessionError?.let { Text(it, color = A0PocketColors.Error, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.size(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PocketButton(text = "Refresh", onClick = { viewModel.refresh() }, quiet = true, modifier = Modifier.weight(1f))
            PocketButton(text = "Disconnect", onClick = { confirm = true }, quiet = true, modifier = Modifier.weight(1f))
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Disconnect?") },
            text = { Text("The phone removes its key for this server. To use it again, pair again with a new code from Agent Zero.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    viewModel.forget { agreed ->
                        SettingsText.forgotten(agreed)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                        onForgotten()
                    }
                }) { Text("Disconnect", color = A0PocketColors.Error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun LookCard() {
    val mode by ConfigManager.themeModeFlow.collectAsStateWithLifecycle()
    PocketCard(modifier = Modifier.fillMaxWidth()) {
        Title("Look", "Light or dark. “As the phone” follows the phone's own setting.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m ->
                FilterChip(selected = mode == m, onClick = { ConfigManager.themeMode = m }, label = { Text(SettingsText.mode(m)) })
            }
        }
    }
}

/** L8 (D-11, O3; the names are James's, 2026-12-20): what A0 Lite on the phone does before a command. "Unrestricted" only through a warning box. */
@Composable
private fun CommandsCard() {
    val mode by ConfigManager.commandModeFlow.collectAsStateWithLifecycle()
    var warn by remember { mutableStateOf(false) }
    PocketCard(modifier = Modifier.fillMaxWidth()) {
        Title("Commands on the phone", "For A0 Lite on this phone. Restricted: each command waits for Allow or Deny. " +
            "Plan only: the agent says what it would run and runs nothing. Unrestricted: no questions.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {     // "Unrestricted" broke in two in a Row
            CommandMode.entries.forEach { m ->
                FilterChip(selected = mode == m, label = { Text(m.label, maxLines = 1, softWrap = false) },
                    onClick = { if (m == CommandMode.FREE && mode != m) warn = true else ConfigManager.commandMode = m })
            }
        }
        if (mode == CommandMode.FREE) Text("Unrestricted is on.", color = A0PocketColors.Warning, fontSize = 13.sp,
            modifier = Modifier.padding(top = 4.dp))
    }
    if (warn) {
        AlertDialog(
            onDismissRequest = { warn = false },
            title = { Text("Unrestricted?") },
            text = { Text(FirstStartText.UNRESTRICTED) },                      // James's text (DRAFT 2, 2026-12-20)
            confirmButton = {
                TextButton(onClick = { warn = false; ConfigManager.commandMode = CommandMode.FREE }) {
                    Text("Turn on", color = A0PocketColors.Warning)
                }
            },
            dismissButton = { TextButton(onClick = { warn = false }) { Text("Cancel") } }
        )
    }
}

/** B4: the sound for a new what-is-new item (James's O3: the phone's own sound, ON by default). */
@Composable
private fun AlertsCard() {
    val sound by ConfigManager.newItemSoundFlow.collectAsStateWithLifecycle()
    PocketCard(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Title("Sound for new items", "While the app is open, a new alert or task result plays the phone's " +
                    "notification sound. Silent mode keeps it quiet.")
            }
            Switch(checked = sound, onCheckedChange = { ConfigManager.newItemSound = it },
                modifier = Modifier.semantics { contentDescription = "Sound for new items" })
        }
    }
}
