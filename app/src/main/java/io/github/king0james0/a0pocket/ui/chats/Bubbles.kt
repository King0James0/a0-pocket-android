package io.github.king0james0.a0pocket.ui.chats

import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.chats.Bubble
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.chats.Queued
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val USER_MAX = 280.dp                     // B5: a user bubble is capped; an A0 reply is full width
private val SOUND = setOf("m4a", "mp3", "ogg", "wav", "aac", "opus")
private val VIDEO = setOf("mp4", "webm", "mkv", "mov", "3gp", "m4v")

@Composable
fun MessageBubble(contextId: String, m: Bubble) {
    val c = LocalPocket.current
    if (m.role == A0Lite.MEMORY || m.role == A0Lite.HELPER) return Text(m.text, style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp))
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
            val context = LocalContext.current
            val lite = ConfigManager.liteMode
            val under = lite && !user                                    // P2: what A0 Lite showed goes under its words
            if (!under) m.attachments.forEach { Attachment(contextId, it, onAccent = user) }
            // B4: Agent Zero's files are on its server; P2, P3: A0 Lite's are on this phone
            val links = remember(m.text, m.final, user) {
                val here = { path: String -> runCatching { ChatsHub.liteFile(context, path) }.getOrNull() }
                when {
                    user -> null
                    !lite -> ServerLinks.find(m.text)
                    else -> ServerLinks.findLocal(m.text, here).let { f ->
                        val shown = m.attachments.map { here(it)?.path ?: it }                // shown and linked: one picture
                        f.copy(pictures = (shown + f.pictures).distinct())
                    }
                }
            }
            if (m.text.isNotEmpty()) {
                val body = @Composable {
                    if (user) Text(m.text, style = MaterialTheme.typography.bodyLarge, color = c.onAccent) else ReplyText(links?.text ?: m.text)
                }
                if (m.final) body() else DisableSelection { body() }      // B13: a growing reply is not selectable
            }
            val copy = @Composable {
                // B12: long-press selects words; this button copies the whole message
                IconButton(onClick = { clipboard.setText(AnnotatedString(m.text)) }, modifier = Modifier.size(PocketSize.touch)) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = if (user) c.onAccent else c.textSecondary)
                }
            }
            val copies = m.final && m.text.isNotEmpty()
            // U2 (James, 2026-12-22): under a reply that ends with a picture of A0 Lite, Copy sits beside its Save
            val beside = copies && lite && links != null && links.pictures.isNotEmpty() && links.files.isEmpty()
            if (m.final && links != null) DisableSelection {               // B4: only a finished reply asks the server
                links.pictures.forEach { ServerPicture(it, beside = if (beside && it == links.pictures.last()) copy else null) }
                links.files.forEach { ServerFileRow(it) }
            }
            if (copies && !beside) DisableSelection { copy() }
        }
    }
}

@Composable
private fun Attachment(contextId: String, name: String, onAccent: Boolean) {
    val ext = name.substringAfterLast('.', "").lowercase()
    when {
        ServerLinks.isPicture(name) -> if (ConfigManager.liteMode) ServerPicture(name, onAccent) else Picture(contextId, name)
        ext in SOUND -> Sound(contextId, name, onAccent)
        ext in VIDEO -> Video(contextId, name)
        else -> FileChip(contextId, name, onAccent)
    }
}

