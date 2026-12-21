package io.github.king0james0.a0pocket.api

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** The contract file, as the plugin repo ships it (copied into test resources at a pinned version). */
object Contract {
    val text: String by lazy {
        requireNotNull(javaClass.getResourceAsStream("/contract/CONTRACT.md")) { "CONTRACT.md missing" }
            .bufferedReader().readText()
    }

    /** The first ```json block after the heading line that contains [heading]. */
    fun example(heading: String): String {
        val at = text.lines().indexOfFirst { it.startsWith("#") && it.contains(heading) }
        require(at >= 0) { "no heading $heading in CONTRACT.md" }
        val rest = text.lines().drop(at + 1)
        val start = rest.indexOfFirst { it.trim() == "```json" }
        require(start >= 0) { "no json example under $heading" }
        val end = rest.drop(start + 1).indexOfFirst { it.trim() == "```" }
        return rest.drop(start + 1).take(end).joinToString("\n")
    }
}

/**
 * A fake plugin built from the contract file: an OkHttp interceptor that answers a route by its name.
 * Each request is kept, so a test can check the method, the path and the two headers.
 */
class FakePlugin(private val answers: Map<String, Pair<Int, String>>) {
    val seen = java.util.concurrent.CopyOnWriteArrayList<Request>()   // OkHttp's threads add while a test counts (a CME, 2026-12-21)

    val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val req = chain.request()
        seen += req
        val name = req.url.encodedPath.removePrefix(PocketApi.PREFIX) + (req.url.encodedQuery?.let { "?$it" } ?: "")
        val (code, body) = answers[name] ?: (404 to "Not Found")
        val type = if (body.trimStart().startsWith("{")) "application/json" else "text/plain"
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("fake")
            .header("Content-Type", type)
            .apply { if (code == 429) header("Retry-After", "7") }
            .body(body.toResponseBody(type.toMediaType())).build()
    }).build()
}
