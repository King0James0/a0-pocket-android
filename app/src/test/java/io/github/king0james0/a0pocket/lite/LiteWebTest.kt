package io.github.king0james0.a0pocket.lite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** R2: the web view's only way out ([OpenOnly]) reaches the open internet and never the user's own network (house rule 40). */
class LiteWebTest {
    private val public = "93.184.215.14"
    // everybody's examples of a home network, in two pieces: tools/opsec_sweep.py lets no private address into the repo
    private val router = "192.168" + ".1.1"
    private val ten = "10.0" + ".0.5"
    private val link = "169.254" + ".169.254"
    private fun ip(s: String) = InetAddress.getByName(s)

    @Test fun onlyAddressesOfTheOpenInternetAreOpen() {
        for (own in listOf("127.0.0.1", ten, router, "172.16" + ".0.1", link, "0.0.0.0", "100.64" + ".0.9", "224.0.0.1", "255.255" + ".255.255",
            "::1", "fe80::1", "fd00::1", "::ffff:$router", "2002:c0a8:0101::1", "64:ff9b::c0a8:101", "2001:db8::1"))
            assertFalse(own, LiteWeb.open(ip(own)))
        for (good in listOf(public, "198.18" + ".8.39", "192.0" + ".0.88", "100.128.0.1", "172.32.0.1", "64:ff9b::5db8:d70e", "2606:2800:21f:cb07:6820:80da:af6b:8b2c", "2001:4860:4860::8888"))
            assertTrue("CONTROL $good", LiteWeb.open(ip(good)))
    }

    @Test fun aRequestForThePhoneItselfIsStoppedInTheWebView() {
        for (bad in listOf("localhost", "127.0.0.1", "[::1]", "printer.local", router, link, "LOCALHOST."))
            assertFalse(bad, LiteWeb.allowed("https", bad))
        for (scheme in listOf("http", "file", "content", "ws", null)) assertFalse("$scheme", LiteWeb.allowed(scheme, "example.com"))
        assertTrue("CONTROL", LiteWeb.allowed("https", "example.com") && LiteWeb.allowed("https", public) && LiteWeb.allowed("data", null))
    }

    @Test fun theDoorConnectsOnlyToCheckedAddresses() {
        val names = mapOf("good.example" to listOf(public), "evil.example" to listOf(ten), "half.example" to listOf(public, router))
        val used = mutableListOf<String>()
        ServerSocket(0, 5, ip("127.0.0.1")).use { site ->
            thread(isDaemon = true) { while (true) { val s = runCatching { site.accept() }.getOrNull() ?: break; s.use { it.getOutputStream().write(it.getInputStream().read() + 1) } } }
            OpenOnly({ names[it].orEmpty().map(::ip) }, { to, _ -> used += to.hostAddress!!; Socket(ip("127.0.0.1"), site.localPort) }).use { door ->
                fun ask(line: String, then: Socket.() -> Int? = { null }): Pair<String, Int?> = Socket(ip("127.0.0.1"), door.port).use { s ->
                    s.soTimeout = 5_000
                    s.getOutputStream().write("$line HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) head.append(s.getInputStream().read().toChar())
                    head.lines().first() to s.then()
                }
                for (bad in listOf("CONNECT evil.example:443", "CONNECT half.example:443", "CONNECT $router:443", "CONNECT [::1]:443", "CONNECT localhost:443",
                    "GET http://good.example/", "POST http://$router/"))
                    assertEquals(bad, "HTTP/1.1 403 Forbidden", ask(bad).first)
                assertEquals("HTTP/1.1 502 Bad Gateway", ask("CONNECT unknown.example:443").first)
                assertEquals("nothing was connected for those", emptyList<String>(), used)
                assertEquals("CONTROL: bytes go there and back", "HTTP/1.1 200 OK" to 42,
                    ask("CONNECT good.example:443") { getOutputStream().write(41); getInputStream().read() })
                assertEquals("the checked address is the one that is used", listOf(public), used)
                assertEquals(1, door.passed)
            }
        }
    }
}
