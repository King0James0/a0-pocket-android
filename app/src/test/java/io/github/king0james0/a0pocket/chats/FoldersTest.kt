package io.github.king0james0.a0pocket.chats

import io.github.king0james0.a0pocket.api.models.ChatContext
import io.github.king0james0.a0pocket.api.models.PocketChatProject
import io.github.king0james0.a0pocket.api.models.PocketProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** B5a: the Chats tab's project folders (MenuText.folders) and a project's colour (MenuText.color). */
class FoldersTest {
    private fun chat(id: String, at: Long, project: String? = null, pinned: Boolean = false, archived: Boolean = false) =
        ChatContext(id, id, at, pinned = pinned, archived = archived, project = project?.let { PocketChatProject(it, it.uppercase()) })

    private val garden = PocketProject("garden", "Garden", color = "#06d6a0")
    private val books = PocketProject("books", "Books")
    private val empty = PocketProject("zoo", "Animals")

    @Test
    fun eachProjectIsAFolderWithItsChatsAndTheRestStayPlain() {
        val rows = listOf(chat("a", 1, "garden"), chat("b", 5), chat("c", 3, "garden", pinned = true),
            chat("d", 9, "books"), chat("e", 7, "garden", archived = true), chat("f", 2, "gone"))
        val (folders, plain) = MenuText.folders(rows, listOf(garden, books, empty))
        assertEquals(listOf("Animals", "Books", "Garden"), folders.map { it.project.title })      // by title
        assertEquals(listOf("c", "a"), folders.single { it.project.name == "garden" }.chats.map { it.id })  // pinned first, no archived
        assertEquals(emptyList<String>(), folders.single { it.project.name == "zoo" }.chats.map { it.id }) // a new project shows
        assertEquals(listOf("b", "f"), plain.map { it.id })                                       // no project, or one not listed
    }

    @Test
    fun withNoProjectsEveryChatIsPlain() {                              // CONTROL: the list as before 0.3.0
        val rows = listOf(chat("a", 1, "garden"), chat("b", 5))
        val (folders, plain) = MenuText.folders(rows, emptyList())
        assertEquals(emptyList<MenuText.Folder>(), folders)
        assertEquals(MenuText.listed(rows), plain)
    }

    @Test
    fun aColourIsRrggbbOrAgentZerosRrggbbaa() {
        assertEquals(0xFF06D6A0, MenuText.color("#06d6a0"))
        assertEquals(0xFF002975, MenuText.color("#002975ff"))
        assertEquals(0x80FFFFFF, MenuText.color("#FFFFFF80"))
        listOf("", "06d6a0", "#06d6a", "#06d6a0f", "#gggggg", "blue").forEach { assertNull(it, MenuText.color(it)) }
    }
}
