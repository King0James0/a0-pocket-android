package io.github.king0james0.a0pocket.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.king0james0.a0pocket.R
import io.github.king0james0.a0pocket.api.models.PocketTask
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.notifications.AskForNotices
import io.github.king0james0.a0pocket.ui.notifications.BellAction
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import io.github.king0james0.a0pocket.ui.theme.a0PocketSwitchColors
import java.time.Instant

@Composable
fun TasksScreen(
    onCompose: () -> Unit,
    onOpen: (String) -> Unit,
    onMenu: () -> Unit = {},
    viewModel: TasksViewModel = viewModel()
) {
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<PocketTask?>(null) }
    AskForNotices(tasks.isNotEmpty())

    // The composer and the detail have their own ViewModel, so this list reloads each time it shows again.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    A0PocketScaffold(
        title = stringResource(R.string.tab_tasks),
        onMenu = onMenu,
        actions = {
            BellAction()
            IconButton(onClick = onCompose) {
                Icon(Icons.Outlined.Add, contentDescription = "New task", tint = A0PocketColors.Primary)
            }
        }
    ) { pad ->
        Box(modifier = Modifier.fillMaxSize().padding(pad)) {
            when {
                loading && tasks.isEmpty() -> CenteredText("Loading the tasks…")
                notice != null && tasks.isEmpty() -> CenteredText(notice ?: "")
                tasks.isEmpty() -> CenteredText("No tasks yet. Tap + to make one.")
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    notice?.let { n -> item { NoticeLine(n) } }
                    items(tasks, key = { it.uuid }) { task ->
                        TaskCard(
                            task = task,
                            busy = task.uuid in busy,
                            onOpen = { onOpen(task.uuid) },
                            onToggle = { viewModel.toggle(task) },
                            onRun = { viewModel.runNow(task) },
                            onDelete = { deleting = task }
                        )
                    }
                }
            }
        }
    }
    deleting?.let { task ->
        ConfirmDelete(task.name, onYes = { deleting = null; viewModel.delete(task) }, onNo = { deleting = null })
    }
}

@Composable
internal fun ConfirmDelete(name: String, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text("Delete “$name”?") },
        text = { Text("The task and its own chat are removed from Agent Zero. A run that is going on now stops.") },
        confirmButton = { TextButton(onClick = onYes) { Text("Delete", color = A0PocketColors.Error) } },
        dismissButton = { TextButton(onClick = onNo) { Text("Cancel") } }
    )
}

@Composable
internal fun NoticeLine(text: String) {
    Text(text, color = A0PocketColors.Error, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun CenteredText(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = A0PocketColors.TextSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun TaskCard(
    task: PocketTask,
    busy: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onRun: () -> Unit,
    onDelete: () -> Unit
) {
    val now = Instant.now()
    PocketCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(task.name, color = A0PocketColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(TaskText.schedule(task), color = A0PocketColors.TextSecondary, fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace)
            }
            StatePill(task.state)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Last: ${TaskText.relative(task.lastRun, now)}   Next: ${TaskText.relative(task.nextRun, now)}",
            color = A0PocketColors.TextSecondary, fontSize = 12.sp
        )
        if (TaskText.canChange(task)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = task.state != "disabled",
                    enabled = !busy && task.state != "running",
                    onCheckedChange = { onToggle() },
                    colors = a0PocketSwitchColors()
                )
                Spacer(Modifier.size(8.dp))
                Text(if (task.state == "disabled") "Off" else "On", color = A0PocketColors.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                val canRun = !busy && TaskText.canRun(task)
                IconButton(onClick = onRun, enabled = canRun) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = "Run now",
                        tint = if (canRun) A0PocketColors.Primary else A0PocketColors.TextDisabled)
                }
                IconButton(onClick = onDelete, enabled = !busy) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete task", tint = A0PocketColors.Error)
                }
            }
        } else {
            Text("Made by another plugin: the phone only shows it.", color = A0PocketColors.TextSecondary,
                fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        task.lastResultPreview.trim().takeIf { it.isNotEmpty() }?.let {
            Text(it, color = A0PocketColors.TextSecondary, fontSize = 12.sp, maxLines = 3,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
internal fun StatePill(state: String) {
    val (bg, fg) = when (state) {
        "running" -> A0PocketColors.Primary to A0PocketColors.OnPrimary
        "error" -> A0PocketColors.Error to A0PocketColors.OnPrimary
        else -> A0PocketColors.SurfaceVariant to A0PocketColors.TextSecondary
    }
    val word = when (state) {
        "idle" -> "Waiting"
        "running" -> "Running"
        "disabled" -> "Off"
        "error" -> "Error"
        else -> state
    }
    Box(
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(word, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
