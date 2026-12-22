package io.github.king0james0.a0pocket.lite

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * L3: a saved A0 Lite chat (`messages.jsonl`, chat-completions messages) as the chat screen's bubbles. R8 (James,
 * 2026-12-21: "user should only see results"): the user's words and the replies only; no command, no output, and none
 * of A0 Lite's own notes behind the user's words.
 */
class A0LiteMessagesTest {
    private val chat = listOf(
        """{"role": "system", "content": "You are A0 Lite."}""",
        """{"role": "user", "content": "list the files here"}""",
        """{"role": "assistant", "content": "Looking.", "tool_calls": [{"id": "c1", "type": "function", "function": {"name": "terminal", "arguments": "{\"command\": \"ls\"}"}}]}""",
        """{"role": "tool", "tool_call_id": "c1", "content": "a.txt\nb.txt"}""",
        """{"role": "assistant", "content": [{"type": "text", "text": "Two files."}]}""",
        """{"role": "user", "content": [{"type": "text", "text": "and with a picture"}, {"type": "image_url", "image_url": {"url": "data:x"}}]}""",
        """{"role": "assistant", "content": null, "tool_calls": [{"id": "c2", "type": "function", "function": {"name": "read", "arguments": "{\"path\": \"a.txt\"}"}}]}""",
        """{"role": "user", "content": [{"type": "text", "text": "price of btc"}, {"type": "text", "text": "The <phone> section of your system prompt changed. This replaces the earlier one:\n\n<phone>\nx\n</phone>"}]}""",
        """{"role": "user", "content": [{"type": "text", "text": "The user ran `/reload`:\nA0 Lite was reloaded"}]}""",
        """{"role": "user", "content": [{"type": "text", "text": "The <skills> section of your system prompt no longer applies."}]}""",
        "not json",
    )

    @Test fun aChatBecomesBubblesInOrder() {
        val m = A0Lite.messages(chat, 1_700_000_000.0)
        assertEquals(listOf("list the files here", "Looking.", "Two files.", "and with a picture", "price of btc"), m.map { it.content })
        assertEquals(listOf("user", "assistant", "assistant", "user", "user"), m.map { it.role })
        assertEquals((1..5).toList(), m.map { it.no })
        assertEquals(true, m.all { it.isFinal && it.timestamp == 1_700_000_000.0 })
    }

    private val cat = "/data/data/app/files/work/cat.png"
    private fun image(path: String) = """{"type": "text", "text": "Image $path:"}, {"type": "image_url", "image_url": {"url": "data:image/png;base64,AA"}}"""
    private fun refused(path: String) = """{"type": "text", "text": "Image $path:"}, {"type": "text", "text": "[An image was here. The model refused the request with it, so it was removed from the conversation.]"}"""
    private fun user(parts: String) = """{"role": "user", "content": [$parts]}"""
    private fun words(text: String) = """{"type": "text", "text": "$text"}"""
    private fun says(text: String) = """{"role": "assistant", "content": "$text"}"""

    /** P1 (James's phone, the cat): the picture the agent looked at came as a user bubble "Image <path>:". */
    @Test fun aPictureTheAgentShowedGoesWithItsNextWords() {
        val m = A0Lite.messages(listOf(user(words("draw a cat")), user(image(cat)), says("Here it is.")))
        assertEquals(listOf("user" to "draw a cat", "assistant" to "Here it is."), m.map { it.role to it.content })
        assertEquals(listOf(emptyList(), listOf(cat)), m.map { it.attachments })
        val soon = A0Lite.messages(listOf(user(words("draw a cat")), user(image(cat))))       // while the agent still works
        assertEquals(listOf("user" to emptyList(), "assistant" to listOf(cat)), soon.map { it.role to it.attachments })
    }

    @Test fun aPictureBehindTheUsersWordsIsTheUsers() {
        val m = A0Lite.messages(listOf(user(words("what is this?") + ", " + image(cat)), says("A cat.")))
        assertEquals(listOf("user" to "what is this?", "assistant" to "A cat."), m.map { it.role to it.content })
        assertEquals(listOf(listOf(cat), emptyList()), m.map { it.attachments })
    }

    @Test fun aRefusedPictureSaysSoInOneShortLine() {
        val m = A0Lite.messages(listOf(user(words("what is this?") + ", " + refused(cat) + ", " + refused(cat)), user(refused(cat)), says("I cannot see it.")))
        assertEquals(listOf("user" to "what is this?\n${A0Lite.UNSEEN}", "assistant" to A0Lite.UNSEEN, "assistant" to "I cannot see it."), m.map { it.role to it.content })
        assertEquals(listOf(listOf(cat), listOf(cat), emptyList()), m.map { it.attachments })
    }

    /** M2: a message with files, as LiteFiles.message writes it and pocket.py sends it, comes back as words and files. */
    @Test fun theUsersFilesShowAsFilesNotAsWords() {
        val given = "/data/data/app/files/work/uploads/cat.png"
        val names = listOf("uploads/cat.png", "uploads/my notes-2.txt")
        val both = LiteFiles.message("what is this?", names)
        assertEquals("what is this?\n\nFiles: uploads/cat.png, uploads/my notes-2.txt", both)
        val m = A0Lite.messages(listOf(
            user(words(both.replace("\n", "\\n")) + ", " + image(given)), says("A cat."),
            """{"role": "user", "content": "Files: uploads/a.pdf"}""",                                  // files alone, no picture: plain text
            """{"role": "user", "content": "The line is\nFiles: uploads/a.pdf"}"""))                    // CONTROL: the user's own words
        assertEquals(listOf("what is this?", "A cat.", "", "The line is\nFiles: uploads/a.pdf"), m.map { it.content })
        assertEquals(listOf(names, emptyList(), listOf("uploads/a.pdf"), emptyList()), m.map { it.attachments })
        assertEquals("CONTROL: no files, no line", "hi", LiteFiles.message("hi", emptyList()))
    }

    /** "Send now": the picture comes alone behind the tools' results, then the words with A0 Lite's note behind them. */
    @Test fun aMessageThatJoinedARunningTurnShowsAsTheUserWroteIt() {
        val note = "\\n\\n[user sent this while you work: answer it or take it into account, then continue the work until done; stop only when asked]"
        val m = A0Lite.messages(listOf(user(words("go")), says("Step one."), user(image("/data/data/app/files/work/uploads/cat.png")),
            """{"role": "user", "content": "and this\n\nFiles: uploads/cat.png$note"}""".replace("this\n\nF", "this\\n\\nF"), says("Seen.")))
        assertEquals(listOf("user" to "go", "assistant" to "Step one.", "user" to "and this", "assistant" to "Seen."), m.map { it.role to it.content })
        assertEquals(listOf(emptyList(), emptyList(), listOf("uploads/cat.png"), emptyList()), m.map { it.attachments })
    }

    @Test fun theUsersOwnWordsAreNeverTakenForAPicture() {                  // CONTROL
        val m = A0Lite.messages(listOf(user(words("Image of a cat:") + ", " + image(cat)), user(words("Image x.png:")), """{"role": "user", "content": "Image y.png:"}"""))
        assertEquals(listOf("Image of a cat:", "Image x.png:", "Image y.png:"), m.map { it.content })
    }
}
