package io.github.king0james0.a0pocket.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.king0james0.a0pocket.lite.LiteMemory
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** The Memory page's words (James's text, 2026-12-22). */
object MemoryText {
    const val TOP = "A0 Lite reads these lines at the start of each chat. They go to your model's provider with the chat. " +
        "Do not write passwords or keys here."
    const val EMPTY = "Nothing yet. Tell A0 Lite \"remember that ...\", or add a line here."
    const val ALL = "Forget everything? A0 Lite forgets all these lines. This cannot be undone."
}

/** K2: what A0 Lite remembers ([LiteMemory]): a tap on a line changes or deletes it. */
@Composable
fun MemoryScreen(onBack: () -> Unit) {
    val file = LiteMemory.file(LocalContext.current)
    val scope = rememberCoroutineScope()
    var lines by remember { mutableStateOf<List<LiteMemory.Line>?>(null) }
    var open by remember { mutableStateOf<LiteMemory.Line?>(null) }               // the line in the box; NEW = a new one
    var all by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    /** Does [work] on the file and reads it again; true closes the box. */
    fun work(work: () -> Unit) {
        scope.launch {
            problem = withContext(Dispatchers.IO) {
                try { work(); null } catch (e: LiteMemory.Refused) { e.message } catch (_: IOException) { "The phone could not save this." }
            }
            lines = withContext(Dispatchers.IO) { LiteMemory.lines(file) }
            if (problem == null) { open = null; all = false }
        }
    }
    // a chat may have changed it while the page was away
    LifecycleResumeEffect(Unit) {
        scope.launch { lines = withContext(Dispatchers.IO) { LiteMemory.lines(file) } }
        onPauseOrDispose { }
    }

    A0PocketScaffold(title = "Memory", onBack = onBack) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(vertical = 8.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(MemoryText.TOP, color = A0PocketColors.TextSecondary, fontSize = 13.sp)
            val shown = lines
            if (shown != null && shown.isEmpty()) Text(MemoryText.EMPTY, color = A0PocketColors.TextPrimary, fontSize = 15.sp)
            shown?.forEach { line ->
                PocketCard(Modifier.fillMaxWidth().clickable { problem = null; open = line }) {
                    Text(line.text, color = A0PocketColors.TextPrimary, fontSize = 15.sp)
                    if (line.date.isNotEmpty()) Text(line.date, color = A0PocketColors.TextSecondary, fontSize = 12.sp)
                }
            }
            PocketButton(text = "Add", onClick = { problem = null; open = NEW }, modifier = Modifier.fillMaxWidth())
            if (!shown.isNullOrEmpty()) PocketButton(text = "Forget everything", onClick = { problem = null; all = true }, quiet = true,
                modifier = Modifier.fillMaxWidth())
        }
    }

    open?.let { line ->
        var text by remember(line) { mutableStateOf(line.text) }
        AlertDialog(
            onDismissRequest = { open = null },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Memory") }, maxLines = 6, modifier = Modifier.fillMaxWidth())
                    problem?.let { Text(it, color = A0PocketColors.Error, fontSize = 13.sp) }
                }
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = { work { LiteMemory.change(file, line.takeIf { it != NEW }, text) } }) { Text("Save") }
            },
            dismissButton = {
                if (line != NEW) TextButton(onClick = { work { LiteMemory.delete(file, line) } }) { Text("Delete", color = A0PocketColors.Error) }
                TextButton(onClick = { open = null }) { Text("Cancel") }
            },
        )
    }
    if (all) AlertDialog(
        onDismissRequest = { all = false },
        text = { Text(MemoryText.ALL) },
        confirmButton = { TextButton(onClick = { work { LiteMemory.clear(file) } }) { Text("Forget everything", color = A0PocketColors.Error) } },
        dismissButton = { TextButton(onClick = { all = false }) { Text("Cancel") } },
    )
}

private val NEW = LiteMemory.Line("", "")
