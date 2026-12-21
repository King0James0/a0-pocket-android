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
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.ui.platform.LocalContext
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
 * L11: the Agent Zero path's steps, after its explanation and the agreement: install the A0 Pocket plugin (the
 * release link), then "Scan the code" or "Type the code". No demo here: the demo is reached by its test path only.
 */
@Composable
fun WelcomeScreen(onScan: () -> Unit, onType: () -> Unit) = PocketTheme {
    val c = LocalPocket.current
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().background(c.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = PocketSize.gutter),
        verticalArrangement = Arrangement.spacedBy(PocketSize.gap),
    ) {
        LargeTitle("Connect to Agent Zero")
        Step(Icons.Outlined.Extension, "Install the A0 Pocket plugin", "Install it with any of Agent Zero's install methods " +
            "(the Plugin Hub, the GitHub repo URL, or the ZIP from its release page), then make sure it is enabled in the Plugins list.",
            "Open", { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PLUGIN_RELEASES))) }, quiet = true)
        Text("Then open the A0 Pocket page in Agent Zero's Plugins list to get a code.",
            style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
        Step(Icons.Outlined.QrCodeScanner, "Scan the code", "Point the camera at the QR code on the page.", "Scan", onScan)
        Step(Icons.Outlined.Keyboard, "Type the code", "Type the address and the 8-character code from the page.", "Type", onType)
        Text("An unofficial client for Agent Zero.", style = MaterialTheme.typography.labelMedium,
            color = c.textSecondary, modifier = Modifier.padding(vertical = 8.dp))
    }
}

const val PLUGIN_RELEASES = "https://github.com/King0James0/a0-pocket-plugin/releases"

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
