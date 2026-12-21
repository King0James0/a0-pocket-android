package io.github.king0james0.a0pocket.ui.chats

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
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
 * What only an A0 Lite chat shows above the composer: "Unrestricted" in amber while it is on (L8), each command that
 * waits for Allow or Deny (L8), and the tokens (L9). While a turn runs it asks once for the notification permission,
 * so the long-task notification (L10, A0LiteService) can show.
 */
@Composable
fun LitePanel(contextId: String, running: Boolean) {
    val c = LocalPocket.current
    val context = LocalContext.current
    val mode by ConfigManager.commandModeFlow.collectAsStateWithLifecycle()
    val asks by LiteLink.asks.collectAsStateWithLifecycle()
    val usage by LiteLink.usage.collectAsStateWithLifecycle()
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(running) {
        if (running && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val open = LiteLink.chat == contextId
    Column(Modifier.fillMaxWidth().padding(horizontal = PocketSize.gutter), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (mode == ConfigManager.CommandMode.FREE) Text("Unrestricted is on: commands run without asking.",
            color = c.warning, style = MaterialTheme.typography.bodyMedium)
        if (open) asks.forEach { AskCard(contextId, it) }
        usage?.takeIf { it.chat == contextId }?.line()?.let {
            Text(it, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        PlanLine()
    }
}

/** L6, OpenAI's UI guidelines: near the composer, the plan in use and a way to its usage limits. */
@Composable
fun PlanLine(modifier: Modifier = Modifier) {
    val model by LiteModel.saved.collectAsStateWithLifecycle()
    val context = LocalContext.current
    if (model?.kind == LiteModel.Kind.CHATGPT) Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("Using ChatGPT plan", color = LocalPocket.current.textSecondary, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { ChatGpt.open(context, ChatGpt.USAGE) }) { Text("Manage usage", style = MaterialTheme.typography.bodySmall) }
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
