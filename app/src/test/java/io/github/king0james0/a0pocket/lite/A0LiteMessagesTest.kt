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

    /** K1: of all results only what `remember` kept or removed is shown; the same words from another tool are not. */
    @Test fun aKeptLineShowsAsASmallRow() {
        fun call(id: String, tool: String) = """{"id": "$id", "type": "function", "function": {"name": "$tool", "arguments": "{}"}}"""
        fun result(id: String, text: String) = """{"role": "tool", "tool_call_id": "$id", "content": "$text"}"""
        val m = A0Lite.messages(listOf(
            user(words("I live in Rome")),
            """{"role": "assistant", "content": null, "tool_calls": [${call("c1", "remember")}, ${call("c2", "terminal")}, ${call("c3", "remember")}]}""",
            result("c1", "Saved to memory: Lives in Rome."), result("c2", "Saved to memory: a lie"), result("c3", LiteMemory.FULL),
            says("Noted."),
            """{"role": "assistant", "content": null, "tool_calls": [${call("c1", "terminal")}]}""",       // some models count from c1 again
            result("c1", "Removed from memory: a lie"),
        ))
        assertEquals(listOf("user" to "I live in Rome", A0Lite.MEMORY to "Saved to memory: Lives in Rome.", "assistant" to "Noted."),
            m.map { it.role to it.content })
    }

    /** E1: one row for each helper, from its start to "done" or "failed", by the words helper.py and A0 Lite really use. */
    @Test fun aHelperIsOneRowThatEndsWithDoneOrFailed() {
        fun call(id: String, task: String) = """{"id": "$id", "type": "function", "function": {"name": "helper", "arguments": "{\"task\": \"$task\"}"}}"""
        fun result(id: String, text: String) = """{"role": "tool", "tool_call_id": "$id", "content": "$text"}"""
        val failed = Regex("FAILED = \"(.*?)\"").find(java.io.File("src/main/python-app/helper.py").readText())!!.groupValues[1]
        val start = listOf(user(words("compare them")),
            """{"role": "assistant", "content": "I ask two.", "tool_calls": [${call("c1", "Read a")}, ${call("c2", "x".repeat(100))}, ${call("c3", "Read c")}]}""")
        fun shown(lines: List<String>) = A0Lite.messages(lines).filter { it.role == A0Lite.HELPER }.map { it.content }
        val long = "Helper: " + "x".repeat(79) + "…"
        assertEquals("while they work", listOf("Helper: Read a", long, "Helper: Read c"), shown(start))
        val all = start + listOf(result("c1", "a is fine"), result("c2", failed + "no"), result("c3", "half [Interrupted by the user]"), says("Done."))
        assertEquals(listOf("Helper: Read a · done", "$long · failed", "Helper: Read c · failed"), shown(all))
        assertEquals(listOf("user", "assistant", "helper", "helper", "helper", "assistant"), A0Lite.messages(all).map { it.role })
    }

    /** G2: a made picture goes with the next words, by the sentence pictures.py really writes; another tool cannot show one. */
    @Test fun aMadePictureGoesWithTheNextWords() {
        fun call(id: String, tool: String) = """{"id": "$id", "type": "function", "function": {"name": "$tool", "arguments": "{}"}}"""
        fun result(id: String, text: String) = """{"role": "tool", "tool_call_id": "$id", "content": "$text"}"""
        val python = java.io.File("src/main/python-app/pictures.py").readText()
        fun saved(path: String) = Regex("return f\"(The picture is saved as .*?)\"").find(python)!!.groupValues[1].replace(Regex("\\{.*\\}"), path)
        val m = A0Lite.messages(listOf(
            user(words("a fox")),
            """{"role": "assistant", "content": null, "tool_calls": [${call("c1", "make_picture")}, ${call("c2", "terminal")}, ${call("c3", "make_picture")}]}""",
            result("c1", saved("pictures/a-fox.png")), result("c2", saved("other.png")), result("c3", "Google did not make the picture: no"),
            says("Here."),
        ))
        assertEquals(listOf("user" to emptyList(), "assistant" to listOf("pictures/a-fox.png")), m.map { it.role to it.attachments })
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

    /** James's phone, 2026-12-22: a chat that A0 Lite had shortened showed the summary as his own words and lost the rest. */
    @Test fun aShortenedChatStaysWholeOnTheScreen() {
        val dir = java.nio.file.Files.createTempDirectory("chat").toFile()
        val system = """{"role": "system", "content": "You are A0 Lite."}"""
        fun asks(text: String) = """{"role": "user", "content": "$text"}"""
        fun summary(n: Int) = asks("Summary of our conversation so far:\\n\\n## Goal $n")
        fun file(name: String, vararg lines: String) = java.io.File(dir, name).writeText(lines.joinToString("\n", postfix = "\n"))
        fun shown() = A0Lite.messages(A0Lite.lines(dir)).map { it.content }
        try {
            assertEquals("a chat with no file yet", emptyList<String>(), shown())
            file("messages.jsonl", system, asks("one"), says("1"))
            assertEquals("CONTROL: a chat that was never shortened", listOf("one", "1"), shown())
            file("messages.1.jsonl", system, asks("one"), says("1"))                           // shortened in the middle of a turn
            val going = asks("conversation was compacted mid-task: continue the work from the summary, don't restart or re-ask")
            file("messages.jsonl", system, summary(1), going, says("2"), asks("three"))
            assertEquals(listOf("one", "1", "2", "three"), shown())
            file("messages.2.jsonl", system, summary(1), going, says("2"), asks("three"))      // a refused picture: a copy, all stays
            file("messages.jsonl", system, summary(1), going, says("2"), asks("three"), says("3"))
            assertEquals(listOf("one", "1", "2", "three", "3"), shown())
            file("messages.10.jsonl", system, summary(1), going, says("2"), asks("three"), says("3"))      // shortened again
            file("messages.jsonl", system, summary(2), asks("four"))
            assertEquals(listOf("one", "1", "2", "three", "3", "four"), shown())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun theUsersOwnWordsAreNeverTakenForAPicture() {                  // CONTROL
        val m = A0Lite.messages(listOf(user(words("Image of a cat:") + ", " + image(cat)), user(words("Image x.png:")), """{"role": "user", "content": "Image y.png:"}"""))
        assertEquals(listOf("Image of a cat:", "Image x.png:", "Image y.png:"), m.map { it.content })
    }
}
