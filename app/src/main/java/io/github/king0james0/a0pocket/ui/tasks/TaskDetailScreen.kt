package io.github.king0james0.a0pocket.ui.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import java.time.Instant

/** One task (`task_get`): its prompt, schedule and last result, with the same actions as the list (A6 "read"). */
@Composable
fun TaskDetailScreen(taskId: String, onBack: () -> Unit, viewModel: TasksViewModel = viewModel()) {
    val task by viewModel.detail.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(taskId) { viewModel.load(taskId) }

    A0PocketScaffold(title = task?.name ?: "Task", onBack = onBack) { pad ->
        Column(
            modifier = Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            notice?.let { NoticeLine(it) }
            val t = task ?: return@Column
            val now = Instant.now()
            PocketCard(modifier = Modifier.fillMaxWidth()) {
                Row { Text(TaskText.schedule(t), color = A0PocketColors.TextPrimary, fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f)); StatePill(t.state) }
                t.schedule?.timezone?.takeIf { it.isNotBlank() }?.let {
                    Text("Time zone: $it", color = A0PocketColors.TextSecondary, fontSize = 12.sp)
                }
                Text("Last: ${TaskText.relative(t.lastRun, now)}   Next: ${TaskText.relative(t.nextRun, now)}",
                    color = A0PocketColors.TextSecondary, fontSize = 12.sp)
            }
            Section("Prompt", t.prompt)
            Section("Last result", t.lastResult?.ifBlank { null } ?: "No result yet. Results also come in the what-is-new list.")
            if (TaskText.canChange(t)) {
                val free = t.uuid !in busy
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (free && TaskText.canRun(t)) {
                        PocketButton(text = "Run now", onClick = { viewModel.runNow(t) }, modifier = Modifier.weight(1f))
                    }
                    if (free && t.state != "running") {
                        PocketButton(text = if (t.state == "disabled") "Turn on" else "Turn off",
                            onClick = { viewModel.toggle(t) }, quiet = true, modifier = Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(4.dp))
                PocketButton(text = "Delete", onClick = { deleting = true }, quiet = true)
            }
            if (deleting) {
                ConfirmDelete(t.name, onYes = { deleting = false; viewModel.delete(t, onDone = onBack) },
                    onNo = { deleting = false })
            }
        }
    }
}

@Composable
private fun Section(title: String, body: String?) {
    PocketCard(modifier = Modifier.fillMaxWidth()) {
        Text(title, color = A0PocketColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        SelectionContainer { Text(body ?: "", color = A0PocketColors.TextPrimary, fontSize = 13.sp) }
    }
}
