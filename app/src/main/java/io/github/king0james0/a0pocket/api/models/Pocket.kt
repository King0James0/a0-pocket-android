package io.github.king0james0.a0pocket.api.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The plugin's phone contract (CONTRACT.md, contract 1.0). Field names are the contract's.

@Serializable
data class PocketError(
    val code: String = "",
    val message: String = "",
    @SerialName("retry_after") val retryAfter: Int? = null,
    @SerialName("device_id") val deviceId: String? = null,
)

@Serializable
data class PocketErrorAnswer(val ok: Boolean = false, val error: PocketError)

@Serializable
data class PocketHealth(val ok: Boolean, val name: String, val version: String, val contract: String)

@Serializable
data class PocketServerVersions(val plugin: String, val contract: String)

@Serializable
data class PocketPaired(
    val ok: Boolean,
    @SerialName("device_id") val deviceId: String,
    val key: String,
    val server: PocketServerVersions,
)

@Serializable
data class PocketSession(
    val ok: Boolean,
    @SerialName("device_id") val deviceId: String,
    val name: String,
    val plugin: String,
    val contract: String,
    @SerialName("agent_zero") val agentZero: String,
)

@Serializable
data class PocketUnpaired(val ok: Boolean, @SerialName("device_id") val deviceId: String)

@Serializable
data class PocketMessage(
    val no: Int,
    val id: String,
    val role: String,
    val content: String,
    val timestamp: Double,
    @SerialName("final") val isFinal: Boolean,
    val attachments: List<String> = emptyList(),
)

@Serializable
data class PocketHistory(
    val ok: Boolean,
    @SerialName("context_id") val contextId: String,
    val messages: List<PocketMessage>,
    @SerialName("log_guid") val logGuid: String,
    @SerialName("log_version") val logVersion: Int,
    val running: Boolean,
    val paused: Boolean,
)

@Serializable
data class PocketSent(
    val ok: Boolean,
    @SerialName("context_id") val contextId: String,
    @SerialName("message_id") val messageId: String,
    val intervened: Boolean = false,
    val created: Boolean = false,
)

@Serializable
data class PocketInboxRow(
    val id: Long,
    val kind: String,
    @SerialName("context_id") val contextId: String? = null,
    @SerialName("task_uuid") val taskUuid: String? = null,
    val title: String,
    val preview: String,
    @SerialName("created_at") val createdAt: Double,
    val read: Boolean,
)

@Serializable
data class PocketInboxPage(val ok: Boolean, val items: List<PocketInboxRow>, val unread: Int)

@Serializable
data class PocketUnread(val ok: Boolean, val unread: Int)

@Serializable
data class PocketChanged(val ok: Boolean, val changed: Int)

@Serializable
data class PocketDeleted(val ok: Boolean, val deleted: Int)

@Serializable
data class PocketTz(val ok: Boolean, val tz: String)

@Serializable
data class PocketChat(
    val id: String,
    val name: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("last_message") val lastMessage: String = "",
    val running: Boolean = false,
    val paused: Boolean = false,
    @SerialName("log_guid") val logGuid: String = "",
    @SerialName("log_version") val logVersion: Int = 0,
    @SerialName("made_by_phone") val madeByPhone: Boolean = false,
)

@Serializable
data class PocketChats(val ok: Boolean, val chats: List<PocketChat>)

@Serializable
data class PocketChatOne(val ok: Boolean, val chat: PocketChat)

@Serializable
data class PocketChatId(val ok: Boolean, @SerialName("context_id") val contextId: String)

@Serializable
data class PocketPaused(val ok: Boolean, @SerialName("context_id") val contextId: String, val paused: Boolean)

@Serializable
data class PocketStopped(val ok: Boolean, @SerialName("context_id") val contextId: String, val stopped: Boolean)

@Serializable
data class PocketUploaded(
    val ok: Boolean,
    @SerialName("context_id") val contextId: String,
    val name: String,
    val size: Long,
    val sha256: String,
)
