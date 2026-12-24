package io.github.king0james0.a0pocket.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import io.github.king0james0.a0pocket.lite.ChatGpt
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.lite.LiteModel.Kind
import io.github.king0james0.a0pocket.lite.PhoneModel
import io.github.king0james0.a0pocket.ui.chats.Progress
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The words of the setup page that are not in the code's logic: where a key comes from, and the plan credits. */
object LiteModelText {
    const val COST = "An API key spends real money at your provider. The app shows the tokens used. Your provider's bill is the truth."

    const val PICTURES = "A0 Lite can make real pictures with a key from Google or OpenAI. Each picture costs money there. " +
        "Without a key it draws simple pictures with code."

    /** T1: what a web search and a written-out voice note cost, from the providers' own pages on 2026-12-21. */
    fun price(kind: Kind): String? = when (kind) {
        Kind.OPENAI -> "A0 Lite can search the web at OpenAI: \$10 for 1,000 searches, plus tokens. OpenAI writes out your voice notes: \$0.0045 a minute."
        Kind.CHATGPT -> "A0 Lite can search the web at OpenAI, if your plan allows it. Searches count against your plan's usage limits."
        Kind.CLAUDE -> "A0 Lite can search the web at Anthropic: \$10 for 1,000 searches, plus tokens."
        Kind.GEMINI -> "A0 Lite can search the web at Google: with Gemini 3 and newer, 5,000 searches a month are free, then \$14 for 1,000. " +
            "A voice note or a video uses tokens."
        Kind.GROK, Kind.OWN -> "This provider has no web search in A0 Lite."
        Kind.PHONE -> null
    }

    /** The plan-credit steps as the providers' own pages gave them on 2026-12-20 (PROGRESS, Stage 10 L3). */
    fun hint(kind: Kind): String = when (kind) {
        Kind.CLAUDE -> "Make a key at platform.claude.com. Claude Max, Ultra and Team plans include monthly API credits: " +
            "on claude.ai in a web browser, open Settings > Billing and link a Claude Console organization in the API " +
            "credits section. Then make the key in that organization."
        Kind.OPENAI -> "Make a key at platform.openai.com."
        Kind.CHATGPT -> "Uses your ChatGPT Plus or Pro plan instead of an API key. What A0 Lite does counts against your " +
            "plan's usage limits, which ChatGPT shares among all the apps you allow."
        Kind.GEMINI -> "Make a key at aistudio.google.com. Google AI Pro and Ultra plans include monthly Google Cloud " +
            "credits for the Gemini API: in AI Studio, set up prepaid billing (a first deposit, usually \$5), then apply " +
            "the credits on your Google Developer Program benefits page."
        Kind.GROK -> "Make a key at console.x.ai."
        Kind.OWN -> "A server that speaks OpenAI's chat-completions API (vLLM, llama.cpp, LM Studio, Ollama and others), " +
            "reached by an https:// address. A key is needed only if your server asks for one."
        Kind.PHONE -> "A small model that runs on this phone. No key, no bill, and it works with no network. It is slower " +
            "than an online model and makes more mistakes."
    }

    fun entry(e: PhoneModel.Entry) = "${e.name}. Tested. Download: ${e.bytes / 1_000_000} MB. Needs ${(e.memory + 999_999_999) / 1_000_000_000} GB " +
        "of memory. Licence: ${e.licence}."
    fun size(e: PhoneModel.Entry) = "This downloads ${e.bytes / 1_000_000} MB. Use Wi-Fi if your mobile data is limited."
    const val TOO_BIG = "This phone does not have enough memory for a phone model."
}

