package io.github.king0james0.a0pocket.ui.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs
import org.connectbot.terminal.ModifierManager
import org.connectbot.terminal.Terminal
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.VTermKey
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.fragment.app.FragmentActivity
import io.github.king0james0.a0pocket.R
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ssh.BiometricGate
import io.github.king0james0.a0pocket.ssh.KnownHostsVerifier
import io.github.king0james0.a0pocket.ssh.SshTarget
import io.github.king0james0.a0pocket.ui.components.CardSurface
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.notifications.BellAction
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import kotlinx.coroutines.launch

@Composable
fun TerminalScreen(
    onMenu: () -> Unit = {},
    viewModel: TerminalViewModel = viewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollback by viewModel.scrollback.collectAsStateWithLifecycle()
    val publicKey by viewModel.publicKey.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val launchBiometric: () -> Unit = remember(context) {
        lambda@{
            val activity = context as? FragmentActivity ?: return@lambda
            scope.launch {
                when (val res = BiometricGate.authenticate(activity)) {
                    BiometricGate.Result.Success -> viewModel.onBiometricUnlocked()
                    BiometricGate.Result.Cancelled -> viewModel.onBiometricCancelled()
                    BiometricGate.Result.Unavailable -> {
                        // No biometric enrolled and no device credential set up.
                        // Treat as unlocked — better than leaving a dead tab.
                        viewModel.onBiometricUnlocked()
                    }
                    is BiometricGate.Result.Error -> viewModel.onBiometricCancelled()
                }
            }
        }
    }

    // Auto-prompt on tab entry when locked.
    LaunchedEffect(state) {
        if (state is TerminalState.Locked) launchBiometric()
    }

    A0PocketScaffold(
        title = stringResource(R.string.tab_terminal),
        onMenu = onMenu,
        actions = { BellAction() }
    ) { pad ->
        Column(modifier = Modifier.fillMaxSize().padding(pad)) {
            when (val s = state) {
                is TerminalState.Locked -> LockedView(onUnlock = launchBiometric)
                is TerminalState.Connected -> ConnectedView(
                    scrollback = scrollback,
                    emulator = viewModel.emulator,
                    onSend = { viewModel.sendLine(it) },
                    onRaw = { viewModel.sendRaw(it) },
                    onClear = { viewModel.clearScrollback() },
                    onDisconnect = { viewModel.disconnect() }
                )
                is TerminalState.Connecting -> CenteredText("Connecting to the SSH host…")
                is TerminalState.AuthFailed -> SetupView(
                    publicKey = publicKey,
                    hint = "The server did not accept this phone's key: ${s.message}. Put the key on the server, then try again.",
                    onRetry = { viewModel.tryConnect() },
                    onSave = viewModel::saveTarget
                )
                is TerminalState.NetworkError -> SetupView(
                    publicKey = publicKey,
                    hint = "The phone could not reach the server: ${s.message}",
                    onRetry = { viewModel.tryConnect() },
                    onSave = viewModel::saveTarget
                )
                is TerminalState.HostKeyNew -> HostKeyNewView(
                    seen = s.seen,
                    onTrust = { viewModel.trustHost() },
                    onCancel = { viewModel.disconnect() }
                )
                is TerminalState.HostKeyChanged -> HostKeyChangedView(
                    seen = s.seen,
                    onForget = { viewModel.forgetHostKey() },
                    onBack = { viewModel.disconnect() }
                )
                TerminalState.NoTarget -> SetupView(
                    publicKey = publicKey,
                    hint = "Type the SSH host, user and port first.",
                    onRetry = { viewModel.tryConnect() },
                    onSave = viewModel::saveTarget
                )
                TerminalState.Idle -> SetupView(
                    publicKey = publicKey,
                    hint = null,
                    onRetry = { viewModel.tryConnect() },
                    onSave = viewModel::saveTarget
                )
            }
        }
    }
}

@Composable
private fun LockedView(onUnlock: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Terminal locked",
            color = A0PocketColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Unlock with biometric or device credential to open an SSH session.",
            color = A0PocketColors.TextSecondary,
            fontSize = 13.sp
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onUnlock,
            colors = ButtonDefaults.buttonColors(
                containerColor = A0PocketColors.Primary,
                contentColor = A0PocketColors.OnPrimary
            )
        ) {
            Text("Unlock")
        }
    }
}

