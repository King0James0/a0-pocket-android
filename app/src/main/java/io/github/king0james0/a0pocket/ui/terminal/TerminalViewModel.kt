package io.github.king0james0.a0pocket.ui.terminal

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ssh.BiometricGate
import io.github.king0james0.a0pocket.ssh.HostKeys
import io.github.king0james0.a0pocket.ssh.SshTarget
import io.github.king0james0.a0pocket.ssh.KnownHostsVerifier
import io.github.king0james0.a0pocket.ssh.SshClient
import io.github.king0james0.a0pocket.ssh.SshKeyManager
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory

sealed interface TerminalState {
    /** Biometric gate has never passed (or cache expired). */
    data object Locked : TerminalState
    data object Idle : TerminalState
    data object Connecting : TerminalState
    data object Connected : TerminalState
    data class AuthFailed(val message: String) : TerminalState
    data class NetworkError(val message: String) : TerminalState
    /** No host, user and port yet (A7: there is no default). */
    data object NoTarget : TerminalState
    /** First connect to this host: show its fingerprint and ask. Nothing is saved yet. */
    data class HostKeyNew(val seen: KnownHostsVerifier.Seen) : TerminalState
    /** The host's key is not the saved one: block with a warning. */
    data class HostKeyChanged(val seen: KnownHostsVerifier.Seen) : TerminalState
}

class TerminalViewModel(app: Application) : AndroidViewModel(app) {

    private val verifier = KnownHostsVerifier(app.applicationContext)

    private val _state = MutableStateFlow<TerminalState>(
        if (BiometricGate.isUnlocked()) TerminalState.Idle else TerminalState.Locked
    )
    val state: StateFlow<TerminalState> = _state.asStateFlow()

    private val _scrollback = MutableStateFlow("")
    val scrollback: StateFlow<String> = _scrollback.asStateFlow()

    /** The screen the shell draws on (B7): libvterm reads the escape codes; its keys go back to the shell. */
    val emulator: TerminalEmulator = TerminalEmulatorFactory.create(
        onKeyboardInput = { sendRaw(it) },
        onResize = { d -> viewModelScope.launch { SshClient.resize(d.columns, d.rows) } },
        autoDetectUrls = true
    )

    private val _publicKey = MutableStateFlow<String?>(null)
    val publicKey: StateFlow<String?> = _publicKey.asStateFlow()

    init {
        viewModelScope.launch {
            _publicKey.value = runCatching { SshKeyManager.getPublicKeyOpenSsh() }.getOrNull()
            withContext(Dispatchers.IO) { SshKeyManager.selfTestSign() }
            // Only try to connect if biometric already passed in this window.
            // Otherwise wait for the UI to call unlock().
            if (BiometricGate.isUnlocked()) tryConnect()
        }
        // Collect shell output across the VM lifetime: the emulator draws it, and a stripped copy
        // is the text "Copy all" takes. SharedFlow has no replay so late collectors won't
        // miss anything written after collection starts.
        viewModelScope.launch {
            SshClient.shellOutput.collect { bytes ->
                emulator.writeInput(bytes)
                val text = String(bytes, Charsets.UTF_8)
                val clean = stripAnsi(text)
                val current = _scrollback.value
                val next = (current + clean).let {
                    if (it.length > MAX_SCROLLBACK) it.takeLast(MAX_SCROLLBACK) else it
                }
                _scrollback.value = next
            }
        }
    }

