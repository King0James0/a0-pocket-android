package io.github.king0james0.a0pocket.ui.setup

import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.king0james0.a0pocket.BuildConfig
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.pairing.Pairing
import io.github.king0james0.a0pocket.pairing.ServerStore
import io.github.king0james0.a0pocket.qr.QrScannerActivity
import io.github.king0james0.a0pocket.ui.components.LargeTitle
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import io.github.king0james0.a0pocket.ui.theme.PocketTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** One pair call at a time; it lives through a screen turn, so a used code is never lost half-way. */
class PairViewModel : ViewModel() {
    sealed interface State {
        data object Idle : State
        data object Busy : State
        data class Failed(val sentence: String) : State
        data object Paired : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private val http = OkHttpClient()

    fun pair(url: String, code: String) {
        if (_state.value == State.Busy) return
        val target = Pairing.url(url).mapCatching { u -> Pairing.Target(u, Pairing.code(code).getOrThrow()) }
        target.onFailure { _state.value = State.Failed(Pairing.problem(it)); return }
        pair(target.getOrThrow())
    }

    fun pair(target: Pairing.Target) {
        if (_state.value == State.Busy) return
        _state.value = State.Busy
        viewModelScope.launch {
            runCatching { Pairing.pair(target, http, Build.MODEL ?: "Android phone", BuildConfig.VERSION_NAME, ServerStore::save) }
                .onSuccess {
                    Live.line.stop()
                    Live.line.onForeground()
                    _state.value = State.Paired
                }
                .onFailure { _state.value = State.Failed(Pairing.problem(it)) }
        }
    }

    fun failed(sentence: String) { _state.value = State.Failed(sentence) }
}

/**
 * A3: "Scan the code" ([scan] = true: the camera opens first) and "Type the code". A refused code shows the
 * server's own sentence. On success the app opens on its main screen.
 */
@Composable
fun PairScreen(scan: Boolean, onPaired: () -> Unit, vm: PairViewModel = viewModel()) = PocketTheme {
    val c = LocalPocket.current
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    var url by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var scanned by rememberSaveable { mutableStateOf(false) }

    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val raw = result.data?.getStringExtra(QrScannerActivity.EXTRA_RAW_RESULT)
        if (result.resultCode != Activity.RESULT_OK || raw == null) return@rememberLauncherForActivityResult
        Pairing.qr(raw)
            .onSuccess { url = it.url; code = it.code; vm.pair(it) }
            .onFailure { vm.failed(Pairing.problem(it)) }
    }
    fun openScanner() = scanner.launch(Intent(context, QrScannerActivity::class.java))

    LaunchedEffect(Unit) { if (scan && !scanned) { scanned = true; openScanner() } }
    LaunchedEffect(state) { if (state == PairViewModel.State.Paired) onPaired() }

    Column(
        Modifier.fillMaxSize().background(c.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = PocketSize.gutter),
        verticalArrangement = Arrangement.spacedBy(PocketSize.gap),
    ) {
        LargeTitle("Pair this phone")
        Text("Open the A0 Pocket page in Agent Zero's Plugins list. Scan its code, or type its address and code.",
            style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
        PocketCard(Modifier.fillMaxWidth()) {
            Field("Address", url, "https://your-server:port", KeyboardType.Uri) { url = it }
            Field("Code", code, "ABCD-EFGH", KeyboardType.Ascii) { code = it }
        }
        when (val s = state) {
            PairViewModel.State.Busy -> Text("Pairing...", color = c.textSecondary)
            is PairViewModel.State.Failed -> Text(s.sentence, color = c.danger)
            else -> {}
        }
        PocketButton("Pair", { vm.pair(url, code) }, Modifier.fillMaxWidth())
        PocketButton("Scan the code", { openScanner() }, Modifier.fillMaxWidth(), quiet = true)
    }
}

@Composable
private fun Field(label: String, value: String, hint: String, type: KeyboardType, onChange: (String) -> Unit) {
    val c = LocalPocket.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text(hint, color = c.textSecondary) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false,
            capitalization = if (type == KeyboardType.Ascii) KeyboardCapitalization.Characters else KeyboardCapitalization.None),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = c.text, unfocusedTextColor = c.text),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    )
}
