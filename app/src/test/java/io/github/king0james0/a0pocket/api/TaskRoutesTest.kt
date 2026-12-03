package io.github.king0james0.a0pocket.api

import io.github.king0james0.a0pocket.api.models.PocketSchedule
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TaskRoutesTest {
    private fun api(fake: FakePlugin) = PocketApi("https://a0.example.com:8443", { "ph-947d1cb1df1e923c.secret" }, fake.client)
    private fun body(fake: FakePlugin) =
        Json.parseToJsonElement(Buffer().also { fake.seen.last().body!!.writeTo(it) }.readUtf8()).jsonObject

    @Test
    fun tasksListAndTaskGetDecodeTheirContractExamples() = runBlocking {
        val fake = FakePlugin(mapOf(
            "tasks_list" to (200 to Contract.example("`GET tasks_list`")),
            "task_get?task_id=9c1f" to (200 to Contract.example("`GET task_get`")),
        ))
        val t = api(fake).tasksList().tasks.single()
        assertEquals("0 8 * * *", t.schedule?.cron)
        assertEquals("2026-12-04T08:00:00+01:00", t.nextRun)
        assertFalse(t.readOnly)
        assertEquals("Read the news and give me five lines.", api(fake).taskGet("9c1f").task.prompt)
    }

    @Test
    fun taskCreateSendsTheFiveCronFieldsAndNoTimeZone() = runBlocking {
        val fake = FakePlugin(mapOf("task_create" to (200 to Contract.example("`POST task_create`"))))
        api(fake).taskCreate("Morning news", "Read the news.", PocketSchedule("0", "8", timezone = "Europe/Prague"))
        val b = body(fake)
        assertEquals("POST", fake.seen.last().method)
        assertEquals(setOf("minute", "hour", "day", "month", "weekday"), b["schedule"]!!.jsonObject.keys)
        assertFalse("timezone" in b["schedule"]!!.jsonObject)
        assertEquals("Morning news", b["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun runEnableDisableAndDeleteSendTaskId() = runBlocking {
        val one = Contract.example("`POST task_run`")
        val fake = FakePlugin(mapOf(
            "task_run" to (200 to one), "task_enable" to (200 to Contract.example("`POST task_enable`")),
            "task_disable" to (200 to Contract.example("`POST task_disable`")),
            "task_delete" to (200 to Contract.example("`POST task_delete`")),
        ))
        assertEquals("running", api(fake).taskRun("9c1f").task.state)
        assertEquals("9c1f", body(fake)["task_id"]!!.jsonPrimitive.content)
        assertEquals("idle", api(fake).taskEnable("9c1f").task.state)
        assertEquals("disabled", api(fake).taskDisable("9c1f").task.state)
        assertTrue(api(fake).taskDelete("9c1f").ok)
        assertEquals("9c1f", body(fake)["task_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun aBusyTaskIsItsCode() = runBlocking {
        val fake = FakePlugin(mapOf("task_run" to (409 to
            """{"ok": false, "error": {"code": "task_busy", "message": "The task is running now."}}""")))
        try {
            api(fake).taskRun("9c1f"); fail("no refusal")
        } catch (e: PocketApiException) {
            assertEquals(409, e.status); assertEquals("task_busy", e.code)
        }
    }
}
