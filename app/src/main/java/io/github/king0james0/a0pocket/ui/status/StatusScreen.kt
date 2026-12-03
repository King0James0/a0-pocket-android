package io.github.king0james0.a0pocket.ui.status

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import coil.compose.AsyncImage
import io.github.king0james0.a0pocket.config.ConfigManager
import java.io.File
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.king0james0.a0pocket.BuildConfig
import io.github.king0james0.a0pocket.api.models.ErroredTask
import io.github.king0james0.a0pocket.api.models.SubordinateStatus
import io.github.king0james0.a0pocket.ui.components.CardSurface
import io.github.king0james0.a0pocket.ui.components.NavRow
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.notifications.BellAction
import io.github.king0james0.a0pocket.util.ConnectionState
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import io.github.king0james0.a0pocket.A0PocketApplication
import io.github.king0james0.a0pocket.service.NotificationHelper
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.app.NotificationManager

@Composable
fun StatusScreen(
    onMenu: () -> Unit = {},
    viewModel: StatusViewModel = viewModel()
) {
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val lastContact by viewModel.lastContactAtMs.collectAsStateWithLifecycle()
    val reconnects by viewModel.reconnectCount.collectAsStateWithLifecycle()
    val health by viewModel.health.collectAsStateWithLifecycle()

    A0PocketScaffold(
        title = "Status",
        onMenu = onMenu,
        actions = { BellAction() }
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { ConnectionCard(connection, lastContact, reconnects) }
            item { ProfileCard() }
            item { A0VersionCard(a0Version = health?.a0Version ?: "—") }
            item { SubordinatesCard(health?.subordinates ?: emptyList()) }
            if ((health?.erroredTasks?.size ?: 0) > 0) {
                item { ErrorsCard(health?.erroredTasks ?: emptyList()) }
            }
            item { NotificationsCard() }
            item { AppVersionCard() }
        }
    }
}

