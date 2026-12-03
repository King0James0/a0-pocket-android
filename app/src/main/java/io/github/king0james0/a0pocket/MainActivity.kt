package io.github.king0james0.a0pocket

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.service.A0PocketService
import io.github.king0james0.a0pocket.ui.navigation.A0PocketNavHost
import io.github.king0james0.a0pocket.ui.theme.A0PocketTheme

// FragmentActivity (rather than ComponentActivity) so androidx.biometric's
// BiometricPrompt can host its dialog — BiometricPrompt requires a
// FragmentActivity specifically.
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // On a real cold launch (not a config-change recreation), clear any
        // previously-selected chat unless this launch carries a deep-link
        // into a specific context. The user picks or creates a chat from
        // the drawer when they're ready (#6).
        if (savedInstanceState == null) {
            val hasDeepLink = !intent?.getStringExtra(A0PocketService.EXTRA_CONTEXT_ID)
                .isNullOrBlank()
            if (!hasDeepLink) ConfigManager.activeChatContext = ""
        }
        applyContextIntent(intent)
        setContent {
            A0PocketTheme {
                A0PocketNavHost()
            }
        }
    }

    // singleTop: if a chat-reply notification fires while the activity is
    // already running, Android delivers the new intent here instead of
    // recreating the activity. Switch the active chat context so the UI
    // observes the change via ConfigManager.activeChatContextFlow.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyContextIntent(intent)
    }

    private fun applyContextIntent(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra(A0PocketService.EXTRA_CONTEXT_ID)?.let { ctxId ->
            if (ctxId.isNotBlank()) ConfigManager.activeChatContext = ctxId
        }
        intent.getStringExtra(A0PocketService.EXTRA_INITIAL_TAB)?.let { tab ->
            if (tab.isNotBlank()) ConfigManager.pendingInitialTab = tab
        }
        if (intent.getBooleanExtra(A0PocketService.EXTRA_OPEN_NOTIFICATIONS, false)) {
            ConfigManager.pendingShowNotifications = true
        }
    }
}
