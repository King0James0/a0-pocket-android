package io.github.king0james0.a0pocket.lite

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * R2 (0.3.2): a page as Android's own web view builds it, on no screen: for a page whose text a script writes, and for the
 * search sites. It keeps its own name, starts each page with no cookies, opens no files, and reaches the open internet only ([OpenOnly]).
 */
object LiteWeb {
    class Page(val url: String, val html: String)

    private const val SECONDS = 25L
    private const val LOOK_MS = 500L                          // between two looks at how much text there is
    private const val HTML = 5_000_000                        // characters of one page
    private const val LENGTH = "document.body ? document.body.textContent.length : 0"
    private const val WHOLE = "(function(){document.querySelectorAll('script,style,svg,link').forEach(function(e){e.remove()});" +
        "return document.documentElement.outerHTML.slice(0,$HTML)})()"
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var door: OpenOnly? = null

    /**
     * Before the first web view of a process. The web view asks Java's own proxy settings for its way out, and [OpenOnly]
     * is that way: it sees every address, also those of a redirect, a script or a web socket, which a WebViewClient does
     * not. Android refuses one web view folder to two processes, so each `:a0lite` has one of its own.
     */
    private fun ready() {
        if (door != null) return
        Application.getProcessName().substringAfter(':', "").let { if (it.isNotEmpty()) WebView.setDataDirectorySuffix(it) }
        door = OpenOnly().also { d ->
            for (kind in listOf("http", "https")) {
                System.setProperty("$kind.proxyHost", "127.0.0.1")
                System.setProperty("$kind.proxyPort", "${d.port}")
            }
        }
    }

    /** How many connections went through [OpenOnly]: a test's proof that the web view uses it. */
    internal val passed get() = door?.passed ?: 0

    /** Loads [url]; [done] gets the page once, or null when it did not open. Main thread. The answer ends the load. */
    @SuppressLint("SetJavaScriptEnabled")
    fun load(context: Context, url: String, done: (Page?) -> Unit): () -> Unit {
        ready()
        // a page's cookies live as long as the page: Yahoo opens its results only to a browser that keeps one (2026-12-22)
        CookieManager.getInstance().apply { removeAllCookies(null); setAcceptCookie(true) }
        val web = WebView(context)
        var over = false
        fun end(page: Page?) {
            if (over) return
            over = true
            web.stopLoading()
            web.clearCache(true)
            web.destroy()
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
            done(page)
        }
        fun take() {
            if (over) return
            val at = web.url ?: url
            web.evaluateJavascript(WHOLE) { said ->
                val html = runCatching { (Json.parseToJsonElement(said) as? JsonPrimitive)?.contentOrNull }.getOrNull()
                end(html?.let { Page(at, it) })
            }
        }
        fun look(before: Int) {                               // a script may still write: the text is there when it no longer grows
            if (over) return
            web.evaluateJavascript(LENGTH) { said ->
                val now = said.toIntOrNull() ?: 0
                if (now > 0 && now == before) take() else main.postDelayed({ look(now) }, LOOK_MS)
            }
        }
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            loadsImagesAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        val side = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        web.measure(side, side)
        web.layout(0, 0, 1080, 1920)
        web.webViewClient = object : WebViewClient() {
            private var looking = false
            override fun onPageFinished(view: WebView, at: String?) { if (!looking) { looking = true; look(0) } }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) { if (request.isForMainFrame) end(null) }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, answer: WebResourceResponse) { if (request.isForMainFrame) end(null) }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { end(null); return true }   // false ends the app's process
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val to = request.url.toString()
                if (to.startsWith("https://")) return false
                if (to.startsWith("http://") && request.isForMainFrame) view.loadUrl("https" + to.removePrefix("http"))
                return true
            }
            // the web view does not ask a proxy for the phone itself
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (allowed(request.url.scheme, request.url.host)) null
                else WebResourceResponse("text/plain", "utf-8", 403, "Refused", emptyMap(), ByteArray(0).inputStream())
        }
        main.postDelayed({ take() }, SECONDS * 1000)
        main.postDelayed({ end(null) }, (SECONDS + 5) * 1000)  // a page whose script never lets go
        web.loadUrl(url)
        return { end(null) }
    }

    internal fun allowed(scheme: String?, host: String?): Boolean = when (scheme) {
        "data", "blob", "about" -> true
        "https" -> host != null && !own(host)
        else -> false
    }

    /** A name or a number that is the phone itself or its network, before any look-up. */
    internal fun own(host: String): Boolean {
        val name = host.trim('[', ']').trimEnd('.').lowercase()
        if (name == "localhost" || listOf(".localhost", ".local", ".internal", ".lan", ".home.arpa").any(name::endsWith)) return true
        val number = ':' in name || name.all { it.isDigit() || it == '.' }
        return number && !open(runCatching { InetAddress.getByName(name) }.getOrNull() ?: return true)
    }

    /** Whether an address is on the open internet; web.py's `public` has the same rule for the pages Python reads. */
    internal fun open(address: InetAddress): Boolean {
        val b = address.address.map { it.toInt() and 0xff }
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) return false
        if (address is Inet6Address) {
            val inner = when {
                b[0] == 0x20 && b[1] == 0x02 -> b.subList(2, 6)                                              // 6to4
                b.take(12) == listOf(0, 0x64, 0xff, 0x9b, 0, 0, 0, 0, 0, 0, 0, 0) -> b.takeLast(4)           // NAT64, as mobile networks use
                else -> return b[0] and 0xe0 == 0x20 && !(b[0] == 0x20 && b[1] == 0x01 && (b[2] < 2 || b[2] == 0x0d && b[3] == 0xb8))
            }
            return open(InetAddress.getByAddress(ByteArray(4) { inner[it].toByte() }))
        }
        // open: 198.18.*, 198.19.* and 192.0.0.*, which a VPN app or a network filter may answer for any name, to send it on itself
        return !(b[0] == 0 || b[0] >= 240 || b[0] == 100 && b[1] in 64..127 || b[0] == 198 && b[1] == 51 && b[2] == 100 ||
            b[0] == 192 && b[1] == 0 && b[2] == 2 || b[0] == 203 && b[1] == 0 && b[2] == 113)
    }
}