    fun tryConnect() {
        if (_state.value is TerminalState.Connecting || _state.value is TerminalState.Connected) return
        if (!BiometricGate.isUnlocked()) {
            _state.value = TerminalState.Locked
            return
        }
        val target = ConfigManager.sshTarget
        if (target == null) {
            _state.value = TerminalState.NoTarget
            return
        }
        verifier.last = null
        viewModelScope.launch {
            _state.value = TerminalState.Connecting
            SshClient.connect(
                host = target.host,
                port = target.port,
                user = target.user,
                verifier = verifier
            )
                .onSuccess {
                    SshClient.openShell(cols = emulator.dimensions.columns, rows = emulator.dimensions.rows)
                        .onSuccess {
                            _state.value = TerminalState.Connected
                            // The session can end without the user (Android closes the socket when the app
                            // is left): say so, and offer Connect, instead of showing a dead "Connected"
                            launch {
                                SshClient.awaitShellEnd()
                                if (_state.value is TerminalState.Connected) {
                                    _state.value = TerminalState.NetworkError("the SSH session ended. Connect again.")
                                }
                            }
                        }
                        .onFailure { err ->
                            _state.value = TerminalState.NetworkError(
                                "shell: ${err.message ?: err.javaClass.simpleName}"
                            )
                        }
                }
                .onFailure { err ->
                    val msg = err.message ?: err.javaClass.simpleName
                    val seen = verifier.last?.takeIf { it.host == target.host && it.port == target.port }
                    _state.value = when {
                        seen?.verdict == HostKeys.Verdict.NEW -> TerminalState.HostKeyNew(seen)
                        seen?.verdict == HostKeys.Verdict.CHANGED -> TerminalState.HostKeyChanged(seen)
                        msg.contains("auth", ignoreCase = true) ||
                            msg.contains("publickey", ignoreCase = true) ->
                            TerminalState.AuthFailed(msg)
                        else -> TerminalState.NetworkError(msg)
                    }
                }
        }
    }

    /**
     * Called by the Composable once biometric has passed. We don't launch
     * the BiometricPrompt from the VM because it requires a FragmentActivity
     * reference and that doesn't belong in a ViewModel.
     */
    fun onBiometricUnlocked() {
        _state.value = TerminalState.Idle
        tryConnect()
    }

    /** Saves the host, user and port the user typed; false = a field is wrong (the screen shows why). */
    fun saveTarget(host: String, user: String, port: String): Boolean {
        val target = SshTarget.of(host, user, port) ?: return false
        if (target != ConfigManager.sshTarget) {
            disconnect()
            ConfigManager.sshTarget = target
        }
        _state.value = TerminalState.Idle
        return true
    }

    /** The user checked a NEW host's fingerprint and said yes: save it, then connect. */
    fun trustHost() {
        val s = _state.value as? TerminalState.HostKeyNew ?: return
        viewModelScope.launch {
            verifier.trust(s.seen)
            _state.value = TerminalState.Idle
            tryConnect()
        }
    }

    /** After a CHANGED warning, the user removed the saved key. Nothing connects; the next try asks again. */
    fun forgetHostKey() {
        val s = _state.value as? TerminalState.HostKeyChanged ?: return
        viewModelScope.launch {
            verifier.forget(s.seen.host, s.seen.port)
            _state.value = TerminalState.Idle
        }
    }

    /** Called when the user dismisses or fails the biometric prompt. */
    fun onBiometricCancelled() {
        _state.value = TerminalState.Locked
    }

    /** Send text + newline to the shell's stdin. */
    fun sendLine(text: String) = sendRaw((text + "\n").toByteArray(Charsets.UTF_8))

    /** Raw input from the terminal's keys (Ctrl-C = 0x03, Tab = 0x09). */
    fun sendRaw(bytes: ByteArray) {
        if (_state.value !is TerminalState.Connected) return
        toShell.trySend(bytes)
    }

    // One queue, one sender: keys reach the shell in the order they were typed (a coroutine per key
    // raced on the IO pool and swapped letters)
    private val toShell = Channel<ByteArray>(Channel.UNLIMITED).also { ch ->
        viewModelScope.launch { for (bytes in ch) SshClient.sendInput(bytes) }
    }

    fun clearScrollback() {
        _scrollback.value = ""
        emulator.clearScreen()
    }

    fun disconnect() {
        SshClient.disconnect()
        _state.value = TerminalState.Idle
    }

    companion object {
        private const val MAX_SCROLLBACK = 128 * 1024 // 128 KB keeps memory in check

        /**
         * Strip common ANSI escape sequences (CSI, OSC, single-char ESC
         * sequences) so "Copy all" takes readable text. The emulator draws
         * the real screen; this copy is plain text only.
         */
        private val ANSI_CSI = Regex("\u001B\\[[0-?]*[ -/]*[@-~]")
        private val ANSI_OSC = Regex("\u001B\\].*?(?:\u0007|\u001B\\\\)")
        private val ANSI_OTHER = Regex("\u001B[@-Z\\\\-_]")

        fun stripAnsi(input: String): String {
            return input
                .replace(ANSI_CSI, "")
                .replace(ANSI_OSC, "")
                .replace(ANSI_OTHER, "")
        }
    }
}
