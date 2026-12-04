package io.github.king0james0.a0pocket.inbox

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.models.PocketInboxRow
import io.github.king0james0.a0pocket.api.Contract
import io.github.king0james0.a0pocket.api.FakePlugin
import io.github.king0james0.a0pocket.config.ConfigManager.ThemeMode
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewTest {
    private fun row(id: Long, kind: String = "reply", ctx: String? = "c", task: String? = null, read: Boolean = false) =
        PocketInboxRow(id, kind, ctx, task, "t", "p", 1764831601.2, read)

    @Test
    fun aReplyLeadsToItsChatAndATaskRowToItsTask() {
        assertEquals(WhatsNewText.Target.Chat("c"), WhatsNewText.target(row(1)))
        assertEquals(WhatsNewText.Target.Task("u"), WhatsNewText.target(row(2, "task_result", "c", "u")))
    }

    @Test
    fun theBadgeIsHiddenAtZeroAndCappedAt99() {
        assertNull(WhatsNewText.badge(0))
        assertEquals("7", WhatsNewText.badge(7))
        assertEquals("99+", WhatsNewText.badge(250))
    }

    @Test
    fun anUnknownStoredThemeReadsAsThePhonesOwn() {             // A9: a wrong value cannot lock anyone out
        assertEquals(ThemeMode.SYSTEM, ThemeMode.of("PURPLE"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.of(null))
        assertEquals(ThemeMode.DARK, ThemeMode.of("DARK"))
    }

    @Test
    fun theListAndItsCountComeFromTheContractExample() = runBlocking {
        val fake = FakePlugin(mapOf("inbox_list?limit=50" to (200 to Contract.example("`GET inbox_list`"))))
        val inbox = InboxRepository { PocketApi("https://a0.example.com:8443", { "ph-947d1cb1df1e923c.secret" }, fake.client) }
        inbox.reload()
        assertEquals(listOf(18L, 17L), inbox.items.value.map { it.id })
        assertEquals(1, inbox.unread.value)
    }

    @Test
    fun aRefusedDeleteShowsTheRowAgainAndSaysWhy() = runBlocking {   // CONTROL: the delete is tried, then undone
        val fake = FakePlugin(mapOf(
            "inbox_list?limit=50" to (200 to Contract.example("`GET inbox_list`")),
            "inbox_delete" to (500 to """{"ok": false, "error": {"code": "internal", "message": "It broke."}}"""),
        ))
        val inbox = InboxRepository { PocketApi("https://a0.example.com:8443", { "ph-947d1cb1df1e923c.secret" }, fake.client) }
        inbox.reload()
        inbox.delete(inbox.items.value.first())
        assertTrue(fake.seen.any { it.url.encodedPath.endsWith("inbox_delete") })
        assertEquals(listOf(18L, 17L), inbox.items.value.map { it.id })
        assertNotNull(inbox.notice.value)
    }

    private fun page(vararg rows: Pair<Long, Boolean>) = """{"ok": true, "items": [${rows.joinToString { (id, read) ->
        """{"id": $id, "kind": "alert", "context_id": null, "task_uuid": null, "title": "t", "preview": "p",
            "created_at": 1.0, "read": $read, "level": "error"}""" }}], "unread": ${rows.count { !it.second }}}"""

    @Test
    fun aPushRingsOnlyForANewUnreadRow() = runBlocking {           // B4; CONTROLS: first read, same push, count only
        val answers = mutableMapOf("inbox_list?limit=50" to (200 to page(17L to true)))
        val fake = FakePlugin(answers)
        val api = PocketApi("https://a0.example.com:8443", { "ph-947d1cb1df1e923c.secret" }, fake.client)
        val inbox = InboxRepository { api }
        var rings = 0
        val counting = launch(start = CoroutineStart.UNDISPATCHED) { inbox.rings.collect { rings++ } }
        suspend fun push(unread: Int, newestId: Long) { inbox.onPush(api, unread, newestId); yield() }   // let it count
        push(0, 17)                                                    // nothing read yet: read, no ring
        assertEquals(0 to 1, rings to fake.seen.size)
        answers["inbox_list?limit=50"] = 200 to page(18L to false, 17L to true)
        push(1, 18)
        assertEquals(1 to 2, rings to fake.seen.size)
        assertEquals("Error", WhatsNewText.kind(inbox.items.value.first()))
        push(1, 18)                                                    // the same push again: no read, no ring
        assertEquals(1 to 2, rings to fake.seen.size)
        answers["inbox_list?limit=50"] = 200 to page(18L to true, 17L to true)
        push(0, 18)                                                    // read on the web: the count drops quietly
        assertEquals(1 to 0, rings to inbox.unread.value)
        answers["inbox_list?limit=50"] = 200 to page(19L to true, 18L to true, 17L to true)
        push(0, 19)                                                    // a new row that is already read: no ring
        assertEquals(1, rings)
        counting.cancel()
    }

    /** The contract's list (18 unread, chat 9c1f...; 17 read, chat jxClhDed) and a mark that the server takes. */
    private fun marking(): Pair<FakePlugin, InboxRepository> {
        val fake = FakePlugin(mapOf(
            "inbox_list?limit=50" to (200 to Contract.example("`GET inbox_list`")),
            "inbox_mark_read" to (200 to Contract.example("`POST inbox_mark_read`")),
        ))
        return fake to InboxRepository { PocketApi("https://a0.example.com:8443", { "ph-947d1cb1df1e923c.secret" }, fake.client) }
    }

    private fun FakePlugin.marks() = seen.count { it.url.encodedPath.endsWith("inbox_mark_read") }

    @Test
    fun openingAChatWithNoUnreadRowSendsNoMark() = runBlocking {        // CONTROL: the chat with an unread row sends one
        val (fake, inbox) = marking()
        inbox.reload()
        inbox.markChatRead("jxClhDed")                                  // its only row is read already
        inbox.markChatRead("no-such-chat")
        assertEquals(0, fake.marks())
        inbox.markChatRead("9c1f2a4e-7b3d-4e8a-9f60-2d5c8b1a7e43")
        assertEquals(1, fake.marks())
        assertEquals(0, inbox.unread.value)
    }

    @Test
    fun aReadRowSendsNoMark() = runBlocking {                           // CONTROL: the unread row sends one
        val (fake, inbox) = marking()
        inbox.reload()
        inbox.markRead(inbox.items.value.single { it.id == 17L })
        assertEquals(0, fake.marks())
        inbox.markRead(inbox.items.value.single { it.id == 18L })
        assertEquals(1, fake.marks())
        assertEquals(0, inbox.unread.value)
    }
}
