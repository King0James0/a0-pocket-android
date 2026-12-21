package io.github.king0james0.a0pocket

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.king0james0.a0pocket.config.ConfigManager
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
        // chat. The user picks or creates a chat from the drawer (#6). Option C posts no
        // notification, so no launch carries a deep link.
        if (savedInstanceState == null) ConfigManager.activeChatContext = ""
        setContent {
            A0PocketTheme {
                val locked by AppLock.locked.collectAsStateWithLifecycle()       // L7: nothing of the app under the lock
                if (locked) LockScreen(onUnlock = { lifecycleScope.launch { AppLock.unlock(this@MainActivity) } })
                else A0PocketNavHost()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        setRecentsScreenshotEnabled(!ConfigManager.lockApp)                      // L7: the recents view shows no chat
    }

    override fun onPause() {
        setRecentsScreenshotEnabled(!ConfigManager.lockApp)                      // the switch can change while the app is open
        super.onPause()
    }
}
