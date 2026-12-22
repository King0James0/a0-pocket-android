package io.github.king0james0.a0pocket.api.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

// The plugin's phone contract (CONTRACT.md, contract 1.1). Field names are the contract's.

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
    /** Not the contract's: A0 Lite's last error in this chat, from the app itself (LiteBackend); a server's is null. */
    @Transient val error: String? = null,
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
    /** 1.1: Agent Zero's bell type on an `alert` row (info, success, warning, error); null on every other row. */
    val level: String? = null,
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
    val pinned: Boolean = false,                   // (1.1) chats_list only
    val archived: Boolean = false,                 // (1.1) chats_list only
    val project: PocketChatProject? = null,        // (1.2) chats_list only; null = in no project
)

/** (1.2) A chat's Agent Zero project as the web page shows it. */
@Serializable
data class PocketChatProject(val name: String, val title: String = "", val color: String = "")

/** (1.2) One of Agent Zero's projects (`projects_list`, `project_create`). */
@Serializable
data class PocketProject(val name: String, val title: String = "", val description: String = "", val color: String = "")

@Serializable
data class PocketProjects(val ok: Boolean, val projects: List<PocketProject>)

@Serializable
data class PocketProjectOne(val ok: Boolean, val project: PocketProject)

@Serializable
data class PocketProfile(val name: String, val label: String = "")

@Serializable
data class PocketPresets(
    val effective: String? = null,
    @SerialName("chosen_here") val chosenHere: Boolean = false,
    val allowed: Boolean = false,
    val names: List<String> = emptyList(),
)

/** (1.1) `chat_info` and `chat_update`: the open chat's menu and gauge. */
@Serializable
data class PocketChatInfo(
    val ok: Boolean,
    @SerialName("context_id") val contextId: String,
    val name: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val running: Boolean = false,
    val tokens: Long? = null,
    @SerialName("context_window") val contextWindow: Long? = null,
    val unavailable: Map<String, String> = emptyMap(),
    @SerialName("agent_profile") val agentProfile: String = "",
    @SerialName("agent_profiles") val agentProfiles: List<PocketProfile> = emptyList(),
    @SerialName("model_preset") val modelPreset: PocketPresets? = null,
)

@Serializable
data class PocketCompactStats(
    @SerialName("message_count") val messageCount: Int = 0,
    @SerialName("token_count") val tokenCount: Long = 0,
    @SerialName("model_name") val modelName: String = "",
)

@Serializable
data class PocketCompacted(val ok: Boolean, val stats: PocketCompactStats? = null, val started: Boolean = false)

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

/** A `Task`'s schedule: 5 cron fields; `timezone` comes back from the server and is never sent. */
@Serializable
data class PocketSchedule(
    val minute: String = "*",
    val hour: String = "*",
    val day: String = "*",
    val month: String = "*",
    val weekday: String = "*",
    val timezone: String? = null,
) {
    val cron: String get() = listOf(minute, hour, day, month, weekday).joinToString(" ")
}

/** CONTRACT `Task`. `prompt`, `system_prompt` and `last_result` come only from `task_get`. */
@Serializable
data class PocketTask(
    val uuid: String,
    val name: String,
    val state: String,
    val type: String,
    val schedule: PocketSchedule? = null,
    @SerialName("last_run") val lastRun: String? = null,
    @SerialName("next_run") val nextRun: String? = null,
    @SerialName("last_result_preview") val lastResultPreview: String = "",
    @SerialName("read_only") val readOnly: Boolean = false,
    val prompt: String? = null,
    @SerialName("system_prompt") val systemPrompt: String? = null,
    @SerialName("last_result") val lastResult: String? = null,
)

@Serializable
data class PocketTasks(val ok: Boolean, val tasks: List<PocketTask>)

@Serializable
data class PocketTaskOne(val ok: Boolean, val task: PocketTask)

@Serializable
data class PocketTaskId(val ok: Boolean, @SerialName("task_id") val taskId: String)
