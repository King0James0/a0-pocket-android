package io.github.king0james0.a0pocket.live

import kotlinx.serialization.json.JsonElement

/** The socket the live line needs: one namespace, events with an answer, and a close. */
interface LiveSocket {
    fun connect()
    fun emit(name: String, data: JsonElement, ack: ((JsonElement?) -> Unit)? = null)
    fun close()

    interface Listener {
        fun onConnected()
        fun onEvent(name: String, data: JsonElement?)
        fun onClosed(reason: String)
    }
}