/**
 * A door on 127.0.0.1 that connects to the open internet and to nothing else. It looks a name up once, checks every
 * address of it, and connects to one of those. It passes sealed (TLS) bytes on and reads none of them.
 */
internal class OpenOnly(
    private val lookup: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    private val connect: (InetAddress, Int) -> Socket = { to, port -> Socket().apply { connect(InetSocketAddress(to, port), 10_000) } },
) : AutoCloseable {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port get() = server.localPort
    @Volatile var passed = 0; private set

    init {
        thread(isDaemon = true, name = "web-door") {
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: continue
                thread(isDaemon = true, name = "web-door-1") { runCatching { s.use(::serve) } }
            }
        }
    }

    override fun close() = server.close()

    private fun serve(from: Socket) {
        from.soTimeout = IDLE_MS
        val input = from.getInputStream()
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val c = input.read()
            if (c < 0 || head.length > 16_384) return
            head.append(c.toChar())
        }
        fun say(status: String) = from.getOutputStream().run { write("HTTP/1.1 $status\r\n\r\n".toByteArray()); flush() }
        val asked = Regex("^CONNECT (\\S+):(\\d{1,5}) ").find(head) ?: return say("403 Forbidden")       // plain http, too
        val host = asked.groupValues[1].trim('[', ']')
        if (LiteWeb.own(host)) return say("403 Forbidden")
        val found = runCatching { lookup(host) }.getOrDefault(emptyList())
        if (found.isEmpty()) return say("502 Bad Gateway")
        if (!found.all(LiteWeb::open)) return say("403 Forbidden")
        val to = found.firstNotNullOfOrNull { runCatching { connect(it, asked.groupValues[2].toInt()) }.getOrNull() } ?: return say("502 Bad Gateway")
        to.use {
            to.soTimeout = IDLE_MS
            passed++
            say("200 OK")
            val back = thread(isDaemon = true, name = "web-door-2") { copy(to.getInputStream(), from.getOutputStream()); runCatching { from.shutdownOutput() } }
            copy(input, to.getOutputStream())
            runCatching { to.shutdownOutput() }
            back.join()
        }
    }

    private fun copy(from: InputStream, to: OutputStream) {
        runCatching {
            val buf = ByteArray(16 * 1024)
            while (true) { val n = from.read(buf); if (n < 0) break; to.write(buf, 0, n); to.flush() }
        }
    }

    private companion object { const val IDLE_MS = 60_000 }
}
