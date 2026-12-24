package io.github.king0james0.a0pocket.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.king0james0.a0pocket.api.models.PocketSession
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.live.PocketServer
import io.github.king0james0.a0pocket.notices.TaskWatch
import io.github.king0james0.a0pocket.pairing.ServerStore
import io.github.king0james0.a0pocket.ssh.SshClient
import io.github.king0james0.a0pocket.ssh.SshTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Settings (A9). Nothing here needs the server to answer: a failed read only leaves a line empty. */
class SettingsViewModel : ViewModel() {
    val line = Live.line.state

    private val _session = MutableStateFlow<PocketSession?>(null)
    val session: StateFlow<PocketSession?> = _session
    private val _sessionError = MutableStateFlow<String?>(null)
    val sessionError: StateFlow<String?> = _sessionError

    fun refresh() {
        viewModelScope.launch {
            if (PocketServer.url == null) return@launch
            runCatching { ChatsHub.serverApi().session() }
                .onSuccess { _session.value = it; _sessionError.value = null }
                .onFailure { _sessionError.value = it.message }
        }
    }

    fun address(): String = PocketServer.url.orEmpty()

    fun saveTarget(host: String, user: String, port: String): Boolean {
        val target = SshTarget.of(host, user, port) ?: return false
        if (target != ConfigManager.sshTarget) {
            SshClient.disconnect()
            ConfigManager.sshTarget = target
        }
        return true
    }

    /**
     * "Forget this server": `unpair` first (the server removes this phone's key), then the phone forgets,
     * even when the server did not answer. [done] gets whether the server agreed. Only the pairing goes:
     * A0 Lite's model and key stay (L12).
     */
    fun forget(done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val agreed = runCatching { ChatsHub.serverApi().unpair() }.isSuccess
            Live.line.stop()
            SshClient.disconnect()
            ServerStore.clear()                          // A3: the sealed server, its Keystore key and the memory (demo too)
            ConfigManager.forgetServer()
            ChatsHub.awaited.clear()
            TaskWatch.clear()                            // N3: no alarm for a server that is gone
            done(agreed)
        }
    }
}
