package io.github.king0james0.a0pocket.live

import io.socket.client.Ack
import io.socket.client.IO
import io.socket.client.Socket
import io.socket.engineio.client.transports.WebSocket
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pick A (Stage 7): the live socket over the proven engine, io.socket:socket.io-client 2.1.1. It replaces
 * SocketIo.kt behind the same LiveSocket interface; LiveLine does not change. [baseUrl] is `https://host:port`.
 */
class SocketIoJava(
    private val http: OkHttpClient,
    private val baseUrl: String,
    private val listener: LiveSocket.Listener,
) : LiveSocket {
    companion object {
        const val HANDLER = "plugins/a0_pocket/v1/ws"
    }

    private var socket: Socket? = null
    private val closed = AtomicBoolean(false)

    override fun connect() {
        val origin = baseUrl.trimEnd('/')
        val opts = IO.Options().apply {
            path = "/socket.io/"
            transports = arrayOf(WebSocket.NAME)
            reconnection = false                    // LiveLine owns the retry: the old backoff rule (A2)
            forceNew = true
            callFactory = http
            webSocketFactory = http
            extraHeaders = mapOf("Origin" to listOf(origin))
            // `auth` is typed Map<String, String> (Manager.java:568, 2.1.1), but Agent Zero activates a handler
            // only from a LIST (helpers/ws.py:517-520). Socket.java:273 sends `new JSONObject(auth)`, and
            // Android's org.json wraps a List value as a JSON array. The cast is unchecked on purpose.
            @Suppress("UNCHECKED_CAST")
            auth = mapOf("handlers" to listOf(HANDLER)) as Map<String, String>
        }
        val s = IO.socket(URI.create("$origin/ws"), opts)    // the URI path is the namespace: /ws
        s.on(Socket.EVENT_CONNECT) { listener.onConnected() }
        s.on(Socket.EVENT_CONNECT_ERROR) { a -> end("refused: ${a.firstOrNull()}") }
        s.on(Socket.EVENT_DISCONNECT) { a -> end("closed: ${a.firstOrNull()}") }
        s.on("a0pocket") { a -> listener.onEvent("a0pocket", a.firstOrNull()?.let(::toJson)) }
        socket = s
        s.connect()
    }

    override fun emit(name: String, data: JsonElement, ack: ((JsonElement?) -> Unit)?) {
        val payload = JSONObject(data.toString())
        val s = socket ?: return
        if (ack == null) s.emit(name, payload)
        else s.emit(name, arrayOf<Any>(payload), Ack { a -> ack(a.firstOrNull()?.let(::toJson)) })
    }

    override fun close() {
        socket?.close()
        end("closed by the app")
    }

    private fun end(reason: String) {
        if (closed.compareAndSet(false, true)) {
            socket?.off()
            listener.onClosed(reason)
        }
    }

    private fun toJson(value: Any): JsonElement? = runCatching { Json.parseToJsonElement(value.toString()) }.getOrNull()
}
