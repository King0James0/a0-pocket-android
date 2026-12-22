package io.github.king0james0.a0pocket.ui.chats

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.net.Uri
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.github.king0james0.a0pocket.api.PocketApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.Base64
import kotlin.coroutines.resume

/**
 * Full-screen viewers for a chat file (James, 2026-12-04): a picture with pinch zoom (a double tap resets it),
 * and a small player for a video or a voice note with pause, rewind, forward and a time bar. Back or X closes.
 */
@Composable
internal fun FullScreen(onClose: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    // The dialog window starts BELOW the status bar yet keeps the full screen height, so its last status-bar-height
    // is off the screen, and its own insets read 0 (MEASURED on the emulator: a picture sat 65 px low, the player's
    // time row was cut off; decorFitsSystemWindows = false changed nothing). So the status bar's and the gesture
    // bar's heights are read here, in the screen's composition, and kept clear at the dialog's bottom.
    val bottom = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // In landscape the phone's buttons sit on a side: the X keeps clear of them (MEASURED on the emulator with
    // 3-button navigation: the X sat on the bar)
    val side = WindowInsets.navigationBars.union(WindowInsets.displayCutout).asPaddingValues()
    val end = side.calculateEndPadding(LocalLayoutDirection.current)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxSize().padding(bottom = bottom)) { content() }
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(end = end).padding(8.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "Close", tint = Color.White)
            }
        }
    }
}

/** A picture file, turned by its EXIF orientation (BitmapFactory showed a photo sideways). */
internal suspend fun decodePicture(context: Context, file: File): Bitmap = if (file.extension.lowercase() == "svg") drawSvg(context, file) else withContext(Dispatchers.Default) {
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
    } catch (e: IOException) {
        throw PocketApiException(0, "bad_picture", "This picture cannot be shown.")
    }
}

private const val SVG_SIDE = 1024                    // px, both sides; the drawing is centred in it on white

/**
 * An SVG drawing (James's phone, 2026-12-22: a dog as SVG was a file no app of the phone could show). Android has no
 * decoder for it, but its web view draws one: as an `<img>`, so no script in it runs, and with the network off.
 */
private suspend fun drawSvg(context: Context, file: File): Bitmap {
    val svg = withContext(Dispatchers.IO) { file.readBytes() }
    if ("<svg" !in svg.decodeToString()) throw PocketApiException(0, "bad_picture", "This picture cannot be shown.")
    return withContext(Dispatchers.Main) {
        val web = WebView(context)
        try {
            web.settings.blockNetworkLoads = true
            web.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            val side = View.MeasureSpec.makeMeasureSpec(SVG_SIDE, View.MeasureSpec.EXACTLY)
            web.measure(side, side)
            web.layout(0, 0, SVG_SIDE, SVG_SIDE)
            withTimeoutOrNull(10_000) {
                suspendCancellableCoroutine<Unit> { drawn ->
                    web.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String?) = view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) { if (drawn.isActive) drawn.resume(Unit) }
                        })
                    }
                    web.loadDataWithBaseURL(null, "<body style='margin:0;background:#fff'><img style='display:block;width:100vw;height:100vh;object-fit:contain' " +
                        "src='data:image/svg+xml;base64,${Base64.getEncoder().encodeToString(svg)}'>", "text/html", "utf-8", null)
                }
            } ?: throw PocketApiException(0, "bad_picture", "This picture cannot be shown.")
            Bitmap.createBitmap(SVG_SIDE, SVG_SIDE, Bitmap.Config.ARGB_8888).also { web.draw(Canvas(it)) }
        } finally {
            web.destroy()
        }
    }
}

@Composable
fun PictureViewer(bitmap: Bitmap, onClose: () -> Unit) = FullScreen(onClose) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val zoom = rememberTransformableState { by, pan, _ ->
        scale = (scale * by).coerceIn(1f, 6f)
        offset = if (scale == 1f) Offset.Zero else offset + pan
    }
    Image(bitmap.asImageBitmap(), contentDescription = "Picture", contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = 1f; offset = Offset.Zero }) }
            .transformable(zoom)
            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y))
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerViewer(media: Uri, sound: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val player = remember(media) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(media))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    FullScreen(onClose) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = {
            PlayerView(it).apply {
                this.player = player
                setShowNextButton(false)
                setShowPreviousButton(false)
                if (sound) {                     // nothing to look at: the controls stay on screen
                    controllerShowTimeoutMs = 0
                    controllerHideOnTouch = false
                    showController()
                }
            }
        })
        if (sound) Column(Modifier.align(Alignment.Center).padding(bottom = 320.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = Color.White, modifier = Modifier.size(96.dp))
            Text("Voice note", style = MaterialTheme.typography.titleMedium, color = Color.White)
        }
    }
}