@Composable
private fun ConnectionCard(
    state: ConnectionState,
    lastContactMs: Long,
    reconnects: Int
) {
    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Pulse(color = stateColor(state), pulsing = state == ConnectionState.CONNECTED || state == ConnectionState.RECONNECTING)
            Spacer(Modifier.size(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stateLabel(state),
                    color = A0PocketColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (lastContactMs > 0) "Last contact ${formatRelative(lastContactMs)}" else "No contact yet",
                    color = A0PocketColors.TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = "Reconnects this session: $reconnects",
                    color = A0PocketColors.TextDisabled,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun A0VersionCard(a0Version: String) {
    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Agent Zero", color = A0PocketColors.TextSecondary, fontSize = 11.sp)
                Text(a0Version, color = A0PocketColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SubordinatesCard(subordinates: List<SubordinateStatus>) {
    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text("Subordinates", color = A0PocketColors.TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(6.dp))
            if (subordinates.isEmpty()) {
                Text("—", color = A0PocketColors.TextDisabled, fontSize = 12.sp)
            } else {
                subordinates.forEach { sub ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (sub.status == "up") A0PocketColors.Success
                                    else A0PocketColors.Error
                                )
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(sub.name, color = A0PocketColors.TextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${sub.lastResponseMs}ms",
                            color = A0PocketColors.TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorsCard(errored: List<ErroredTask>) {
    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                "Recent A0 errors",
                color = A0PocketColors.Error,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(6.dp))
            errored.forEach { e ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(
                        text = e.name,
                        color = A0PocketColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${e.state}  ·  retry ${e.retryCount}  ·  ${if (e.lastErrorAtMs > 0) formatRelative(e.lastErrorAtMs) else "—"}",
                        color = A0PocketColors.TextSecondary,
                        fontSize = 11.sp
                    )
                    if (e.lastErrorPreview.isNotBlank()) {
                        Text(
                            text = e.lastErrorPreview,
                            color = A0PocketColors.TextDisabled,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileCard() {
    val context = LocalContext.current
    val avatarPath by ConfigManager.userAvatarPathFlow.collectAsStateWithLifecycle()
    val displayName by ConfigManager.displayNameFlow.collectAsStateWithLifecycle()
    val fallbackLetter = (displayName?.takeIf { it.isNotBlank() }?.trim()?.first()?.uppercase() ?: "Y")

    // A revision counter forces Coil to re-fetch the image after the file on
    // disk is overwritten with a new picture (same path → same cache key).
    var revision by remember { mutableStateOf(0) }

    val pickLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val saved = runCatching {
                val dir = File(context.filesDir, "profile").apply { mkdirs() }
                val out = File(dir, "avatar.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    out.outputStream().use { output -> input.copyTo(output) }
                }
                out.absolutePath
            }.getOrNull()
            if (saved != null) {
                ConfigManager.userAvatarPath = saved
                revision += 1
            }
        }
    }

    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .padding(14.dp)
                .fillMaxWidth()
                .clickable {
                    pickLauncher.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.ImageOnly
                        )
                    )
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(A0PocketColors.SurfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (avatarPath != null) {
                    // File (+ revision key) so Coil re-reads after overwrite.
                    val file = remember(avatarPath, revision) { File(avatarPath!!) }
                    AsyncImage(
                        model = file,
                        contentDescription = "your avatar",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = fallbackLetter,
                        color = A0PocketColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName?.takeIf { it.isNotBlank() } ?: "You",
                    color = A0PocketColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (avatarPath != null) "Tap to change photo" else "Tap to set a profile photo",
                    color = A0PocketColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun NotificationsCard() {
    val context = LocalContext.current
    // Re-evaluated on every recomposition. Not ideal but good enough —
    // the card is inside a LazyColumn and recomposes when the user
    // returns from system settings thanks to the resume lifecycle.
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val chatChannel = nm.getNotificationChannel(A0PocketApplication.CHANNEL_CHAT)
    val schedChannel = nm.getNotificationChannel(A0PocketApplication.CHANNEL_SCHEDULED)
    val alertsChannel = nm.getNotificationChannel(A0PocketApplication.CHANNEL_ALERTS)
    val chatEnabled = chatChannel?.importance?.let { it != NotificationManager.IMPORTANCE_NONE } ?: true
    val schedEnabled = schedChannel?.importance?.let { it != NotificationManager.IMPORTANCE_NONE } ?: true
    val alertsEnabled = alertsChannel?.importance?.let { it != NotificationManager.IMPORTANCE_NONE } ?: true

    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batteryExempt = pm.isIgnoringBatteryOptimizations(context.packageName)

    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Column {
            Text(
                text = "NOTIFICATIONS",
                color = A0PocketColors.TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
            NavRow(
                label = "Chat replies",
                value = if (chatEnabled) "On" else "Off",
                onClick = { openChannelSettings(context, A0PocketApplication.CHANNEL_CHAT) }
            )
            NavRow(
                label = "Scheduled deliveries",
                value = if (schedEnabled) "On" else "Off",
                onClick = { openChannelSettings(context, A0PocketApplication.CHANNEL_SCHEDULED) }
            )
            NavRow(
                label = "Alerts (notify_user)",
                value = if (alertsEnabled) "On" else "Off",
                onClick = { openChannelSettings(context, A0PocketApplication.CHANNEL_ALERTS) }
            )
            NavRow(
                label = "Battery optimization",
                value = if (batteryExempt) "Exempt" else "Optimized",
                onClick = {
                    if (!batteryExempt) requestBatteryExemption(context)
                    else openAppBatterySettings(context)
                }
            )
            NavRow(
                label = "Send test — chat",
                onClick = { NotificationHelper.fireTest(context, A0PocketApplication.CHANNEL_CHAT) }
            )
            NavRow(
                label = "Send test — scheduled",
                onClick = { NotificationHelper.fireTest(context, A0PocketApplication.CHANNEL_SCHEDULED) }
            )
            NavRow(
                label = "Send test — alerts",
                onClick = { NotificationHelper.fireTest(context, A0PocketApplication.CHANNEL_ALERTS) },
                isLast = true
            )
        }
    }
}

private fun openChannelSettings(context: android.content.Context, channelId: String) {
    val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

@Suppress("BatteryLife")
private fun requestBatteryExemption(context: android.content.Context) {
    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = Uri.parse("package:${context.packageName}")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun openAppBatterySettings(context: android.content.Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:${context.packageName}")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

@Composable
private fun AppVersionCard() {
    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text("Phone app", color = A0PocketColors.TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(2.dp))
            Text(
                text = "A0 Pocket ${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_SHA}",
                color = A0PocketColors.TextPrimary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun Pulse(color: androidx.compose.ui.graphics.Color, pulsing: Boolean) {
    val scale = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "pulse")
        val s by transition.animateFloat(
            initialValue = 1f,
            targetValue = 1.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulseScale"
        )
        s
    } else {
        1f
    }
    Box(
        modifier = Modifier.size(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .scale(scale)
                .clip(CircleShape)
                .background(color)
        )
    }
}

@androidx.compose.runtime.Composable
@androidx.compose.runtime.ReadOnlyComposable
private fun stateColor(state: ConnectionState) = when (state) {
    ConnectionState.CONNECTED -> A0PocketColors.Success
    ConnectionState.RECONNECTING -> A0PocketColors.Warning
    ConnectionState.PAUSED_NO_NETWORK -> A0PocketColors.Warning
    ConnectionState.OFFLINE -> A0PocketColors.Error
    ConnectionState.DISCONNECTED -> A0PocketColors.TextDisabled
}

private fun stateLabel(state: ConnectionState) = when (state) {
    ConnectionState.CONNECTED -> "Connected"
    ConnectionState.RECONNECTING -> "Reconnecting\u2026"
    ConnectionState.PAUSED_NO_NETWORK -> "Paused — no network"
    ConnectionState.OFFLINE -> "Offline"
    ConnectionState.DISCONNECTED -> "Disconnected"
}

private fun formatRelative(ms: Long): String {
    if (ms <= 0) return "—"
    val now = System.currentTimeMillis()
    val diff = now - ms
    val secs = diff / 1000
    val mins = secs / 60
    val hours = mins / 60
    return when {
        secs < 5 -> "just now"
        secs < 60 -> "${secs}s ago"
        mins < 60 -> "${mins}m ago"
        hours < 24 -> "${hours}h ago"
        else -> "${hours / 24}d ago"
    }
}

