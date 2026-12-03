package io.github.king0james0.a0pocket.inbox

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.models.PocketInboxRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The what-is-new list of THIS phone (CONTRACT, P4; A8): read on every open, before the live line, and
 * each time the list opens. A change shows at once and is undone when the server refuses it.
 */
class InboxRepository(private val api: () -> PocketApi? = { null }) {
    private val _items = MutableStateFlow<List<PocketInboxRow>>(emptyList())
    val items: StateFlow<List<PocketInboxRow>> = _items
    private val _unread = MutableStateFlow(0)
    val unread: StateFlow<Int> = _unread
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open

    fun show() { _open.value = true }
    fun hide() { _open.value = false }

    suspend fun refresh(api: PocketApi) {
        val page = api.inboxList()
        _items.value = page.items
        _unread.value = page.unread
    }

    suspend fun reload() = call { refresh(it) }

    suspend fun markRead(row: PocketInboxRow) {
        if (row.read) return
        local(_items.value.map { if (it.id == row.id) it.copy(read = true) else it })
        call { it.inboxMarkRead(ids = listOf(row.id)) }
    }

    suspend fun markAllRead() {
        local(_items.value.map { it.copy(read = true) })
        call { it.inboxMarkRead(all = true) }
    }

    /** CONTRACT: "send it when the app opens the chat". */
    suspend fun markChatRead(contextId: String) {
        if (_items.value.none { it.contextId == contextId && !it.read }) return
        local(_items.value.map { if (it.contextId == contextId) it.copy(read = true) else it })
        call { it.inboxMarkRead(contextId = contextId) }
    }

    suspend fun delete(row: PocketInboxRow) {
        local(_items.value.filterNot { it.id == row.id })
        call { it.inboxDelete(ids = listOf(row.id)) }
    }

    suspend fun deleteAll() {
        local(emptyList())
        call { it.inboxDelete(all = true) }
    }

    /** The unread count follows the rows on this page; the server's own count comes with the next read. */
    private fun local(rows: List<PocketInboxRow>) {
        val hiddenUnread = (_unread.value - _items.value.count { !it.read }).coerceAtLeast(0)
        _items.value = rows
        _unread.value = hiddenUnread + rows.count { !it.read }
    }

    /** A failure says so and reads the list again, so a refused change shows its row again. */
    private suspend fun call(block: suspend (PocketApi) -> Unit) {
        val a = api() ?: return
        runCatching { block(a) }
            .onSuccess { _notice.value = null }
            .onFailure { e ->
                _notice.value = e.message ?: e.javaClass.simpleName
                runCatching { refresh(a) }
            }
    }
}
