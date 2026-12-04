package io.github.king0james0.a0pocket.live

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.demo.DemoServer
import io.github.king0james0.a0pocket.inbox.InboxRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

/**
 * The paired server, in memory. A3 (pairing) fills [url] and [key] from its Keystore-backed store and
 * clears them on "Forget this server"; nothing here is written to plain preferences.
 */
object PocketServer {
    @Volatile var url: String? = null
    @Volatile var key: String? = null
}

/** The app's one live line and what-is-new list. The Application drives it from the process lifecycle. */
object Live {
    private val http = OkHttpClient.Builder().addInterceptor(DemoServer.interceptor).build()
    private val api: () -> PocketApi? = { PocketServer.url?.let { u -> PocketApi(u, { PocketServer.key }, http) } }
    val inbox = InboxRepository(api)

    val line = LiveLine(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        api = api,
        key = { PocketServer.key },
        inbox = inbox,
        socket = { listener ->
            if (ConfigManager.demoMode) DemoServer.socket(listener)            // A10: the demo's socket, no network
            else SocketIoJava(http, PocketServer.url.orEmpty(), listener)
        },
    )
}
