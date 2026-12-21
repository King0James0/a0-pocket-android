package io.github.king0james0.a0pocket.ui.lock

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ssh.BiometricGate
import io.github.king0james0.a0pocket.ui.components.LargeTitle
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import io.github.king0james0.a0pocket.ui.theme.PocketTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * L7 (D-7): "Lock the app". With it on, the app is locked at a cold start and after 5 minutes away, and the lock
 * screen replaces the whole UI until the phone's PIN, pattern, face or fingerprint passes (BiometricGate).
 */
object AppLock {
    const val AWAY_MS = 5 * 60_000L
    const val NO_LOCK = "This phone has no screen lock. Set a PIN, pattern or password in the phone's Settings, Security, then turn this on."
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked
    @Volatile private var away = 0L

    /** At the process start: a cold start asks. */
    fun init() { _locked.value = ConfigManager.lockApp }

    fun onBackground(now: Long = System.currentTimeMillis()) { away = now }

    fun onForeground(now: Long = System.currentTimeMillis()) {
        if (ConfigManager.lockApp && away > 0 && now - away >= AWAY_MS) _locked.value = true
    }

    fun canLock(context: Context) = BiometricManager.from(context).canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    /** A phone whose screen lock was removed after the switch was turned on cannot be asked: it opens. */
    suspend fun unlock(activity: FragmentActivity) {
        val r = BiometricGate.authenticate(activity, "Unlock A0 Pocket", "Confirm it is you to open the app.")
        if (r == BiometricGate.Result.Success || r == BiometricGate.Result.Unavailable) _locked.value = false
    }
}

/** Nothing of the app shows behind it: it is the whole UI while the app is locked. It asks once by itself. */
@Composable
fun LockScreen(onUnlock: () -> Unit) = PocketTheme {
    LaunchedEffect(Unit) { onUnlock() }
    Column(
        Modifier.fillMaxSize().background(LocalPocket.current.background).safeDrawingPadding().padding(PocketSize.gutter),
        verticalArrangement = Arrangement.spacedBy(PocketSize.gap, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LargeTitle("A0 Pocket is locked")
        Text("Use the phone's PIN, pattern, face or fingerprint to open it.", style = MaterialTheme.typography.bodyMedium,
            color = LocalPocket.current.textSecondary)
        PocketButton("Unlock", onUnlock)
    }
}
