package io.github.king0james0.a0pocket.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.models.PocketSchedule
import io.github.king0james0.a0pocket.api.models.PocketTask
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.notices.TaskWatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The task screens on the contract's task routes (A6). Each screen's own instance reloads on resume. */
class TasksViewModel(private val api: () -> PocketApi = ChatsHub::api) : ViewModel() {

    private val _tasks = MutableStateFlow<List<PocketTask>>(emptyList())
    val tasks: StateFlow<List<PocketTask>> = _tasks.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** The last refusal or failure, as one sentence; null when the last call worked. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy.asStateFlow()

    /** One task with its prompt and last result (`task_get`), for the detail screen. */
    private val _detail = MutableStateFlow<PocketTask?>(null)
    val detail: StateFlow<PocketTask?> = _detail.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _loading.value = true
            runCatching { api().tasksList().tasks }
                .onSuccess { _tasks.value = it; _notice.value = null; TaskWatch.learn(it) }
                .onFailure { _notice.value = TaskText.refusal(it) }
            _loading.value = false
        }
    }

    fun load(taskId: String) {
        viewModelScope.launch {
            runCatching { api().taskGet(taskId).task }
                .onSuccess { _detail.value = it; _notice.value = null }
                .onFailure { _notice.value = TaskText.refusal(it) }
        }
    }

    fun runNow(task: PocketTask) = act(task) { api().taskRun(task.uuid).task }

    fun toggle(task: PocketTask) = act(task) {
        if (task.state == "disabled") api().taskEnable(task.uuid).task else api().taskDisable(task.uuid).task
    }

    fun delete(task: PocketTask, onDone: () -> Unit = {}) = act(task) {
        api().taskDelete(task.uuid)
        _tasks.value = _tasks.value.filterNot { it.uuid == task.uuid }
        onDone()
        null
    }

    fun create(name: String, prompt: String, schedule: PocketSchedule, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            runCatching { api().taskCreate(name, prompt, schedule) }
                .onSuccess { _notice.value = null; onDone(true) }
                .onFailure { _notice.value = TaskText.refusal(it); onDone(false) }
        }
    }

    /** One change at a time per task. A changed task replaces its row (and the detail) at once; then a reload. */
    private fun act(task: PocketTask, call: suspend () -> PocketTask?) {
        if (task.uuid in _busy.value || !TaskText.canChange(task)) return
        _busy.value = _busy.value + task.uuid
        viewModelScope.launch {
            runCatching { call() }
                .onSuccess { changed ->
                    _notice.value = null
                    if (changed != null) {
                        _tasks.value = _tasks.value.map { if (it.uuid == changed.uuid) changed else it }
                        if (_detail.value?.uuid == changed.uuid) load(changed.uuid)
                    }
                }
                .onFailure { _notice.value = TaskText.refusal(it) }
            _busy.value = _busy.value - task.uuid
            refresh()
        }
    }
}
