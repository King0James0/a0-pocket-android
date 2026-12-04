package io.github.king0james0.a0pocket.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.king0james0.a0pocket.ui.components.IconWell
import io.github.king0james0.a0pocket.ui.components.LargeTitle
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import io.github.king0james0.a0pocket.ui.theme.PocketTheme

/**
 * Stage 8 (A4a): the picked look on ONE real screen, the first screen (item A4, enhancement 7): the three
 * ways in, "Scan the code", "Type the code" and "Try the demo". It follows the phone's light or dark mode.
 */
@Composable
fun WelcomeScreen(onScan: () -> Unit, onType: () -> Unit, onDemo: () -> Unit) = PocketTheme {
    val c = LocalPocket.current
    Column(
        Modifier.fillMaxSize().background(c.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = PocketSize.gutter),
        verticalArrangement = Arrangement.spacedBy(PocketSize.gap),
    ) {
        LargeTitle("A0 Pocket")
        Text("Connect this phone to your Agent Zero. Open the A0 Pocket page in Agent Zero's Plugins list to get a code.",
            style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
        Step(Icons.Outlined.QrCodeScanner, "Scan the code", "Point the camera at the QR code on the page.", "Scan", onScan)
        Step(Icons.Outlined.Keyboard, "Type the code", "Type the address and the 8-character code from the page.", "Type", onType)
        Step(Icons.Outlined.PlayCircle, "Try the demo", "See the app with made-up chats. Nothing is sent anywhere.", "Try", onDemo, quiet = true)
        Text("An unofficial client for Agent Zero.", style = MaterialTheme.typography.labelMedium,
            color = c.textSecondary, modifier = Modifier.padding(vertical = 8.dp))
    }
}

@Composable
private fun Step(icon: ImageVector, title: String, line: String, action: String, onClick: () -> Unit, quiet: Boolean = false) {
    val c = LocalPocket.current
    PocketCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketSize.gap)) {
            IconWell { Icon(icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(22.dp)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(line, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
            PocketButton(action, onClick, quiet = quiet)
        }
    }
}
