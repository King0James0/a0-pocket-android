package io.github.king0james0.a0pocket.ui.notifications

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import io.github.king0james0.a0pocket.config.ConfigManager

/**
 * Asks for Android's notification permission when there is something to tell the user: a reply runs ([now]) or a task
 * exists. Android itself stops asking after the second "Don't allow". The demo posts no notice.
 */
@Composable
fun AskForNotices(now: Boolean) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(now) {
        if (now && !ConfigManager.demoMode &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
