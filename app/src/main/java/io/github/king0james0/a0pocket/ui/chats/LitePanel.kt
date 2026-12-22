package io.github.king0james0.a0pocket.ui.chats

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import io.github.king0james0.a0pocket.lite.ChatGpt
import io.github.king0james0.a0pocket.lite.LiteAsk
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What only an A0 Lite chat shows above the composer: each command that waits for Allow or Deny (L8). While a turn runs
 * it asks once for the notification permission, so the long-task notification (L10, A0LiteService) can show.
 */
@Composable
fun LitePanel(contextId: String, running: Boolean) {
    val context = LocalContext.current
    val asks by LiteLink.asks.collectAsStateWithLifecycle()
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(running) {
        if (running && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    if (LiteLink.chat == contextId) Column(Modifier.fillMaxWidth().padding(horizontal = PocketSize.gutter), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        asks.forEach { AskCard(contextId, it) }
    }
}

/**
 * U1 (James, 2026-12-22: three lines above the message box "consume too much chat space"): one button between the
 * microphone and Send with the model in use, and a warning sign while Unrestricted is on (L8). A tap opens the rest: that
 * mode in words, the tokens (L9) and, for a ChatGPT plan, "Manage usage" (L6, OpenAI's UI guidelines: "Using ChatGPT
 * plan" near the composer, with that link). [small]: only the signs, beside "Send now" and "Send next".
 */
@Composable
fun LiteButton(contextId: String?, small: Boolean) {
    val c = LocalPocket.current
    val context = LocalContext.current
    val mode by ConfigManager.commandModeFlow.collectAsStateWithLifecycle()
    val usage by LiteLink.usage.collectAsStateWithLifecycle()
    val model by LiteModel.saved.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val free = mode == ConfigManager.CommandMode.FREE
    val plan = model?.kind == LiteModel.Kind.CHATGPT
    val name = if (plan) "Using ChatGPT plan" else model?.kind?.label ?: "No model"
    Box {
        Box(Modifier.heightIn(min = PocketSize.touch).clip(CircleShape).clickable(onClickLabel = "Show the details") { open = true }
            .semantics { if (small) contentDescription = name }, contentAlignment = Alignment.Center) {
            Row(Modifier.clip(CircleShape).background(c.fill).padding(horizontal = if (small) 6.dp else 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (free) Icon(Icons.Outlined.Warning, contentDescription = "Unrestricted is on", tint = c.warning, modifier = Modifier.size(18.dp))
                if (!small) Text(name, color = c.text, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (!small || !free) Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (free) Text("Unrestricted is on: commands run without asking.", color = c.warning, style = MaterialTheme.typography.bodyMedium)
                usage?.takeIf { it.chat == contextId }?.line()?.let { Text(it, color = c.textSecondary, style = MaterialTheme.typography.bodySmall) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = c.text, style = MaterialTheme.typography.bodyMedium)
                    if (plan) TextButton(onClick = { open = false; ChatGpt.open(context, ChatGpt.USAGE) }) { Text("Manage usage") }
                }
            }
        }
    }
}

@Composable
private fun AskCard(contextId: String, ask: LiteAsk) {
    val c = LocalPocket.current
    val scope = rememberCoroutineScope()
    fun answer(allow: Boolean) = scope.launch {
        runCatching { withContext(Dispatchers.IO) { LiteLink.answer(ask.id, allow) } }
            .onFailure { ChatsHub.store.note(contextId, it.message ?: "A0 Lite is not running.") }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(PocketSize.card)).background(c.cardTop)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("A0 Lite wants to run this command:", color = c.text, style = MaterialTheme.typography.bodyMedium)
        Text("$ ${ask.command}", color = c.text, modifier = Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PocketButton("Deny", { answer(false) }, Modifier.weight(1f), quiet = true)
            PocketButton("Allow", { answer(true) }, Modifier.weight(1f))
        }
    }
}
