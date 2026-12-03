package io.github.king0james0.a0pocket.ui.chat

import io.github.king0james0.a0pocket.chat.ChatAttachmentRef

enum class ChatRole { USER, ASSISTANT }

data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val content: String,
    val createdAtMs: Long,
    val isFinal: Boolean,
    val attachments: List<ChatAttachmentRef> = emptyList(),
)
