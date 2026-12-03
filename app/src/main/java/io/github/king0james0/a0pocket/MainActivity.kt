package io.github.king0james0.a0pocket

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.navigation.A0PocketNavHost
import io.github.king0james0.a0pocket.ui.theme.A0PocketTheme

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
                A0PocketNavHost()
            }
        }
    }
}