@Composable
private fun CenteredText(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = A0PocketColors.TextSecondary, fontSize = 13.sp)
    }
}

/** The SSH host, user and port; also on the settings screen (A9: the terminal's host). */
@Composable
internal fun TargetCard(onSave: (String, String, String) -> Boolean) {
    val saved = remember { ConfigManager.sshTarget }
    var host by remember { mutableStateOf(saved?.host ?: "") }
    var user by remember { mutableStateOf(saved?.user ?: "") }
    var port by remember { mutableStateOf(saved?.port?.toString() ?: "") }
    var problem by remember { mutableStateOf<String?>(null) }
    PocketCard(modifier = Modifier.fillMaxWidth()) {
        Text("SSH server", color = A0PocketColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("The terminal opens a shell on this computer. It can be any computer you reach with SSH.",
            color = A0PocketColors.TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        TargetField("Host name or address", host, KeyboardType.Uri) { host = it }
        TargetField("User", user, KeyboardType.Ascii) { user = it }
        TargetField("Port (often 22)", port, KeyboardType.Number) { port = it.filter(Char::isDigit).take(5) }
        problem?.let {
            Text(it, color = A0PocketColors.Error, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        PocketButton(text = "Save", onClick = {
            problem = SshTarget.problem(host, user, port)
            if (problem == null) onSave(host, user, port)
        })
    }
}

@Composable
private fun TargetField(label: String, value: String, type: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    )
}

@Composable
private fun Fingerprint(label: String, value: String) {
    Text(label, color = A0PocketColors.TextSecondary, fontSize = 12.sp)
    Text(value, color = A0PocketColors.TextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
        modifier = Modifier.padding(bottom = 8.dp))
}

/** First connect: the user checks the fingerprint against the server before anything is saved. */
@Composable
private fun HostKeyNewView(seen: KnownHostsVerifier.Seen, onTrust: () -> Unit, onCancel: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        PocketCard(modifier = Modifier.fillMaxWidth()) {
            Text("Check this server's key", color = A0PocketColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                "This is the first connection to ${seen.host}:${seen.port}. On the server, this command shows its keys:",
                color = A0PocketColors.TextSecondary, fontSize = 13.sp
            )
            Text(HOST_KEY_COMMAND, color = A0PocketColors.TextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(vertical = 8.dp))
            Fingerprint("The key the server sent (${seen.keyType}):", seen.fingerprint)
            Text("Connect only if the two are the same.", color = A0PocketColors.TextSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketButton(text = "Cancel", onClick = onCancel, quiet = true, modifier = Modifier.weight(1f))
                PocketButton(text = "They are the same", onClick = onTrust, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** A changed key never connects. The only way on is to remove the saved key on purpose. */
@Composable
private fun HostKeyChangedView(seen: KnownHostsVerifier.Seen, onForget: () -> Unit, onBack: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        PocketCard(modifier = Modifier.fillMaxWidth()) {
            Text("The server's key has changed", color = A0PocketColors.Error, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                "${seen.host}:${seen.port} sent a different key than the last time. This can mean that another " +
                    "computer is between this phone and the server. The app does not connect.",
                color = A0PocketColors.TextPrimary, fontSize = 13.sp
            )
            Spacer(Modifier.height(8.dp))
            Fingerprint("Saved key:", seen.pinned ?: "")
            Fingerprint("Key now (${seen.keyType}):", seen.fingerprint)
            Text(
                "If you know that the server got a new key (for example, after a new install), you can remove the " +
                    "saved key. The next connection then asks you to check the new key.",
                color = A0PocketColors.TextSecondary, fontSize = 13.sp
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketButton(text = "Back", onClick = onBack, modifier = Modifier.weight(1f))
                PocketButton(text = "Remove the saved key", onClick = { confirm = true }, quiet = true,
                    modifier = Modifier.weight(1f))
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Remove the saved key?") },
            text = { Text("Do this only if you are sure that the server's key changed on purpose.") },
            confirmButton = { TextButton(onClick = { confirm = false; onForget() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

private const val HOST_KEY_COMMAND = "for f in /etc/ssh/ssh_host_*_key.pub; do ssh-keygen -lf \"\$f\"; done"

@Composable
private fun SetupView(
    publicKey: String?,
    hint: String?,
    onRetry: () -> Unit,
    onSave: (String, String, String) -> Boolean
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        TargetCard(onSave)
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.terminal_setup_header),
            color = A0PocketColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.terminal_setup_body),
            color = A0PocketColors.TextSecondary,
            fontSize = 13.sp
        )
        if (hint != null) {
            Spacer(Modifier.height(12.dp))
            CardSurface(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = hint,
                    color = A0PocketColors.Warning,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        if (publicKey == null) {
            Text(
                text = stringResource(R.string.terminal_setup_generating),
                color = A0PocketColors.TextSecondary,
                fontSize = 13.sp
            )
            return@Column
        }

        val installCommand = remember(publicKey) { buildInstallCommand(publicKey) }
        CardSurface(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = publicKey,
                    color = A0PocketColors.TextPrimary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { copyToClipboard(context, publicKey, "A0 Pocket SSH key") },
                colors = ButtonDefaults.buttonColors(
                    containerColor = A0PocketColors.Primary,
                    contentColor = A0PocketColors.OnPrimary
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.terminal_setup_copy_key), fontSize = 12.sp)
            }
            Button(
                onClick = { copyToClipboard(context, installCommand, "A0 Pocket SSH install") },
                colors = ButtonDefaults.buttonColors(
                    containerColor = A0PocketColors.Primary,
                    contentColor = A0PocketColors.OnPrimary
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.terminal_setup_copy_command), fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.terminal_setup_command_header),
            color = A0PocketColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        CardSurface(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = installCommand,
                    color = A0PocketColors.TextPrimary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(
                containerColor = A0PocketColors.SurfaceVariant,
                contentColor = A0PocketColors.TextPrimary
            )
        ) {
            Text("Connect")
        }
    }
}

@Composable
internal fun ConnectedView(
    scrollback: String,
    emulator: TerminalEmulator,
    onSend: (String) -> Unit,
    onRaw: (ByteArray) -> Unit,
    onClear: () -> Unit,
    onDisconnect: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Connected to the SSH host",
                color = A0PocketColors.Success,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.weight(1f))
            val context = LocalContext.current
            TextButton(onClick = { copyToClipboard(context, scrollback, "Terminal") }, enabled = scrollback.isNotEmpty()) {
                Text("Copy all", color = A0PocketColors.TextSecondary, fontSize = 11.sp)
            }
            TextButton(onClick = onClear) {
                Text("Clear", color = A0PocketColors.TextSecondary, fontSize = 11.sp)
            }
            TextButton(onClick = onDisconnect) {
                Text("Disconnect", color = A0PocketColors.Error, fontSize = 11.sp)
            }
        }
        // The real terminal (B7): colours, full-screen programs, a long press selects with handles and Copy,
        // a tap on a web link opens it, and the pty follows its size (rotation, the keyboard)
        val context = LocalContext.current
        val links = LocalUriHandler.current
        val mods = remember { StickyModifiers() }
        var fontSp by remember { mutableFloatStateOf(ConfigManager.terminalFontSp) }
        Terminal(
            terminalEmulator = emulator,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pinchToFontSize(fontSp) { fontSp = it; ConfigManager.terminalFontSp = it },
            initialFontSize = fontSp.sp,
            keyboardEnabled = true,
            modifierManager = mods,
            onHyperlinkClick = { url ->
                if (url.startsWith("https://") || url.startsWith("http://")) runCatching { links.openUri(url) }
            },
            onPasteRequest = { clipText(context)?.let { onRaw(it.toByteArray(Charsets.UTF_8)) } }
        )
        ExtraKeys(emulator, mods)
        CommandInput(onSubmit = onSend)
    }
}

/** Ctrl and Alt from the extra-keys row: on for the next key, typed on the row or on the keyboard. */
private class StickyModifiers : ModifierManager {
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
    override fun isCtrlActive() = ctrl
    override fun isAltActive() = alt
    override fun isShiftActive() = false
    override fun clearTransients() { ctrl = false; alt = false }
    fun mask() = (if (alt) 2 else 0) or (if (ctrl) 4 else 0)
}

/** The keys a phone keyboard lacks. The emulator encodes them, so arrows work in vim and htop too. */
@Composable
private fun ExtraKeys(emulator: TerminalEmulator, mods: StickyModifiers) {
    val vtermKeys = listOf(
        Triple("Esc", "Esc", VTermKey.ESCAPE), Triple("Tab", "Tab", VTermKey.TAB),
        Triple("←", "Left", VTermKey.LEFT), Triple("↑", "Up", VTermKey.UP),
        Triple("↓", "Down", VTermKey.DOWN), Triple("→", "Right", VTermKey.RIGHT)
    )
    val keys: List<Triple<String, String, (Int) -> Unit>> =
        vtermKeys.map { (label, name, k) -> Triple(label, name, { m: Int -> emulator.dispatchKey(m, k) }) } +
            "|~/-".map { c -> Triple(c.toString(), c.toString(), { m: Int -> emulator.dispatchCharacter(m, c.code) }) }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = { mods.ctrl = !mods.ctrl }) {
            Text("Ctrl", color = if (mods.ctrl) A0PocketColors.Primary else A0PocketColors.TextSecondary, fontSize = 13.sp)
        }
        TextButton(onClick = { mods.alt = !mods.alt }) {
            Text("Alt", color = if (mods.alt) A0PocketColors.Primary else A0PocketColors.TextSecondary, fontSize = 13.sp)
        }
        keys.forEach { (label, name, send) ->
            TextButton(
                onClick = { send(mods.mask()); mods.clearTransients() },
                modifier = Modifier.semantics { contentDescription = name }
            ) {
                Text(label, color = A0PocketColors.TextSecondary, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

/** A two-finger pinch sets the terminal's text size; the size is kept for next time (B7). The library's own
 *  pinch only zooms while the fingers are down, so this watches the same gesture without taking it. */
private fun Modifier.pinchToFontSize(sp: Float, onSize: (Float) -> Unit) = pointerInput(sp) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var zoom = 1f
        var pinched = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) { zoom *= event.calculateZoom(); pinched = true }
        } while (event.changes.any { it.pressed })
        if (pinched && abs(zoom - 1f) > 0.05f) onSize((sp * zoom).coerceIn(6f, 30f))
    }
}

private fun clipText(context: Context): String? =
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.primaryClip?.getItemAt(0)?.text?.toString()

@Composable
private fun CommandInput(onSubmit: (String) -> Unit) {
    var field by remember { mutableStateOf(TextFieldValue("")) }
    val text = field.text
    CardSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 10.dp)) {
                if (text.isEmpty()) {
                    Text(
                        text = "command",
                        color = A0PocketColors.TextDisabled,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                BasicTextField(
                    value = field,
                    onValueChange = { field = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp, max = 120.dp),
                    textStyle = TextStyle(
                        color = A0PocketColors.TextPrimary,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(A0PocketColors.Primary)
                )
            }
            val clipboard = LocalContext.current.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            // Paste goes in at the cursor (over a selection) and the cursor ends after it, so typing goes on there
            IconButton(onClick = {
                clipboard?.primaryClip?.getItemAt(0)?.text?.toString()?.let { clip ->
                    val s = field.selection
                    field = TextFieldValue(text.replaceRange(s.min, s.max, clip), TextRange(s.min + clip.length))
                }
            }) {
                Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste", tint = A0PocketColors.TextSecondary)
            }
            IconButton(
                onClick = {
                    val toSend = text.trim()
                    if (toSend.isNotEmpty()) {
                        onSubmit(toSend)
                        field = TextFieldValue("")
                    }
                },
                enabled = text.isNotBlank()
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = "Run",
                    tint = if (text.isNotBlank()) A0PocketColors.Primary else A0PocketColors.TextDisabled
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String, label: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    if (clipboard != null) {
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
}

private fun buildInstallCommand(publicKey: String): String {
    return "mkdir -p ~/.ssh && chmod 700 ~/.ssh && " +
        "echo '$publicKey' >> ~/.ssh/authorized_keys && " +
        "chmod 600 ~/.ssh/authorized_keys"
}
