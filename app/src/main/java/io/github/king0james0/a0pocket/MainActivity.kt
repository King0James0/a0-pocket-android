package io.github.king0james0.a0pocket

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.notices.Notices
import io.github.king0james0.a0pocket.notices.ReplyWaitService
import io.github.king0james0.a0pocket.ui.lock.AppLock
import io.github.king0james0.a0pocket.ui.lock.LockScreen
import io.github.king0james0.a0pocket.ui.navigation.A0PocketNavHost
import io.github.king0james0.a0pocket.ui.theme.A0PocketTheme
import kotlinx.coroutines.launch

// FragmentActivity (rather than ComponentActivity) so androidx.biometric's
// BiometricPrompt can host its dialog — BiometricPrompt requires a
// FragmentActivity specifically.
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // On a real cold launch (not a config-change recreation), clear any previously-selected
        // chat. The user picks or creates a chat from the drawer (#6), or taps a notice (N1-N3).
        if (savedInstanceState == null) {
            ConfigManager.activeChatContext = ""
            Notices.opened(intent)
        }
        setContent {
            A0PocketTheme {
                val locked by AppLock.locked.collectAsStateWithLifecycle()       // L7: nothing of the app under the lock
                if (locked) LockScreen(onUnlock = { lifecycleScope.launch { AppLock.unlock(this@MainActivity) } })
                else A0PocketNavHost()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Notices.opened(intent)
    }

    override fun onResume() {
        super.onResume()
        ReplyWaitService.back()
        setRecentsScreenshotEnabled(!ConfigManager.lockApp)                      // L7: the recents view shows no chat
    }

    override fun onPause() {
        setRecentsScreenshotEnabled(!ConfigManager.lockApp)                      // the switch can change while the app is open
        ReplyWaitService.leave(this)
        super.onPause()
    }
}
