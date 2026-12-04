package io.github.king0james0.a0pocket.ui.chats

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.core.content.FileProvider
import io.github.king0james0.a0pocket.chat.VoiceRecorder
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.chats.Picked
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import kotlinx.coroutines.launch
import java.io.File

/** Returns true when the message left (or is queued); false keeps the text and files in the box. */
typealias SendAction = suspend (text: String, files: List<Picked>, context: Context) -> Boolean

/**
 * The composer. The draft is kept PER CHAT in ConfigManager on every change (B18: it survives a rotation,
 * leaving the app, the app being killed and a chat switch). While the agent works the user picks:
 * "Queue" (the next turn, the app's queue) or "Steer" (joins the running turn: chat_intervene).
 * The screen around it applies the keyboard inset ONCE (B6: MainScaffold's imePadding).
 */
@Composable
fun Composer(contextId: String?, running: Boolean, paused: Boolean, onSend: SendAction, onSteer: SendAction?,
             uploading: ChatsHub.Upload? = null) {
    val c = LocalPocket.current
    val context = LocalContext.current
    val key = contextId.orEmpty()
    var text by rememberSaveable(key) { mutableStateOf(ConfigManager.getDraft(key)) }
    val files = remember(key) { mutableStateListOf<Picked>() }
    val scope = rememberCoroutineScope()
    val recorder = remember { VoiceRecorder(context.applicationContext) }
    var recording by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        files += uris.map { picked(context, it) }                   // James 2026-12-04: more than one file at a time
    }
    fun stopVoice() {
        recording = false
        recorder.stop()?.let { (file, _) -> files += Picked(Uri.fromFile(file), file.name, "audio/mp4") }
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) recording = recorder.start(onFull = ::stopVoice) != null
    }
    // A video (James, 2026-12-04): the phone's own camera app records it into the app's cache
    var video by remember { mutableStateOf<File?>(null) }
    val shoot = rememberLauncherForActivityResult(CaptureVideoCapped()) { ok ->
        video?.takeIf { ok && it.length() > 0 }?.let { files += Picked(Uri.fromFile(it), it.name, "video/mp4") }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val f = File(File(context.cacheDir, "camera").apply { mkdirs() }, "video-${System.currentTimeMillis()}.mp4")
            video = f
            shoot.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f))
        }
    }

    fun edit(v: String) {
        text = v
        if (v.isEmpty()) ConfigManager.clearDraft(key) else ConfigManager.setDraft(key, v)
    }

    fun take(action: SendAction) {
        if (text.isBlank() && files.isEmpty() || uploading != null) return     // one send at a time (ChatsHub.sendOnce)
        val sent = text.trim()
        val with = files.toList()
        scope.launch {
            if (action(sent, with, context)) {
                files.removeAll(with)
                if (text.trim() == sent) edit("")
            }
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
            IconButton(onClick = { pick.launch("*/*") }) { Icon(Icons.Outlined.AttachFile, contentDescription = "Attach a file", tint = c.accent) }
            IconButton(onClick = {
                if (!recording) mic.launch(Manifest.permission.RECORD_AUDIO) else stopVoice()
            }) {
                Icon(if (recording) Icons.Outlined.Stop else Icons.Outlined.Mic,
                    contentDescription = if (recording) "Stop recording" else "Record a voice note",
                    tint = if (recording) c.danger else c.accent)
            }
            IconButton(onClick = { camera.launch(Manifest.permission.CAMERA) }) {
                Icon(Icons.Outlined.Videocam, contentDescription = "Record a video", tint = c.accent)
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if ((running || paused) && onSteer != null) {
                    PocketButton("Steer", { take(onSteer) }, quiet = true)
                    PocketButton("Queue", { take(onSend) })
                } else {
                    PocketButton("Send", { take(onSend) })
                }
            }
        }
    }
}

/**
 * The camera app stops at 480 MB, under the plugin's 500 MB: a camera app treats the limit as a target and can
 * end a little past it. 1080p video is about 2.5 MB a second (MEASURED on a phone), so about 3 minutes.
 */
private class CaptureVideoCapped : ActivityResultContracts.CaptureVideo() {
    override fun createIntent(context: Context, input: Uri): Intent =
        super.createIntent(context, input).putExtra(MediaStore.EXTRA_SIZE_LIMIT, 480L * 1024 * 1024)
}

private fun picked(context: Context, uri: Uri): Picked {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: "file"
    return Picked(uri, name, context.contentResolver.getType(uri))
}
