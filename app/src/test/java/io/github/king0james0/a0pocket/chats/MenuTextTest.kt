package io.github.king0james0.a0pocket.chats

import io.github.king0james0.a0pocket.api.models.PocketChatInfo
import io.github.king0james0.a0pocket.api.models.PocketPresets
import io.github.king0james0.a0pocket.chats.MenuText.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** U1/U2: the gauge's numbers come from chat_info (never a fixed window), and a blocked item says why. */
class MenuTextTest {
    private fun info(window: Long? = 128000, unavailable: Map<String, String> = emptyMap(), allowed: Boolean = true) =
        PocketChatInfo(ok = true, contextId = "c", tokens = 18342, contextWindow = window, unavailable = unavailable,
            modelPreset = PocketPresets("Default", false, allowed, listOf("Default")))

    @Test
    fun theGaugeFollowsTheWindowItIsGiven() {
        Locale.setDefault(Locale.US)
        assertEquals(14, MenuText.percent(18342, 128000))
        assertEquals(29, MenuText.percent(18342, 64000))            // Q1: a smaller window, a fuller gauge
        assertEquals("18,342 of 64,000 tokens (29%)", MenuText.gauge(18342, 64000))
        assertEquals(100, MenuText.percent(200000, 128000))
        assertNull(MenuText.percent(18342, null))                   // no window (context unavailable): no gauge
        assertNull(MenuText.percent(18342, 0))
    }

    @Test
    fun theMarkSaysWorkingPausedOrNewReply() {
        val m = MenuText::mark
        assertEquals(MenuText.Mark.WORKING, m(true, false, 9, 3, false))
        assertEquals(MenuText.Mark.WORKING, m(true, false, 9, 3, true))     // the open chat still shows it works
        assertEquals(MenuText.Mark.PAUSED, m(true, true, 9, 3, false))
        assertEquals(MenuText.Mark.NEW, m(false, false, 9, 3, false))       // a reply came after the user looked
        assertEquals(MenuText.Mark.NONE, m(false, false, 9, 9, false))      // CONTROL: seen, no mark
        assertEquals(MenuText.Mark.NEW, m(false, false, 2, 9, false))       // a reset made the version smaller
        assertEquals(MenuText.Mark.NONE, m(false, false, 9, 3, true))       // the chat on screen is read
        assertEquals(MenuText.Mark.NONE, m(false, false, 4, null, false))   // not listed here yet: it starts read
        assertEquals(MenuText.Mark.WORKING, m(true, false, 4, null, false)) // ...but its work still shows
    }

    @Test
    fun aBlockedItemSaysWhyAndDeleteNeverIs() {
        val off = info(unavailable = mapOf("compact" to "Agent Zero's built-in plugin _chat_compaction is turned off"))
        assertEquals("Agent Zero's built-in plugin _chat_compaction is turned off", MenuText.blocked(Item.COMPACT, off, null))
        assertNull(MenuText.blocked(Item.RENAME, off, null))        // CONTROL: the others still run
        assertEquals(MenuText.UPDATE_PLUGIN, MenuText.blocked(Item.PIN, null, MenuText.UPDATE_PLUGIN))   // a 0.1.x plugin
        assertNull(MenuText.blocked(Item.DELETE, null, MenuText.UPDATE_PLUGIN))
        assertEquals(true, MenuText.blocked(Item.PRESET, info(allowed = false), null)?.contains("does not allow"))
        assertEquals("Unpin", MenuText.label(Item.PIN, info().copy(pinned = true)))
        assertEquals("Archive", MenuText.label(Item.ARCHIVE, info()))
    }

    @Test
    fun pinnedChatsComeFirstAndArchivedOnesLeaveTheList() {          // U3
        fun c(id: String, at: Long, pinned: Boolean = false, archived: Boolean = false) =
            io.github.king0james0.a0pocket.api.models.ChatContext(id, id, at, pinned, archived)
        val rows = listOf(c("old-pin", 1, pinned = true), c("new", 9), c("mid", 5), c("gone", 10, archived = true),
            c("gone-pin", 11, pinned = true, archived = true))
        assertEquals(listOf("old-pin", "new", "mid"), MenuText.listed(rows).map { it.id })
        assertEquals(listOf("gone-pin", "gone"), MenuText.archived(rows).map { it.id })
        assertEquals(listOf("new", "mid"), MenuText.listed(rows.map { it.copy(pinned = false) }).map { it.id }.take(2))   // CONTROL
    }

    @Test
    fun anOldPluginsPlain404IsTheUpdateSentence() {
        val plain = io.github.king0james0.a0pocket.api.PocketApiException(404, "http_404", "The server answered 404.")
        val json = io.github.king0james0.a0pocket.api.PocketApiException(404, "chat_not_found", "This chat does not exist on the server.")
        assertEquals(MenuText.UPDATE_PLUGIN, MenuText.error(plain))
        assertEquals("This chat does not exist on the server.", MenuText.error(json))   // CONTROL
    }
}