@Composable
private fun Picture(contextId: String, name: String) {
    val context = LocalContext.current
    var bitmap by remember(name) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(name) { bitmap = runCatching { decodePicture(context, ChatsHub.fetch(context, contextId, name)) }.getOrNull() }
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

/** How far a download is: bytes so far and the file's size (-1 when the server did not say). */
private data class Loading(val got: Long, val total: Long)

/**
 * A voice note or a video opens the full-screen player. The file downloads on the first tap only (James,
 * 2026-12-04), and [content] gets the download's progress to show; a second tap while it runs does nothing.
 */
@Composable
private fun Played(contextId: String, name: String, onOpen: @Composable (Uri, () -> Unit) -> Unit,
                   content: @Composable (tap: () -> Unit, loading: Loading?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var media by remember(name) { mutableStateOf<Uri?>(null) }
    var loading by remember(name) { mutableStateOf<Loading?>(null) }
    content({
        val own = ChatsHub.localCopy(context, contextId, name)          // a file this phone sent: no download
        if (own != null) media = own
        else if (loading == null) scope.launch {
            loading = Loading(0, -1)
            runCatching { ChatsHub.fetch(context, contextId, name) { got, total -> loading = Loading(got, total) } }
                .onSuccess { media = Uri.fromFile(it) }
                .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }   // B17
            loading = null
        }
    }, loading)
    media?.let { m -> onOpen(m) { media = null } }
}

@Composable
private fun Progress(loading: Loading, color: Color, modifier: Modifier = Modifier) =
    Progress(loading.got, loading.total, "Downloading", color, modifier)

/** A bar and "Downloading 12 of 282 MB" (or "Sending video.mp4: ...") while a file moves. */
@Composable
internal fun Progress(got: Long, total: Long, verb: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val track = color.copy(alpha = 0.3f)
        if (total > 0) LinearProgressIndicator(progress = { got.toFloat() / total },
            modifier = Modifier.fillMaxWidth(), color = color, trackColor = track)
        else LinearProgressIndicator(Modifier.fillMaxWidth(), color = color, trackColor = track)
        val mb = { b: Long -> if (b < 10L * 1024 * 1024) "%.1f".format(b / 1048576.0) else (b / 1048576).toString() }
        Text(if (total > 0) "$verb ${mb(got)} of ${mb(total)} MB" else "$verb ${mb(got)} MB",
            style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

@Composable
private fun Sound(contextId: String, name: String, onAccent: Boolean) {
    val c = LocalPocket.current
    val tint = if (onAccent) c.onAccent else c.text
    Played(contextId, name, onOpen = { f, close -> PlayerViewer(f, sound = true, onClose = close) }) { tap, loading ->
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = tap, modifier = Modifier.size(PocketSize.touch)) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = "Play the voice note", tint = if (onAccent) c.onAccent else c.accent)
                }
                Text("Voice note", style = MaterialTheme.typography.labelMedium, color = tint)
            }
            loading?.let { Progress(it, tint, Modifier.widthIn(max = 220.dp).padding(start = 12.dp, bottom = 4.dp)) }
        }
    }
}

/**
 * A video: its first frame ([ChatsHub.still], a few MB of the file at most) under a play sign, or a video sign
 * and the file's name when no frame can be made. The video downloads only on Play, with a progress bar.
 */
@Composable
private fun Video(contextId: String, name: String) {
    val context = LocalContext.current
    var still by remember(name) { mutableStateOf<File?>(null) }
    LaunchedEffect(name) { still = ChatsHub.still(context, contextId, name) }
    Played(contextId, name, onOpen = { f, close -> PlayerViewer(f, sound = false, onClose = close) }) { tap, loading ->
        Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(PocketSize.control))
            .background(Color.Black).clickable(onClick = tap), contentAlignment = Alignment.Center) {
            val s = still
            if (s != null) AsyncImage(model = s, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Column(Modifier.align(Alignment.TopStart).padding(12.dp), horizontalAlignment = Alignment.Start) {
                Icon(Icons.Outlined.Videocam, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
                Text(shownName(name), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
            }
            Icon(Icons.Outlined.PlayCircle, contentDescription = "Play the video", tint = Color.White, modifier = Modifier.size(56.dp))
            loading?.let {
                Progress(it, Color.White, Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 8.dp))
            }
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
        Text(shownName(name), style = MaterialTheme.typography.labelMedium, color = if (onAccent) c.onAccent else c.text)
    }
}

/** The server puts a mark and "_" before an attachment's name; A0 Lite's attachments are paths in its work folder. */
private fun shownName(name: String) = if (ConfigManager.liteMode) ServerLinks.name(name) else name.substringAfter('_')

/**
 * B4: an `img://` picture Agent Zero names in a reply, through `files_get`; a refusal shows the route's sentence. P2: a
 * picture of an A0 Lite chat, from the phone's own file ([onAccent]: the user's own, in the user's bubble).
 */
@Composable
private fun ServerPicture(path: String, onAccent: Boolean = false, beside: (@Composable () -> Unit)? = null) {
    val c = LocalPocket.current
    val context = LocalContext.current
    var bitmap by remember(path) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var failed by remember(path) { mutableStateOf<String?>(null) }
    LaunchedEffect(path) {
        runCatching { decodePicture(context, ChatsHub.fetchServerFile(context, path)) }
            .onSuccess { bitmap = it }.onFailure { failed = it.message ?: "This picture cannot be shown." }
    }
    var open by remember { mutableStateOf(false) }
    val b = bitmap
    when {
        b != null -> {
            Image(b.asImageBitmap(), contentDescription = "Picture ${ServerLinks.name(path)}. Tap to open it full screen",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clip(RoundedCornerShape(PocketSize.control)).clickable { open = true })
            if (open) PictureViewer(b) { open = false }
        }
        failed != null -> Text("${ServerLinks.name(path)}: $failed", style = MaterialTheme.typography.labelMedium, color = if (onAccent) c.onAccent else c.textSecondary)
        // as big as the picture can get: one that grew after the list had scrolled hid the reply under it
        else -> Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(PocketSize.control)).background(c.fill))
    }
    val save = b != null && ConfigManager.liteMode && !onAccent
    if (save || beside != null) Row(verticalAlignment = Alignment.CenterVertically) {
        if (save) SaveButton(path)
        beside?.invoke()
    }
}

