package io.github.king0james0.a0pocket.ui.notifications

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.king0james0.a0pocket.inbox.WhatsNewText
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors

/**
 * Bell icon with an unread badge. Drop into a TopAppBar's `actions` slot.
 * Reads the what-is-new list's unread count (Live.inbox); tapping opens the
 * list, which MainScaffold renders as the what-is-new dialog.
 */
@Composable
fun BellAction() {
    val unread by Live.inbox.unread.collectAsStateWithLifecycle()
    // B4: a NEW item rings the bell: a short swing like a ringing bell (about 0.8 s)
    val swing = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        Live.inbox.rings.collect {
            swing.snapTo(0f)
            swing.animateTo(0f, keyframes {
                durationMillis = 800
                18f at 80; -16f at 200; 12f at 320; -9f at 440; 5f at 560; -2f at 680
            })
        }
    }

    Box(modifier = Modifier.padding(end = 4.dp)) {
        IconButton(onClick = { Live.inbox.show() }) {
            Icon(
                imageVector = Icons.Outlined.Notifications,
                contentDescription = WhatsNewText.badge(unread)?.let { "What is new, $it unread" } ?: "What is new",
                tint = A0PocketColors.TextPrimary,
                modifier = Modifier.graphicsLayer {
                    rotationZ = swing.value
                    transformOrigin = TransformOrigin(0.5f, 0.1f)        // it swings from its top, as a bell does
                }
            )
        }
        val label = WhatsNewText.badge(unread)
        if (label != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-4).dp, y = 4.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(A0PocketColors.Primary)
                    .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                    .padding(horizontal = 4.dp),               // N6: the badge grows with the text (font scale 1.3 cut it)
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = A0PocketColors.Background,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
