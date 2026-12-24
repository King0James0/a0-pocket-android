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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import androidx.compose.ui.Alignment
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
    val waits by LiteLink.waits.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(horizontal = PocketSize.gutter), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        waits[contextId]?.let { Text(it, color = LocalPocket.current.textSecondary, style = MaterialTheme.typography.bodyMedium) }     // M1
        asks.filter { it.chat == contextId }.forEach { AskCard(contextId, it) }
    }
}

/**
 * U1 (James, 2026-12-22: three lines above the message box "consume too much chat space"): one button between the
 * microphone and Send with the model in use, and a warning sign while Unrestricted is on (L8). A tap opens [ModelSheet]
 * with the rest (OpenAI's UI guidelines: "Using ChatGPT plan" near the composer, with "Manage usage"). [small]: a turn
 * runs, so only the signs, beside "Send now" and "Send next". [onModel] opens the page that sets up a model.
 */
@Composable
fun LiteButton(contextId: String?, small: Boolean, onModel: () -> Unit) {
    val c = LocalPocket.current
    val keyboard = LocalSoftwareKeyboardController.current
    val mode by ConfigManager.commandModeFlow.collectAsStateWithLifecycle()
    val model by LiteModel.saved.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val free = mode == ConfigManager.CommandMode.FREE
    val name = if (model?.kind == LiteModel.Kind.CHATGPT) "Using ChatGPT plan" else model?.kind?.label ?: "No model"
    Box {
        Box(Modifier.heightIn(min = PocketSize.touch).clip(CircleShape).clickable(onClickLabel = "Choose the model") { keyboard?.hide(); open = true }
            .semantics { if (small) contentDescription = name }, contentAlignment = Alignment.Center) {
            Row(Modifier.clip(CircleShape).background(c.fill).padding(horizontal = if (small) 6.dp else 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (free) Icon(Icons.Outlined.Warning, contentDescription = "Unrestricted is on", tint = c.warning, modifier = Modifier.size(18.dp))
                if (!small) Text(name, color = c.text, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (!small || !free) Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        if (open) ModelSheet(contextId, running = small, onAdd = onModel, onDismiss = { open = false })
    }
}

@Composable
private fun AskCard(contextId: String, ask: LiteAsk) {
    val c = LocalPocket.current
    val scope = rememberCoroutineScope()
    fun answer(allow: Boolean) = scope.launch {
        runCatching { withContext(Dispatchers.IO) { LiteLink.answer(ask, allow) } }
            .onFailure { ChatsHub.store.note(contextId, it.message ?: "A0 Lite is not running.") }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(PocketSize.card)).background(c.cardTop)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val picture = ask.bill.isNotEmpty()                                  // G2: it costs money, so the question says who bills it
        Text(if (picture) "Make this picture? ${ask.bill} bills it." else "A0 Lite wants to run this command:", color = c.text, style = MaterialTheme.typography.bodyMedium)
        Text(if (picture) ask.command else "$ ${ask.command}", color = c.text, modifier = Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodySmall.let { if (picture) it else it.copy(fontFamily = FontFamily.Monospace) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PocketButton(if (picture) "No" else "Deny", { answer(false) }, Modifier.weight(1f), quiet = true)
            PocketButton(if (picture) "Make it" else "Allow", { answer(true) }, Modifier.weight(1f))
        }
        if (picture) PocketButton("Always allow", {
            LiteModel.savePictures(LiteModel.pictures.value.copy(always = LiteModel.PAINTERS.find { it.company == ask.bill }))
            answer(true)
        }, Modifier.fillMaxWidth(), quiet = true)
    }
}