/**
 * B4: a file Agent Zero names in a reply (`file://` or a bare path): its name and size; a tap downloads it through
 * `files_get` with progress and opens it in the phone's app. A path the route refuses shows the route's sentence.
 */
@Composable
private fun ServerFileRow(path: String) {
    val c = LocalPocket.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var size by remember(path) { mutableStateOf<Long?>(null) }
    var failed by remember(path) { mutableStateOf<String?>(null) }
    var loading by remember(path) { mutableStateOf<Loading?>(null) }
    LaunchedEffect(path) {
        ChatsHub.serverFileSize(context, path).onSuccess { size = it }.onFailure { failed = it.message }
    }
    val mb = { b: Long -> if (b < 1024 * 1024) "${(b + 1023) / 1024} KB" else "%.1f MB".format(b / 1048576.0) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(PocketSize.control)).background(c.fill)
            .clickable(onClickLabel = if (ConfigManager.liteMode) "Open" else "Download and open") {
                if (loading == null) scope.launch {
                    loading = Loading(0, size ?: -1)
                    runCatching { ChatsHub.fetchServerFile(context, path) { got, total -> loading = Loading(got, total) } }
                        .onSuccess { failed = null; size = it.length(); ChatsHub.open(context, it) }
                        .onFailure { failed = it.message ?: "This file cannot be downloaded." }
                    loading = null
                }
            }
            .heightIn(min = PocketSize.touch).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Description, contentDescription = null, tint = c.accent)
            Text(ServerLinks.name(path), style = MaterialTheme.typography.labelMedium, color = c.text, modifier = Modifier.weight(1f))
            size?.takeIf { it >= 0 }?.let { Text(mb(it), style = MaterialTheme.typography.labelSmall, color = c.textSecondary) }
            if (ConfigManager.liteMode && size != null) SaveButton(path)
        }
        loading?.let { Progress(it, c.accent) }
        failed?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = c.danger) }
    }
}

/** P3: A0 Lite's files are in the app's own folder, where no other app sees them; "Save" puts a copy where the user says. */
@Composable
private fun SaveButton(path: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = ServerLinks.name(path)
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { to ->
        if (to != null) scope.launch {
            val said = runCatching {
                withContext(Dispatchers.IO) {
                    ChatsHub.liteFile(context, path).inputStream().use { from -> context.contentResolver.openOutputStream(to)!!.use { from.copyTo(it) } }
                }
            }.fold({ "Saved $name." }, { (it as? PocketApiException)?.message ?: "This file cannot be saved." })
            Toast.makeText(context, said, Toast.LENGTH_LONG).show()
        }
    }
    TextButton(onClick = { save.launch(name) }, modifier = Modifier.semantics { contentDescription = "Save $name" }) {
        Text("Save", style = MaterialTheme.typography.labelMedium, color = LocalPocket.current.accent)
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
        // one step a second: Material's moving line is drawn for every frame, 39 % of a core against 15 % with a reply that grows (measured 2026-12-24)
        if (!paused) Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(CircleShape).background(c.fill)) {
            repeat(5) { Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (seconds % 5 == it.toLong()) c.accent else c.fill)) }
        }
    }
}
