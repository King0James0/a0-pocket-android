package io.github.king0james0.a0pocket.chats

import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.ChatContext
import io.github.king0james0.a0pocket.api.models.PocketChatInfo
import io.github.king0james0.a0pocket.api.models.PocketProject
import java.text.NumberFormat

/** The words and numbers of the open chat's gauge and menu (plan U1, U2). No Android here: unit tests read it. */
object MenuText {
    const val UPDATE_PLUGIN = "Update the A0 Pocket plugin in Agent Zero to 0.2.0 or newer to use this."

    /** A 0.1.x plugin has no menu route: Agent Zero answers a plain 404 (no JSON code), so the sentence says what to update. */
    fun error(e: Throwable): String =
        if (e is PocketApiException && e.status == 404 && e.code == "http_404") UPDATE_PLUGIN else e.message ?: "It did not work."

    /** How full the context window is, 0-100, or null when there is nothing to show (no window, an old plugin). */
    fun percent(tokens: Long?, window: Long?): Int? {
        if (tokens == null || window == null || window <= 0) return null
        return ((tokens * 100 + window / 2) / window).coerceIn(0, 100).toInt()
    }

    /** The gauge's tap: "18,342 of 128,000 tokens (14%)". */
    fun gauge(tokens: Long, window: Long): String {
        val f = NumberFormat.getIntegerInstance()
        return "${f.format(tokens)} of ${f.format(window)} tokens (${percent(tokens, window)}%)"
    }

    /** The menu items, in the plan's order, with the feature `chat_info.unavailable` names (null = never off). */
    enum class Item(val feature: String?) {
        RENAME("rename"), PIN("pin"), ARCHIVE(null), COMPACT("compact"), PROFILE(null), PRESET("model_preset"), DELETE(null)
    }

    fun label(item: Item, info: PocketChatInfo?): String = when (item) {
        Item.RENAME -> "Rename"
        Item.PIN -> if (info?.pinned == true) "Unpin" else "Pin to top"
        Item.ARCHIVE -> if (info?.archived == true) "Unarchive" else "Archive"
        Item.COMPACT -> "Compact"
        Item.PROFILE -> "Agent profile"
        Item.PRESET -> "Model preset"
        Item.DELETE -> "Delete"
    }

    /**
     * Why an item cannot run now, or null when it can. [infoError] is the sentence of a failed `chat_info` (for a
     * 0.1.x plugin, the update sentence); Delete needs no `chat_info`, so it works with any plugin.
     */
    fun blocked(item: Item, info: PocketChatInfo?, infoError: String?): String? {
        if (item == Item.DELETE) return null
        if (info == null) return infoError ?: "Reading the chat. Try again in a moment."
        item.feature?.let { f -> info.unavailable[f]?.let { return it } }
        if (item == Item.PRESET && info.modelPreset?.allowed == false)
            return "Agent Zero does not allow a model preset per chat. Turn it on in Agent Zero's model settings."
        return null
    }

    /** U3: the Chats tab and the drawer's Recent list: archived chats left out, pinned ones first, newest first. */
    fun listed(rows: List<ChatContext>): List<ChatContext> =
        rows.filterNot { it.archived }.sortedWith(compareByDescending<ChatContext> { it.pinned }.thenByDescending { it.lastMessageAtMs })

    /** N4: the mark next to a chat in the lists. */
    enum class Mark(val words: String?) { NONE(null), WORKING("Working"), PAUSED("Paused"), NEW("New reply") }

    /**
     * N4: working and paused come from Agent Zero; "New reply" is an idle chat whose log version is not the one
     * the user saw ([seen] null = not listed on this phone yet: no mark). The chat open on the screen ([open])
     * never shows "New reply". A changed version counts, not only a bigger one: a reset makes it smaller.
     */
    fun mark(running: Boolean, paused: Boolean, version: Int, seen: Int?, open: Boolean): Mark = when {
        running && paused -> Mark.PAUSED
        running -> Mark.WORKING
        open || seen == null -> Mark.NONE
        else -> if (version != seen) Mark.NEW else Mark.NONE
    }

    /** B5a: one project folder of the Chats tab: the project and its chats, in [listed]'s order. */
    data class Folder(val project: PocketProject, val chats: List<ChatContext>)

    /**
     * B5a: the Chats tab with folders. Every Agent Zero project is a folder (by title, also an empty one, so a new
     * project shows), holding its chats in [listed]'s order. A chat in no project, or in a project the list does not
     * hold, stays in the plain list (the second part).
     */
    fun folders(rows: List<ChatContext>, projects: List<PocketProject>): Pair<List<Folder>, List<ChatContext>> {
        val shown = listed(rows)
        val names = projects.map { it.name }.toSet()
        val folders = projects.sortedBy { it.title.ifBlank { it.name }.lowercase() }
            .map { p -> Folder(p, shown.filter { it.project?.name == p.name }) }
        return folders to shown.filter { it.project?.name !in names }
    }

    /** B5a: a project's colour, `#rrggbb` or Agent Zero's `#rrggbbaa`, as ARGB; null for none or anything else. */
    fun color(hex: String): Long? {
        val h = hex.removePrefix("#")
        if (!hex.startsWith("#") || (h.length != 6 && h.length != 8) || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        val rgb = h.substring(0, 6).toLong(16)
        val alpha = if (h.length == 8) h.substring(6).toLong(16) else 0xFF
        return (alpha shl 24) or rgb
    }

    /** U3: the Archived list, newest first. */
    fun archived(rows: List<ChatContext>): List<ChatContext> = rows.filter { it.archived }.sortedByDescending { it.lastMessageAtMs }

    fun compactQuestion(messages: Int, tokens: Long, model: String): String {
        val f = NumberFormat.getIntegerInstance()
        val by = if (model.isBlank()) "" else " The model $model writes the summary."
        return "Agent Zero replaces the $messages messages (${f.format(tokens)} tokens) of this chat with one summary.$by " +
            "This cannot be undone in the app."
    }
}
