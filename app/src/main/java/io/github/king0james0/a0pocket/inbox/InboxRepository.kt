package io.github.king0james0.a0pocket.inbox

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.models.PocketInboxRow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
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

    private val _rings = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** One item per push that brought a NEW unread row: the bell shakes and the sound plays (B4). */
    val rings: SharedFlow<Unit> = _rings
    /** The newest row id this phone has read from the server; null until a read worked. */
    private var newest: Long? = null

    fun show() { _open.value = true }
    fun hide() { _open.value = false }

    suspend fun refresh(api: PocketApi) {
        val page = api.inboxList()
        _items.value = page.items
        _unread.value = page.unread
        newest = maxOf(newest ?: 0, page.items.maxOfOrNull { it.id } ?: 0)
    }

    /**
     * The socket's `inbox` event (CONTRACT 1.1). A newer row than the newest this phone has seen reads the list
     * and rings when one of the new rows is unread; a changed count alone reads the list quietly. Before the
     * first good read there is nothing to compare with, so it reads quietly.
     */
    suspend fun onPush(api: PocketApi, unread: Int, newestId: Long) {
        val known = newest
        if (known != null && newestId <= known && unread == _unread.value) return
        runCatching { refresh(api) }.onSuccess {
            if (known != null && newestId > known && _items.value.any { it.id > known && !it.read }) _rings.tryEmit(Unit)
        }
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
