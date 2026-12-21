package io.github.king0james0.a0pocket.ui.chats

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.king0james0.a0pocket.chat.VoiceNote
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.chats.Picked
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import kotlinx.coroutines.launch

/** Returns true when the message left (or is queued); false puts the text back and keeps the files in the box. */
typealias SendAction = suspend (text: String, files: List<Picked>, context: Context) -> Boolean

/**
 * The composer. The draft is kept PER CHAT in ConfigManager on every change (B18: it survives a rotation,
 * leaving the app, the app being killed and a chat switch). While the agent works the user picks:
 * "Send next" (the next turn, the app's queue) or "Send now" (joins the running turn: chat_intervene). The
 * labels were "Queue" and "Steer" until James said "steer" did not make sense (2026-12-04, his pick A).
 * The screen around it applies the keyboard inset ONCE (B6: MainScaffold's imePadding).
 */
@Composable
fun Composer(contextId: String?, running: Boolean, paused: Boolean, onSend: SendAction, onSteer: SendAction?,
             uploading: ChatsHub.Upload? = null, files: Boolean = true) {
    val c = LocalPocket.current
    val context = LocalContext.current
    val key = contextId.orEmpty()
    var text by rememberSaveable(key) { mutableStateOf(ConfigManager.getDraft(key)) }
    val takesFiles = files
    val files = remember(key) { mutableStateListOf<Picked>() }
    val scope = rememberCoroutineScope()
    // B6: the recording runs in VoiceService, so it goes on with the app minimized or the screen locked
    val recording = VoiceNote.now.collectAsState().value != null
    val done = VoiceNote.done.collectAsState().value[key]

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        files += uris.map { picked(context, it) }                   // James 2026-12-04: more than one file at a time
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        files += uris.map { picked(context, it) }                   // N5: "Photos", the phone's photo picker
    }
    LaunchedEffect(key, done) {                                       // a finished note joins its own chat's files
        files += VoiceNote.take(key).map { Picked(Uri.fromFile(it), it.name, "audio/mp4") }
    }
    // the notification permission is asked with the microphone: without it the Stop button shows nowhere
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) VoiceNote.start(context, key)
    }
    // A video (James, 2026-12-04): the app's own recorder (CameraRecorder) writes it into the app's cache
    var filming by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        filming = granted[Manifest.permission.CAMERA] == true             // the microphone is optional: no sound then
    }
    if (filming) CameraRecorder(
        onDone = { f -> filming = false; files += Picked(Uri.fromFile(f), f.name, "video/mp4") },
        onClose = { filming = false },
    )
    // N5 (James, 2026-12-04): take a photo without leaving the chat; the same screen in photo mode
    var shooting by remember { mutableStateOf(false) }
    val still = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> shooting = granted }
    if (shooting) CameraRecorder(
        onDone = { f -> shooting = false; files += Picked(Uri.fromFile(f), f.name, "image/jpeg") },
        onClose = { shooting = false },
        photo = true,
    )

    fun edit(v: String) {
        text = v
        if (v.isEmpty()) ConfigManager.clearDraft(key) else ConfigManager.setDraft(key, v)
    }

    fun take(action: SendAction) {
        if (text.isBlank() && files.isEmpty() || uploading != null) return     // one send at a time (ChatsHub.sendOnce)
        val sent = text.trim()
        val with = files.toList()
        edit("")                                     // R9: the text leaves the box at once; a failed send puts it back
        scope.launch {
            if (action(sent, with, context)) files.removeAll(with)
            else if (text.isEmpty()) edit(sent)
        }
    }

    // James 2026-12-04: the message box takes the full width; the tools sit on the lower row with Send
    Column(Modifier.fillMaxWidth().background(c.background).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        uploading?.let { Progress(it.sent, it.total, "Sending ${it.name}:", c.text, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) }
        if (files.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            files.forEach { f ->
                Row(Modifier.clip(RoundedCornerShape(999.dp)).background(c.fill).padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(f.name, style = MaterialTheme.typography.labelMedium, color = c.text)
                    IconButton(onClick = { files.remove(f) }) { Icon(Icons.Outlined.Close, contentDescription = "Remove ${f.name}", tint = c.textSecondary) }
                }
            }
        }
        OutlinedTextField(
            value = text, onValueChange = ::edit, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(if (recording) "Recording..." else "Message", color = c.textSecondary) },
            shape = RoundedCornerShape(22.dp), maxLines = 6,
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = c.text, unfocusedTextColor = c.text,
                focusedBorderColor = c.accent, unfocusedBorderColor = c.edge, cursorColor = c.accent,
                focusedContainerColor = c.cardTop, unfocusedContainerColor = c.cardTop),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (takesFiles) {                    // R3: A0 Lite takes no files, so its chats offer none (James's phone, 2026-12-21)
                AddMenu(
                    onPhoto = { still.launch(Manifest.permission.CAMERA) },
                    onVideo = { camera.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                    onPhotos = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                    onFiles = { pick.launch("*/*") },
                )
                IconButton(onClick = {
                    if (!recording) mic.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
                    else VoiceNote.stop()
                }) {
                    Icon(if (recording) Icons.Outlined.Stop else Icons.Outlined.Mic,
                        contentDescription = if (recording) "Stop recording" else "Record a voice note",
                        tint = if (recording) c.danger else c.accent)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if ((running || paused) && onSteer != null) {
                    PocketButton("Send now", { take(onSteer) }, quiet = true)
                    PocketButton("Send next", { take(onSend) })
                } else {
                    PocketButton("Send", { take(onSend) })
                }
            }
        }
    }
}

/** N5 (James's P5 A): one "+" button holds what to add; the microphone stays on the bar. */
@Composable
private fun AddMenu(onPhoto: () -> Unit, onVideo: () -> Unit, onPhotos: () -> Unit, onFiles: () -> Unit) {
    val c = LocalPocket.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.Add, contentDescription = "Add", tint = c.accent) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                Triple("Take a photo", Icons.Outlined.PhotoCamera, onPhoto),
                Triple("Record a video", Icons.Outlined.Videocam, onVideo),
                Triple("Photos", Icons.Outlined.PhotoLibrary, onPhotos),
                Triple("Files", Icons.Outlined.AttachFile, onFiles),
            ).forEach { (label, icon, action) ->
                DropdownMenuItem(
                    text = { Text(label, color = c.text) },
                    leadingIcon = { Icon(icon, contentDescription = null, tint = c.accent) },
                    onClick = { open = false; action() },
                )
            }
        }
    }
}

private fun picked(context: Context, uri: Uri): Picked {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: "file"
    return Picked(uri, name, context.contentResolver.getType(uri))
}
