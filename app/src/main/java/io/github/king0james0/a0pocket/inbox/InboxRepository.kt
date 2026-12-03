package io.github.king0james0.a0pocket.inbox

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.models.PocketInboxRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The what-is-new list of THIS phone (CONTRACT, P4): read on every open, before the live line. */
class InboxRepository {
    private val _items = MutableStateFlow<List<PocketInboxRow>>(emptyList())
    val items: StateFlow<List<PocketInboxRow>> = _items
    private val _unread = MutableStateFlow(0)
    val unread: StateFlow<Int> = _unread

    suspend fun refresh(api: PocketApi) {
        val page = api.inboxList()
        _items.value = page.items
        _unread.value = page.unread
    }

    suspend fun markRead(api: PocketApi, ids: List<Long>) {
        api.inboxMarkRead(ids = ids)
        refresh(api)
    }

    suspend fun delete(api: PocketApi, ids: List<Long>) {
        api.inboxDelete(ids = ids)
        refresh(api)
    }

    suspend fun deleteAll(api: PocketApi) {
        api.inboxDelete(all = true)
        refresh(api)
    }
}
