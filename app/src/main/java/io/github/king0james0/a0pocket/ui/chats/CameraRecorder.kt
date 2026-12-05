package io.github.king0james0.a0pocket.ui.chats

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.view.WindowManager
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.File

/**
 * The app's own video recorder (James, 2026-12-04, his pick B). The phone's camera app showed a review screen whose
 * checkmark seemed dead for about 3 s after a 1-minute video (MEASURED on his phone: the same wait with and without
 * an output file, so it is inside that camera app). Here a recording stops on one tap, "Saving..." shows while
 * the file is closed, and the video attaches. It stops by itself at 480 MB, under the plugin's 500 MB (1080p is
 * about 2.5 MB a second, MEASURED on a phone: about 3 minutes). The screen turns with the phone and the recording
 * goes on (the manifest keeps a turn from rebuilding the screen). Sound is recorded when the microphone is allowed.
 * N5 (0.2.1): with [photo] the same screen takes one photo (a white shutter button); it attaches at once, so the
 * user never leaves the chat.
 */
@SuppressLint("MissingPermission")
@Composable
fun CameraRecorder(onDone: (File) -> Unit, onClose: () -> Unit, photo: Boolean = false) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(if (photo) CameraController.IMAGE_CAPTURE else CameraController.VIDEO_CAPTURE)
        }
    }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var saving by remember { mutableStateOf(false) }
    var seconds by remember { mutableLongStateOf(0L) }
    var bytes by remember { mutableLongStateOf(0L) }

    DisposableEffect(owner) {
        controller.bindToLifecycle(owner)
        onDispose {
            recording?.stop()                       // gone while recording (the app closed): the file is left out
            controller.unbind()
        }
    }
    // The phone's own buttons sit on any side once the phone turns (James's phone: on the right in landscape, where
    // the switch-camera button was hit as Back). The dialog reads no insets itself (FullScreen), so they are read here.
    val bars = WindowInsets.navigationBars.union(WindowInsets.displayCutout).asPaddingValues()
    val dir = LocalLayoutDirection.current

    fun start() {
        val file = File(File(context.cacheDir, "camera").apply { mkdirs() }, "video-${System.currentTimeMillis()}.mp4")
        val sound = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val output = FileOutputOptions.Builder(file).setFileSizeLimit(480L * 1024 * 1024).build()
        recording = controller.startRecording(output, AudioConfig.create(sound), ContextCompat.getMainExecutor(context)) { e ->
            when (e) {
                is VideoRecordEvent.Status -> {
                    seconds = e.recordingStats.recordedDurationNanos / 1_000_000_000
                    bytes = e.recordingStats.numBytesRecorded
                }
                is VideoRecordEvent.Finalize -> {               // Stop (saving), 480 MB, or the screen closed
                    val full = e.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED
                    val stopped = saving
                    recording = null
                    saving = false
                    if ((full || stopped && !e.hasError()) && file.length() > 0) onDone(file)
                    else {
                        file.delete()
                        if (stopped) Toast.makeText(context, "The video could not be saved.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    fun shoot() {
        val file = File(File(context.cacheDir, "camera").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.jpg")
        saving = true
        controller.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    saving = false
                    if (file.length() > 0) onDone(file) else { file.delete(); onClose() }
                }
                override fun onError(e: ImageCaptureException) {
                    saving = false
                    file.delete()
                    Toast.makeText(context, "The photo could not be taken.", Toast.LENGTH_LONG).show()
                }
            })
    }

    // Back or X while recording keeps the video (it stops, saves and attaches; its chip's X removes it): a lost
    // 1-minute video is worse than one to remove (James, 2026-12-04).
    FullScreen(onClose = { recording?.let { if (!saving) { saving = true; it.stop() } } ?: run { if (!saving) onClose() } }) {
        // In landscape the dialog keeps out of the camera-hole side, so a strip of the chat showed (James's screenshot)
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.attributes = window?.attributes?.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        AndroidView(modifier = Modifier.fillMaxSize(), factory = {
            // FIT, not the default FILL: the controller cuts the video to the preview's shape (MEASURED on James's
            // phone: 954x1920 of 1080x1920), so the preview shows the whole frame and the video keeps all of it
            PreviewView(it).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; this.controller = controller }
        })
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .padding(start = bars.calculateStartPadding(dir), end = bars.calculateEndPadding(dir), bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val label = when {
                saving -> "Saving..."
                recording != null -> "%d:%02d   %d MB".format(seconds / 60, seconds % 60, bytes / 1048576)
                else -> null
            }
            label?.let {
                Row(Modifier.clip(RoundedCornerShape(999.dp)).background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (saving) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White)
                }
            }
            Box(Modifier.fillMaxWidth()) {
                if (saving) Box(Modifier.align(Alignment.Center).size(72.dp))
                else if (photo) IconButton(
                    onClick = ::shoot,
                    modifier = Modifier.align(Alignment.Center).size(72.dp).border(4.dp, Color.White, CircleShape)
                        .semantics { contentDescription = "Take the photo" },
                ) { Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White)) }
                else IconButton(
                    onClick = { recording?.let { saving = true; it.stop() } ?: start() },
                    modifier = Modifier.align(Alignment.Center).size(72.dp).border(4.dp, Color.White, CircleShape)
                        .semantics { contentDescription = if (recording != null) "Stop recording" else "Start recording" },
                ) {
                    val shape = if (recording != null) RoundedCornerShape(6.dp) else CircleShape
                    Box(Modifier.size(if (recording != null) 28.dp else 56.dp).clip(shape).background(Color.Red))
                }
                if (recording == null && !saving) IconButton(
                    onClick = {
                        controller.cameraSelector = if (controller.cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA)
                            CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                    },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp),
                ) { Icon(Icons.Outlined.Cameraswitch, contentDescription = "Switch camera", tint = Color.White) }
            }
        }
    }
}
