package io.github.king0james0.a0pocket.ui.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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

    Box(modifier = Modifier.padding(end = 4.dp)) {
        IconButton(onClick = { Live.inbox.show() }) {
            Icon(
                imageVector = Icons.Outlined.Notifications,
                contentDescription = WhatsNewText.badge(unread)?.let { "What is new, $it unread" } ?: "What is new",
                tint = A0PocketColors.TextPrimary
            )
        }
        val label = WhatsNewText.badge(unread)
        if (label != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-4).dp, y = 4.dp)
                    .widthIn(min = 16.dp)
                    .size(width = 18.dp, height = 16.dp)
                    .clip(if (unread > 9) RoundedCornerShape(8.dp) else CircleShape)
                    .background(A0PocketColors.Primary),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = A0PocketColors.Background,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
