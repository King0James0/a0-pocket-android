package io.github.king0james0.a0pocket.ui.chats

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.king0james0.a0pocket.chats.Bubble
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.chats.Queued
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private val USER_MAX = 280.dp                     // B5: a user bubble is capped; an A0 reply is full width
private val PICTURE = setOf("jpg", "jpeg", "png", "webp", "gif", "heic")
private val SOUND = setOf("m4a", "mp3", "ogg", "wav", "aac", "opus")
private val VIDEO = setOf("mp4", "webm", "mkv", "mov", "3gp", "m4v")

@Composable
fun MessageBubble(contextId: String, m: Bubble) {
    val c = LocalPocket.current
    val user = m.role == "user"
    val clipboard = LocalClipboardManager.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Column(
            (if (user) Modifier.widthIn(max = USER_MAX) else Modifier.fillMaxWidth())
                .clip(RoundedCornerShape(PocketSize.card))
                .background(if (user) c.accent else c.cardTop)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            m.attachments.forEach { Attachment(contextId, it, onAccent = user) }
            if (m.text.isNotEmpty()) {
                val body = @Composable {
                    if (user) Text(m.text, style = MaterialTheme.typography.bodyLarge, color = c.onAccent) else ReplyText(m.text)
                }
                if (m.final) body() else DisableSelection { body() }      // B13: a growing reply is not selectable
            }
            if (m.final && m.text.isNotEmpty()) DisableSelection {
                // B12: long-press selects words; this button copies the whole message
                IconButton(onClick = { clipboard.setText(AnnotatedString(m.text)) }, modifier = Modifier.size(PocketSize.touch)) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = if (user) c.onAccent else c.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun Attachment(contextId: String, name: String, onAccent: Boolean) {
    val ext = name.substringAfterLast('.', "").lowercase()
    when (ext) {
        in PICTURE -> Picture(contextId, name)
        in SOUND -> Sound(contextId, name, onAccent)
        in VIDEO -> Video(contextId, name)
        else -> FileChip(contextId, name, onAccent)
    }
}

@Composable
private fun Picture(contextId: String, name: String) {
    val context = LocalContext.current
    var bitmap by remember(name) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(name) {
        bitmap = runCatching { ChatsHub.fetch(context, contextId, name) }.getOrNull()
            ?.let { f -> BitmapFactory.decodeFile(f.path) }
    }
    var open by remember { mutableStateOf(false) }
    val b = bitmap
    if (b == null) {
        Box(Modifier.size(160.dp).clip(RoundedCornerShape(PocketSize.control)).background(LocalPocket.current.fill))
    } else {
        Image(b.asImageBitmap(), contentDescription = "Picture. Tap to open it full screen", contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clip(RoundedCornerShape(PocketSize.control))
                .clickable { open = true })
        if (open) PictureViewer(b) { open = false }
    }
}

/** A voice note or a video opens the full-screen player; the file is fetched on the first tap. */
@Composable
private fun Played(contextId: String, name: String, onOpen: @Composable (File, () -> Unit) -> Unit,
                   content: @Composable (tap: () -> Unit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember(name) { mutableStateOf<File?>(null) }
    content {
        scope.launch {
            runCatching { ChatsHub.fetch(context, contextId, name) }
                .onSuccess { file = it }
                .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }   // B17
        }
    }
    file?.let { f -> onOpen(f) { file = null } }
}

@Composable
private fun Sound(contextId: String, name: String, onAccent: Boolean) {
    val c = LocalPocket.current
    Played(contextId, name, onOpen = { f, close -> PlayerViewer(f, sound = true, onClose = close) }) { tap ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = tap, modifier = Modifier.size(PocketSize.touch)) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = "Play the voice note", tint = if (onAccent) c.onAccent else c.accent)
            }
            Text("Voice note", style = MaterialTheme.typography.labelMedium, color = if (onAccent) c.onAccent else c.text)
        }
    }
}

/** A video: its first frame (Coil's VideoFrameDecoder, A0PocketApplication) under a play sign. */
@Composable
private fun Video(contextId: String, name: String) {
    val context = LocalContext.current
    var still by remember(name) { mutableStateOf<File?>(null) }
    LaunchedEffect(name) { still = runCatching { ChatsHub.fetch(context, contextId, name) }.getOrNull() }
    Played(contextId, name, onOpen = { f, close -> PlayerViewer(f, sound = false, onClose = close) }) { tap ->
        Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(PocketSize.control))
            .background(Color.Black).clickable(onClick = tap), contentAlignment = Alignment.Center) {
            still?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Icon(Icons.Outlined.PlayCircle, contentDescription = "Play the video", tint = Color.White, modifier = Modifier.size(56.dp))
        }
    }
}

@Composable
private fun FileChip(contextId: String, name: String, onAccent: Boolean) {
    val c = LocalPocket.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(
        Modifier.clip(RoundedCornerShape(PocketSize.control)).background(if (onAccent) c.onAccent.copy(alpha = 0.15f) else c.fill)
            .clickable {
                scope.launch {
                    runCatching { ChatsHub.fetch(context, contextId, name) }
                        .onSuccess { ChatsHub.open(context, it) }
                        .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }   // B17
                }
            }
            .heightIn(min = PocketSize.touch).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.Description, contentDescription = null, tint = if (onAccent) c.onAccent else c.accent)
        Text(name.substringAfter('_'), style = MaterialTheme.typography.labelMedium, color = if (onAccent) c.onAccent else c.text)
    }
}

@Composable
fun QueuedBubble(q: Queued, paused: Boolean, onRemove: () -> Unit) {
    val c = LocalPocket.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Row(
            Modifier.widthIn(max = USER_MAX).clip(RoundedCornerShape(PocketSize.card)).background(c.fill)
                .padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f, fill = false)) {
                Text(if (paused) "Paused. Sends when you tap Go on." else "Waiting to send", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                Text(q.text, style = MaterialTheme.typography.bodyLarge, color = c.text)
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(PocketSize.touch)) {
                Icon(Icons.Outlined.Close, contentDescription = "Do not send", tint = c.textSecondary)
            }
        }
    }
}

/** The working card (item A4, enhancement 3): the steps, the time it has worked, a progress line. */
@Composable
fun WorkingRow(headings: List<String>, paused: Boolean) {
    val c = LocalPocket.current
    var seconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(paused) {
        while (!paused) {
            delay(1000)
            seconds++
        }
    }
    PocketCard(Modifier.fillMaxWidth()) {
        Text(if (paused) "Paused" else "Working  ${seconds / 60}:${"%02d".format(seconds % 60)}",
            style = MaterialTheme.typography.titleMedium, color = c.text)
        headings.takeLast(5).forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
        }
        if (!paused) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = c.accent, trackColor = c.fill)
    }
}
