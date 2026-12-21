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
}
