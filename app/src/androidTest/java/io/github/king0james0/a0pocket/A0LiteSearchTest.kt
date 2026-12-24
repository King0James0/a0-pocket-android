package io.github.king0james0.a0pocket

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.lite.LiteModel.Choice
import io.github.king0james0.a0pocket.lite.LiteModel.Kind
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** S1-S3: web search at OpenAI, Anthropic and Google, with the events their pages document ([StubModel], "btc price"). */
@RunWith(AndroidJUnit4::class)
class A0LiteSearchTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val stub = StubModel()
    private val base = LiteModel.base
    private val answer = "BTC is up today.\n\nSources:\n- [BTC today](https://example.com/btc_%28coin%29)"

    @Before fun setUp() {
        LiteModel.base = { if (it == Kind.GEMINI) stub.url.removeSuffix("/v1") + "/v1beta" else stub.url }
        ConfigManager.commandMode = ConfigManager.CommandMode.FREE
        ChatsHub.store                                                             // it keeps a turn's error for the chat
        File(app.filesDir, A0Lite.TEST_CA).writeText(stub.caPem)
    }

    @After fun tearDown() {
        runBlocking { LiteLink.restart() }
        LiteModel.clear(); LiteModel.base = base
        stub.close()
    }

    private fun model(kind: Kind) = runBlocking {
        LiteModel.save(Choice(kind, LiteModel.address(kind, stub.url).getOrThrow(), "stub-1", StubModel.PLANTED))
        LiteLink.restart(); stub.bodies.clear()
    }

    /** One turn; the chat's id and its last bubble. */
    private fun say(chat: String?, text: String): Pair<String, String> = runBlocking {
        val before = chat?.let { LiteBackend.history(it).messages.size } ?: 0
        val id = LiteBackend.send(chat, text, emptyList()).contextId
        withTimeout(60_000) { while (LiteLink.running || LiteBackend.history(id).messages.let { it.size < before + 2 || it.last().role != "assistant" }) delay(200) }
        id to LiteBackend.history(id).messages.last().content
    }

    private fun tools(body: JsonObject) = body["tools"].toString()

    @Test fun eachProviderSearchesAndTheReplyNamesItsSources() {
        for (kind in listOf(Kind.OPENAI, Kind.CLAUDE, Kind.GEMINI)) {
            model(kind)
            val (chat, said) = say(null, "what is the btc price?")
            assertEquals(kind.label, answer, said)
            val body = stub.bodies.single().second
            assertTrue("${kind.label} keeps the terminal: ${tools(body)}", "\"terminal\"" in tools(body))
            assertTrue("${kind.label}: ${tools(body)}", when (kind) {
                Kind.OPENAI -> """{"type":"web_search"}""" in tools(body)
                Kind.CLAUDE -> """"type":"web_search_20250305"""" in tools(body)
                else -> """{"googleSearch":{}}""" in tools(body) && """"includeServerSideToolInvocations":true""" in body["toolConfig"].toString()
            })
            say(chat, "and now?")                                                  // the search goes back as it came
            val sent = stub.bodies.last().second
            when (kind) {
                Kind.CLAUDE -> assertEquals(Json.parseToJsonElement(StubModel.CLAUDE_KEPT), sent["messages"]!!.jsonArray[1].jsonObject["content"])
                Kind.GEMINI -> assertEquals(Json.parseToJsonElement(StubModel.GEMINI_KEPT), sent["contents"]!!.jsonArray[1].jsonObject["parts"])
                else -> assertTrue("the reply goes back", "BTC is up today." in sent["input"].toString())
            }
        }
    }

    @Test fun claudesSearchBesideACommandGoesBackWithTheCommandsResult() {
        model(Kind.CLAUDE)
        val (_, said) = say(null, "mixed: the btc price and a command")
        assertEquals("Claude stub answered.", said)
        val (asked, result) = stub.bodies.last().second["messages"]!!.jsonArray.takeLast(2).map { it.jsonObject["content"]!!.jsonArray.map { b -> b.jsonObject } }
        assertEquals(listOf("server_tool_use", "tool_use"), asked.map { it.str("type") })
        assertEquals("""{"query":"btc price"}""", asked[0]["input"].toString())
        assertEquals("""{"command":"echo mixed-ran"}""", asked[1]["input"].toString())
        assertTrue("$result", result.single().str("tool_use_id") == "toolu_1" && "mixed-ran" in result.single().toString())
    }

    @Test fun aRefusedSearchGoesOnWithoutItAfterOneMoreRequest() {
        for ((kind, error) in listOf(
            Kind.OPENAI to """{"message":"Tool 'web_search' is not supported with stub-1."}""",
            Kind.OPENAI to """{"code":"subscription_sharing_unsupported_capability","message":"Unsupported.","param":"tools"}""",
            Kind.CLAUDE to """{"type":"invalid_request_error","message":"web_search is not enabled for this organization."}""",
            Kind.GEMINI to """{"code":400,"message":"Built-in tools ({google_search}) and Function Calling cannot be combined."}""")) {
            model(kind)
            stub.noSearch = error
            val (chat, said) = say(null, "what is the btc price?")
            assertTrue("$error: $said", said.startsWith("BTC is up today.") || said.endsWith("stub answered."))
            assertEquals("one more request, without the search", listOf(true, false), stub.bodies.map { "web_search" in tools(it.second) || "googleSearch" in tools(it.second) })
            assertTrue("the terminal stays", "\"terminal\"" in tools(stub.bodies.last().second))
            say(chat, "and now?")
            assertEquals("it is not asked for again", 3, stub.bodies.size)
        }
    }

    /** CONTROL: a refusal that is not about search is not tried again. */
    @Test fun anotherRefusalIsNotTriedAgain() = runBlocking {
        model(Kind.OPENAI)
        stub.noSearch = """{"message":"Your credit balance is too low."}"""
        val id = LiteBackend.send(null, "what is the btc price?", emptyList()).contextId
        withTimeout(60_000) { while (LiteBackend.history(id).error == null) delay(200) }
        assertEquals(NO_CREDIT, LiteBackend.history(id).error)
        assertEquals(1, stub.bodies.size)
    }

    /** James, 2026-12-24 ("quota of what?"): the sentence says what is empty; and A0 Lite, which tries every 429 again, stops. */
    @Test fun anEmptyAccountEndsTheTurnAndTooManyRequestsDoNot() = runBlocking {
        model(Kind.OPENAI)
        stub.fault = "429 Too Many Requests" to """{"error":{"message":"You exceeded your current quota","type":"insufficient_quota","code":"credit_balance_exhausted"}}"""
        val id = LiteBackend.send(null, "hello", emptyList()).contextId
        withTimeout(60_000) { while (LiteBackend.history(id).error == null || LiteLink.running) delay(200) }
        assertEquals(NO_CREDIT, LiteBackend.history(id).error)
        delay(2_000)
        assertEquals("not tried again", 1, stub.bodies.size)
        stub.fault = "429 Too Many Requests" to """{"error":{"message":"Rate limit reached for requests","code":"rate_limit_exceeded"}}"""
        LiteBackend.send(id, "hello again", emptyList())
        withTimeout(60_000) { while (LiteBackend.history(id).error?.endsWith("Stop ends the turn.") != true) delay(200) }
        assertEquals("OpenAI got too many requests from your account. It keeps trying. Stop ends the turn.", LiteBackend.history(id).error)
        assertTrue("it goes on", LiteLink.running)
    }

    private companion object {
        const val NO_CREDIT = "Your OpenAI account has no credit left, or it reached its spending limit. Add credit on OpenAI's website, or use another model."
    }
}