/**
 * L5: the model A0 Lite uses. "Test" asks the provider for its list of models (no tokens spent) and shows PASS or the
 * provider's own error; "Save" keeps the choice sealed (only after a PASS); "Reset" clears what was typed and keeps
 * nothing; "Remove key" deletes the kept choice.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiteModelScreen(onBack: () -> Unit) {
    val saved by LiteModel.saved.collectAsStateWithLifecycle()
    val all by LiteModel.kept.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun kept(kind: Kind) = all.find { it.kind == kind }                          // U3: each kind keeps its own choice
    var kind by remember { mutableStateOf(saved?.kind ?: Kind.CLAUDE) }
    var address by remember { mutableStateOf(kept(Kind.OWN)?.url.orEmpty()) }
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(saved?.model.orEmpty()) }
    var found by remember { mutableStateOf(emptyList<String>()) }
    var listOpen by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }     // PASS or not, and the sentence
    var passed by remember { mutableStateOf<Triple<Kind, String, String>?>(null) } // what the last PASS tested
    var testing by remember { mutableStateOf(false) }
    var cert by remember { mutableStateOf(kept(Kind.OWN)?.cert.orEmpty()) }   // X1: the trusted one
    var offered by remember { mutableStateOf<String?>(null) }                                        // the one that waits for the user's word

    val keptKey = kept(kind)?.key
    val keyboard = LocalSoftwareKeyboardController.current       // closed by Test and Save: it hid their result line
    fun keyInUse() = key.trim().ifEmpty { keptKey.orEmpty() }

    fun test() {
        keyboard?.hide()
        val url = LiteModel.address(kind, address).getOrElse { result = false to it.message.orEmpty(); return }
        val k = keyInUse()
        if (k.isEmpty() && kind != Kind.OWN && kind != Kind.CHATGPT) { result = false to "Paste the API key from ${kind.label}."; return }
        val k0 = kind
        val pin = if (k0 == Kind.OWN) cert else ""
        testing = true
        result = null; offered = null
        scope.launch {
            runCatching { LiteModel.offered(LiteModel.Choice(k0, url, "", k, pin)) }.onSuccess { list ->
                found = list
                if (model.isBlank() && list.size == 1) model = list[0]
                val m = model.trim()
                passed = Triple(k0, url, k)
                result = when {
                    m.isNotEmpty() && m in list -> true to "PASS: ${k0.label} answered. Model: $m."
                    m.isNotEmpty() -> true to "PASS: ${k0.label} answered, but its list has no model named $m. Choose one below, or keep it if you know it is right."
                    list.isEmpty() -> true to "PASS: ${k0.label} answered, with an empty model list. Type the model's name."
                    else -> true to "PASS: ${k0.label} answered and offers ${list.size} models. Choose one below."
                }
            }.onFailure {
                passed = null
                offered = LiteModel.untrusted(it)?.cert
                result = false to if (it is ChatGpt.Refused) it.message.orEmpty() else LiteModel.problem(k0, url, it)
            }
            testing = false
        }
    }

    fun save() {
        keyboard?.hide()
        val url = LiteModel.address(kind, address).getOrElse { result = false to it.message.orEmpty(); return }
        val k = keyInUse()
        when {
            passed != Triple(kind, url, k) -> result = false to "Press Test first. Save keeps only what passed the test."
            model.isBlank() -> result = false to "Choose a model first."
            else -> {
                LiteModel.save(LiteModel.Choice(kind, url, model.trim(), k, if (kind == Kind.OWN) cert else ""))
                key = ""
                result = true to "Saved. A0 Lite uses ${model.trim()} from ${kind.label}."
                scope.launch { runCatching { LiteLink.restart() } }
            }
        }
    }

    A0PocketScaffold(title = "Model for A0 Lite", onBack = onBack) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PocketCard(Modifier.fillMaxWidth()) {
                Text(saved?.let { "In use: ${it.kind.label}, ${it.model}." } ?: "No model is set. A0 Lite needs one.",
                    color = A0PocketColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("A0 Lite on this phone sends your chat to the model you choose here.",
                    color = A0PocketColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Kind.entries.filter { it != Kind.PHONE || PhoneModel.available(context) }.forEach { k ->
                        FilterChip(selected = kind == k, label = { Text(k.label, maxLines = 1, softWrap = false) },
                            onClick = { if (k != kind) { kind = k; found = emptyList(); result = null; offered = null; passed = null; model = kept(k)?.model.orEmpty() } })
                    }
                }
                Text(LiteModelText.hint(kind), color = A0PocketColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
                if (kind == Kind.OWN) {
                    OutlinedTextField(value = address, onValueChange = { address = it; passed = null; cert = ""; offered = null }, singleLine = true,
                        label = { Text("Address") }, placeholder = { Text("https://host/v1") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
                    if (LiteModel.isLocalHttp(address))
                        Text(LiteModel.LOCAL_OPEN, color = A0PocketColors.Warning, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    else if (address.trim().startsWith("http://", ignoreCase = true) && !address.trim().equals("http://127.0.0.1:", ignoreCase = true))
                        Text(LiteModel.HTTP_REFUSED, color = A0PocketColors.Error, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                }
                if (kind == Kind.PHONE) PhoneModels(inUse = saved?.takeIf { it.kind == Kind.PHONE }?.model) { e ->
                    if (e == null) LiteModel.remove(Kind.PHONE) else LiteModel.save(LiteModel.Choice(Kind.PHONE, "", e.name, ""))
                    result = true to if (e == null) "The model is deleted. A0 Lite has no model now." else "Saved. A0 Lite uses ${e.name} on this phone."
                    scope.launch { runCatching { LiteLink.restart() } }
                }
                else if (kind == Kind.CHATGPT) ChatGptAccount(onResult = { result = it; passed = null })
                else {
                    OutlinedTextField(value = key, onValueChange = { key = it; passed = null }, singleLine = true,
                        label = { Text(if (kind == Kind.OWN) "API key (if your server needs one)" else "API key") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    if (keptKey != null) Text("A key is kept for ${kind.label}. Leave this empty to use it.",
                        color = A0PocketColors.TextSecondary, fontSize = 12.sp)
                }
                if (kind != Kind.PHONE) OutlinedTextField(value = model, onValueChange = { model = it }, singleLine = true, label = { Text("Model") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                if (found.isNotEmpty()) Box {
                    TextButton(onClick = { listOpen = true }) { Text("Choose from the list (${found.size})") }
                    DropdownMenu(expanded = listOpen, onDismissRequest = { listOpen = false }) {
                        found.forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { model = m; listOpen = false }) }
                    }
                }
                if (kind != Kind.PHONE) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketButton(text = if (testing) "Testing..." else "Test", onClick = { if (!testing) test() }, modifier = Modifier.weight(1f))
                    PocketButton(text = "Save", onClick = { if (!testing) save() }, modifier = Modifier.weight(1f))
                    PocketButton(text = "Reset", quiet = true, modifier = Modifier.weight(1f), onClick = {
                        address = ""; cert = ""; offered = null; key = ""; model = ""; found = emptyList(); result = null; passed = null
                    })
                }
                result?.let { (ok, text) ->
                    Text(text, color = if (ok) A0PocketColors.Success else A0PocketColors.Error, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
                offered?.let { c ->                                          // X1: on the page, no pop-up
                    PocketButton(text = "Trust this certificate", quiet = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        onClick = { cert = c; test() })
                }
                val plan = kind == Kind.CHATGPT                             // L6: a plan has no key; Sign out ends the sign-in
                if (kept(kind) != null && kind != Kind.PHONE) PocketButton(text = if (plan) "Stop using the plan" else "Remove key", quiet = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = {
                    val used = saved?.kind == kind
                    LiteModel.remove(kind)
                    key = ""; passed = null
                    result = true to (if (plan) "A0 Lite no longer uses your ChatGPT plan." else "The key is removed.") +
                        if (!used) "" else if (plan) " It has no model now." else " A0 Lite has no model now."
                    scope.launch { runCatching { LiteLink.restart() } }        // also when another model is in use: pictures may use this key
                })
            }
            if (kind != Kind.PHONE) Text(LiteModelText.COST, color = A0PocketColors.TextPrimary, fontSize = 13.sp)
            LiteModelText.price(kind)?.let { Text(it, color = A0PocketColors.TextPrimary, fontSize = 13.sp) }
            Pictures()
        }
    }
}

/**
 * G1: the key for real pictures. "Test" asks for the company's model list (no cost) and keeps the key when that passes. With a
 * Google or OpenAI key on this page already, nothing needs to be typed (LiteModel.picturesBy).
 */
