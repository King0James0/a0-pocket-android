package io.github.king0james0.a0pocket.lite

import org.junit.Assert.assertEquals
import org.junit.Test

/** L3: a saved A0 Lite chat (`messages.jsonl`, chat-completions messages) as the chat screen's bubbles. */
class A0LiteMessagesTest {
    private val chat = listOf(
        """{"role": "system", "content": "You are A0 Lite."}""",
        """{"role": "user", "content": "list the files here"}""",
        """{"role": "assistant", "content": "Looking.", "tool_calls": [{"id": "c1", "type": "function", "function": {"name": "terminal", "arguments": "{\"command\": \"ls\"}"}}]}""",
        """{"role": "tool", "tool_call_id": "c1", "content": "a.txt\nb.txt"}""",
        """{"role": "assistant", "content": [{"type": "text", "text": "Two files."}]}""",
        """{"role": "user", "content": [{"type": "text", "text": "and with a picture"}, {"type": "image_url", "image_url": {"url": "data:x"}}]}""",
        """{"role": "assistant", "content": null, "tool_calls": [{"id": "c2", "type": "function", "function": {"name": "read", "arguments": "{\"path\": \"a.txt\"}"}}]}""",
        "not json",
    )

    @Test fun aChatBecomesBubblesInOrder() {
        val m = A0Lite.messages(chat, 1_700_000_000.0)
        assertEquals(listOf("user", "assistant", "command", "assistant", "user", "command"), m.map { it.role })
        assertEquals((1..6).toList(), m.map { it.no })
        assertEquals("ls${A0Lite.OUTPUT}a.txt\nb.txt", m[2].content)            // the command, then what it printed
        assertEquals("Two files.", m[3].content)
        assertEquals("and with a picture", m[4].content)
        assertEquals("read {\"path\": \"a.txt\"}${A0Lite.OUTPUT}", m[5].content)  // another tool, not answered yet
        assertEquals(true, m.all { it.isFinal && it.timestamp == 1_700_000_000.0 })
    }
}
