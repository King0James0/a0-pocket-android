package io.github.king0james0.a0pocket.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import io.github.king0james0.a0pocket.BuildConfig
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.config.ConfigManager.ThemeMode
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.notifications.BellAction
import io.github.king0james0.a0pocket.ui.terminal.TargetCard
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import java.io.File

/**
 * Settings (A9): the server, the look, the terminal's server and the profile. No setting here needs the
 * server, and no value can hide this screen: the drawer always opens it.
 */
@Composable
fun SettingsScreen(onMenu: () -> Unit, onForgotten: () -> Unit, onAbout: () -> Unit, viewModel: SettingsViewModel = viewModel()) {
    LaunchedEffect(Unit) { viewModel.refresh() }
    A0PocketScaffold(title = "Settings", onMenu = onMenu, actions = { BellAction() }) { pad ->
        Column(
            modifier = Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ServerCard(viewModel, onForgotten)
            LookCard()
            AlertsCard()
            TargetCard(viewModel::saveTarget)
            ProfileCard()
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
        Line("App", BuildConfig.VERSION_NAME)
        Line("Plugin", session?.plugin ?: "—")
        Line("Contract", session?.contract ?: "—")
        Line("Agent Zero", session?.agentZero ?: "—")
        sessionError?.let { Text(it, color = A0PocketColors.Error, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.size(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PocketButton(text = "Read again", onClick = { viewModel.refresh() }, quiet = true, modifier = Modifier.weight(1f))
            PocketButton(text = "Forget this server", onClick = { confirm = true }, quiet = true, modifier = Modifier.weight(1f))
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Forget this server?") },
            text = { Text("The phone removes its key for this server. To use it again, pair again with a new code from Agent Zero.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    viewModel.forget { agreed ->
                        SettingsText.forgotten(agreed)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                        onForgotten()
                    }
                }) { Text("Forget", color = A0PocketColors.Error) }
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

/** The old Status screen's profile card (your photo and name in the chat), unchanged in what it does. */
@Composable
private fun ProfileCard() {
    val context = LocalContext.current
    val avatarPath by ConfigManager.userAvatarPathFlow.collectAsStateWithLifecycle()
    val displayName by ConfigManager.displayNameFlow.collectAsStateWithLifecycle()
    val letter = displayName?.takeIf { it.isNotBlank() }?.trim()?.first()?.uppercase() ?: "Y"
    var revision by remember { mutableStateOf(0) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val saved = runCatching {
                val out = File(File(context.filesDir, "profile").apply { mkdirs() }, "avatar.jpg")
                context.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
                out.absolutePath
            }.getOrNull()
            if (saved != null) { ConfigManager.userAvatarPath = saved; revision += 1 }
        }
    }
    PocketCard(modifier = Modifier.fillMaxWidth()) {
        Title("You", "Your photo in the chat. It stays on this phone.")
        Row(
            modifier = Modifier.fillMaxWidth().clickable {
                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(A0PocketColors.SurfaceVariant), contentAlignment = Alignment.Center) {
                val path = avatarPath
                if (path != null) {
                    val file = remember(path, revision) { File(path) }
                    AsyncImage(model = file, contentDescription = "Your photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Text(letter, color = A0PocketColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.size(12.dp))
            Text(if (avatarPath != null) "Tap to change the photo" else "Tap to set a photo", color = A0PocketColors.TextSecondary, fontSize = 13.sp)
        }
    }
}