@Composable
internal fun Pictures() {
    val pictures by LiteModel.pictures.collectAsStateWithLifecycle()
    val saved by LiteModel.saved.collectAsStateWithLifecycle()
    val all by LiteModel.kept.collectAsStateWithLifecycle()
    val by = remember(pictures, saved, all) { LiteModel.picturesBy() }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var kind by remember { mutableStateOf(by?.kind ?: LiteModel.PAINTERS[0]) }
    var key by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun keep(new: LiteModel.Pictures) {
        LiteModel.savePictures(new)
        scope.launch { runCatching { LiteLink.restart() } }                   // the tool is there from A0 Lite's next start
    }
    fun test() {
        keyboard?.hide()
        val k = key.trim().ifEmpty { by?.takeIf { it.kind == kind }?.key.orEmpty() }
        if (k.isEmpty()) { result = false to "Paste the API key from ${kind.company}."; return }
        val choice = LiteModel.Choice(kind, LiteModel.address(kind, "").getOrThrow(), "", k)
        testing = true; result = null
        scope.launch {
            runCatching { LiteModel.offered(choice) }
                .onSuccess {
                    if (key.isNotBlank()) keep(pictures.copy(own = choice))
                    key = ""
                    result = true to "PASS: ${choice.kind.company} answered. A0 Lite can make pictures now."
                }
                .onFailure { result = false to LiteModel.problem(choice.kind, choice.url, it) }
            testing = false
        }
    }

    PocketCard(Modifier.fillMaxWidth()) {
        Text("Pictures", color = A0PocketColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(LiteModelText.PICTURES, color = A0PocketColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
        by?.let { Text("In use: your ${it.kind.company} key.", color = A0PocketColors.TextPrimary, fontSize = 13.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiteModel.PAINTERS.forEach { k ->
                FilterChip(selected = kind == k, label = { Text(k.company, maxLines = 1, softWrap = false) }, onClick = { kind = k; result = null })
            }
        }
        OutlinedTextField(value = key, onValueChange = { key = it }, singleLine = true, label = { Text("${kind.company} key for pictures") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false), modifier = Modifier.fillMaxWidth())
        PocketButton(text = if (testing) "Testing the key..." else "Test the key", onClick = { if (!testing) test() }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        result?.let { (ok, text) ->
            Text(text, color = if (ok) A0PocketColors.Success else A0PocketColors.Error, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        }
        if (pictures.own != null) PocketButton(text = "Remove the picture key", quiet = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = {
            keep(LiteModel.Pictures())
            result = true to "The picture key is removed."
        })
        if (by != null && pictures.always == by.kind) {
            Text("Pictures are made without asking.", color = A0PocketColors.Warning, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            PocketButton(text = "Ask again", quiet = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = { LiteModel.savePictures(pictures.copy(always = null)) })
        }
    }
}

/** X2: the models that fit this phone, each with its download; [onUse] gets the one to use, or null after the one in use was deleted. */
@Composable
internal fun PhoneModels(inUse: String?, list: List<PhoneModel.Entry> = PhoneModel.LIST, onUse: (PhoneModel.Entry?) -> Unit) {
    val context = LocalContext.current
    val download by PhoneModel.download.collectAsStateWithLifecycle()
    val problem by PhoneModel.problem.collectAsStateWithLifecycle()
    var deleted by remember { mutableStateOf(0) }                            // reads the folder again after a delete
    val fitting = remember(list) { PhoneModel.fitting(context, list) }
    Text("Download a phone model", color = A0PocketColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
    if (fitting.isEmpty()) Text(LiteModelText.TOO_BIG, color = A0PocketColors.TextSecondary, fontSize = 13.sp)
    fitting.forEach { e ->
        val here = remember(download, deleted) { PhoneModel.file(context, e).isFile }
        Text(LiteModelText.entry(e), color = A0PocketColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        val now = download?.takeIf { it.file == e.file }
        when {
            now != null -> {
                Progress(now.got, now.total, "Downloading", A0PocketColors.TextPrimary, Modifier.fillMaxWidth().padding(top = 8.dp))
                PocketButton(text = "Cancel", quiet = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = { PhoneModel.cancel() })
            }
            here -> Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketButton(text = if (inUse == e.name) "In use" else "Use this model", modifier = Modifier.weight(1f), onClick = { if (inUse != e.name) onUse(e) })
                PocketButton(text = "Delete the model", quiet = true, modifier = Modifier.weight(1f), onClick = {
                    PhoneModel.file(context, e).delete(); deleted++
                    if (inUse == e.name) onUse(null)
                })
            }
            else -> {
                Text(LiteModelText.size(e), color = A0PocketColors.TextSecondary, fontSize = 12.sp)
                PocketButton(text = "Download", modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = { PhoneModel.download(context.applicationContext, e) })
            }
        }
    }
    problem?.let { Text(it, color = A0PocketColors.Error, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
}

/** L6: the ChatGPT account:"Continue with ChatGPT" (OpenAI's own button words), or who is signed in, Sign out and Manage usage. */
@Composable
private fun ChatGptAccount(onResult: (Pair<Boolean, String>) -> Unit) {
    val account by ChatGpt.account.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf(false) }
    val a = account
    if (a != null && a.signedIn && a.plan) {
        Text("Signed in to ChatGPT${if (a.email.isNotEmpty()) " as ${a.email}" else ""}.", color = A0PocketColors.TextPrimary,
            fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PocketButton(text = "Manage usage", quiet = true, modifier = Modifier.weight(1f), onClick = { ChatGpt.open(context, ChatGpt.USAGE) })
            PocketButton(text = "Sign out", quiet = true, modifier = Modifier.weight(1f), onClick = {
                scope.launch {
                    val confirmed = withContext(Dispatchers.IO) { runCatching { ChatGpt.signOut() }.getOrDefault(false) }
                    onResult(true to if (confirmed) "Signed out of ChatGPT." else
                        "Signed out on this phone. OpenAI did not confirm the end of the session: you can disconnect A0 Pocket in ChatGPT's settings.")
                }
            })
        }
    } else {
        PocketButton(text = if (waiting) "Waiting for the browser..." else "Continue with ChatGPT", modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = {
            if (waiting) return@PocketButton
            waiting = true
            scope.launch {
                runCatching { ChatGpt.signIn(context) }
                    .onSuccess { onResult(true to "Signed in to ChatGPT${if (it.email.isNotEmpty()) " as ${it.email}" else ""}. Now press Test.") }
                    .onFailure { onResult(false to ChatGpt.problem(it)) }
                waiting = false
            }
        })
    }
}
