@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)   // SerialDescriptor walks the model fields

package io.github.king0james0.a0pocket.api

import io.github.king0james0.a0pocket.api.models.PocketChanged
import io.github.king0james0.a0pocket.api.models.PocketChatId
import io.github.king0james0.a0pocket.api.models.PocketChatInfo
import io.github.king0james0.a0pocket.api.models.PocketCompacted
import io.github.king0james0.a0pocket.api.models.PocketChatOne
import io.github.king0james0.a0pocket.api.models.PocketChats
import io.github.king0james0.a0pocket.api.models.PocketDeleted
import io.github.king0james0.a0pocket.api.models.PocketHealth
import io.github.king0james0.a0pocket.api.models.PocketHistory
import io.github.king0james0.a0pocket.api.models.PocketInboxPage
import io.github.king0james0.a0pocket.api.models.PocketPaired
import io.github.king0james0.a0pocket.api.models.PocketPaused
import io.github.king0james0.a0pocket.api.models.PocketProjectOne
import io.github.king0james0.a0pocket.api.models.PocketProjects
import io.github.king0james0.a0pocket.api.models.PocketSent
import io.github.king0james0.a0pocket.api.models.PocketSession
import io.github.king0james0.a0pocket.api.models.PocketStopped
import io.github.king0james0.a0pocket.api.models.PocketTaskId
import io.github.king0james0.a0pocket.api.models.PocketTaskOne
import io.github.king0james0.a0pocket.api.models.PocketTasks
import io.github.king0james0.a0pocket.api.models.PocketTz
import io.github.king0james0.a0pocket.api.models.PocketUnpaired
import io.github.king0james0.a0pocket.api.models.PocketUnread
import io.github.king0james0.a0pocket.api.models.PocketUploaded
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A11: the client and CONTRACT.md agree, route by route. Every route heading of the contract has the model
 * the client decodes it with, its example decodes, and every field name of the model is in the example.
 * A field renamed on ONE side fails here (the control test shows it).
 */
class ContractParityTest {
    private val models: Map<String, KSerializer<*>> = mapOf(
        "health" to PocketHealth.serializer(), "pair" to PocketPaired.serializer(), "session" to PocketSession.serializer(),
        "unpair" to PocketUnpaired.serializer(), "chats_list" to PocketChats.serializer(),
        "chat_create" to PocketChatOne.serializer(), "chat_delete" to PocketChatId.serializer(),
        "chat_history" to PocketHistory.serializer(), "chat_send" to PocketSent.serializer(),
        "chat_intervene" to PocketSent.serializer(), "chat_pause" to PocketPaused.serializer(),
        "chat_stop" to PocketStopped.serializer(), "attachment_upload" to PocketUploaded.serializer(),
        "tasks_list" to PocketTasks.serializer(), "task_get" to PocketTaskOne.serializer(),
        "task_create" to PocketTaskOne.serializer(), "task_delete" to PocketTaskId.serializer(),
        "task_run" to PocketTaskOne.serializer(), "task_enable" to PocketTaskOne.serializer(),
        "task_disable" to PocketTaskOne.serializer(), "client_info" to PocketTz.serializer(),
        "inbox_list" to PocketInboxPage.serializer(), "inbox_unread_count" to PocketUnread.serializer(),
        "inbox_mark_read" to PocketChanged.serializer(), "inbox_delete" to PocketDeleted.serializer(),
        "chat_info" to PocketChatInfo.serializer(), "chat_update" to PocketChatInfo.serializer(),
        "chat_compact" to PocketCompacted.serializer(),
        "projects_list" to PocketProjects.serializer(), "project_create" to PocketProjectOne.serializer(),
    )
    /** Routes whose answer is a file, not JSON. */
    private val files = setOf("attachment_get", "files_get")
    /** Fields only some answers carry (CONTRACT: `task_get` adds the first three; only `chats_list` the last three). */
    private val sometimes = setOf("prompt", "system_prompt", "last_result", "pinned", "archived", "project")
    private val heading = Regex("^### `(GET|POST) ([a-z_]+)`", RegexOption.MULTILINE)
    private val json = Json { ignoreUnknownKeys = true }

    private fun routes() = heading.findAll(Contract.text).map { it.groupValues[2] }.toList()

    /** The model's field names that the example does not carry, at any depth. */
    private fun missing(d: SerialDescriptor, e: JsonElement, path: String): List<String> = when {
        d.kind == StructureKind.LIST && e is JsonArray -> e.flatMap { missing(d.getElementDescriptor(0), it, "$path[]") }
        d.kind == StructureKind.CLASS && e is JsonObject -> (0 until d.elementsCount).flatMap { i ->
            val name = d.getElementName(i)
            val v = e[name]
            when {
                v == null -> if (name in sometimes) emptyList() else listOf("$path.$name")
                else -> missing(d.getElementDescriptor(i), v, "$path.$name")
            }
        }
        else -> emptyList()
    }

    private fun check(route: String, example: String): List<String> {
        val s = models.getValue(route)
        val problems = mutableListOf<String>()
        runCatching { json.decodeFromString(s, example) }.onFailure { problems += "$route: does not decode (${it.message?.take(80)})" }
        problems += missing(s.descriptor, json.parseToJsonElement(example), route).map { "$route: no field $it" }
        return problems
    }

    @Test
    fun everyContractRouteHasAClientModel() {
        val unknown = routes().filter { it !in models && it !in files }
        assertEquals("routes in CONTRACT.md the client has no model for", emptyList<String>(), unknown)
        assertTrue(routes().size >= 27)
    }

    @Test
    fun everyExampleDecodesAndCarriesEveryClientField() {
        val problems = models.keys.filter { it in routes() }.flatMap { check(it, Contract.example("`${verb(it)} $it`")) }
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun aFieldRenamedOnOneSideFails() {                                 // CONTROL
        val renamed = Contract.example("`POST chat_send`").replace("\"message_id\"", "\"messageId\"")
        assertTrue(check("chat_send", renamed).isNotEmpty())
        val optional = Contract.example("`GET tasks_list`").replace("\"read_only\"", "\"readonly\"")
        assertTrue(check("tasks_list", optional).any { "read_only" in it })   // an optional field too
    }

    private fun verb(route: String) = heading.findAll(Contract.text).first { it.groupValues[2] == route }.groupValues[1]
}
