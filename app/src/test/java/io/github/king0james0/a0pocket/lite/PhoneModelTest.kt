package io.github.king0james0.a0pocket.lite

import io.github.king0james0.a0pocket.lite.PhoneModel.Entry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

/** X2 without the engine: which models a phone is offered, and that only the pinned bytes ever become a model. */
class PhoneModelTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = ByteArray(600_000) { (it * 31).toByte() }
    @Volatile private var served = model
    @Volatile private var endless = false
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).also { s ->
        thread(isDaemon = true) {
            while (!s.isClosed) runCatching {
                s.accept().use { c ->
                    val path = c.getInputStream().bufferedReader().let { r -> r.readLine().also { while (r.readLine().isNotEmpty()) Unit } }
                    val out = c.getOutputStream()
                    if ("/m.gguf" !in path) out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    else {
                        out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(served)
                        while (endless) Thread.sleep(20)
                    }
                }
            }
        }
    }
    private fun entry(path: String = "m.gguf") = Entry("M", "m.gguf", model.size.toLong(), 2_000_000_000, "http://127.0.0.1:${server.localPort}/$path",
        MessageDigest.getInstance("SHA-256").digest(model).joinToString("") { "%02x".format(it) }, "MIT")
    private val to by lazy { File(folder.root, "models/m.gguf") }

    @After fun tearDown() = server.close()

    private fun problem(e: Entry = entry()) = runBlocking { runCatching { PhoneModel.fetch(e, to) }.exceptionOrNull()?.message }
    private fun left() = to.parentFile!!.list().orEmpty().toList()

    @Test fun thePinnedBytesBecomeTheModel() {
        assertEquals(null, problem())
        assertArrayEquals(model, to.readBytes())
        assertEquals("no part stays", listOf("m.gguf"), left())
    }

    @Test fun anythingElseIsDeletedAndSaysSo() {
        val changed = model.copyOf().also { it[300_000]++ }
        for ((what, bytes) in listOf("one byte changed" to changed, "cut short" to model.copyOf(model.size - 1), "too long" to model + 1)) {
            served = bytes
            assertEquals(what, PhoneModel.DAMAGED, problem())
            assertEquals(what, emptyList<String>(), left())
        }
        assertEquals("The download server answered 404. Try again later.", problem(entry("gone")))
    }

    @Test fun cancelStopsAndLeavesNothing() = runBlocking {
        served = model.copyOf(400_000); endless = true
        val run = async(Dispatchers.IO) { PhoneModel.fetch(entry(), to) }
        while ((PhoneModel.download.value?.got ?: 0) < 262_144) Thread.sleep(10)
        run.cancel(); endless = false
        assertTrue(runCatching { run.await() }.exceptionOrNull() is CancellationException)
        assertEquals(emptyList<String>(), left())
    }

    @Test fun aModelTooBigForThePhoneIsNotOffered() {
        assertEquals(PhoneModel.LIST, PhoneModel.fitting(7_300_000_000, PhoneModel.LIST))
        assertEquals(emptyList<Entry>(), PhoneModel.fitting(2_900_000_000, PhoneModel.LIST))
        for (e in PhoneModel.LIST) assertTrue(e.name, e.url.startsWith("https://") && Regex("[0-9a-f]{64}").matches(e.sha256) && e.url.endsWith("/${e.file}"))
        assertEquals("one model to download", 1, PhoneModel.LIST.count { !it.old })
    }

    @Test fun theEngineUsesTheStrongCoresOfAnyPhone() {
        for ((want, phone) in listOf(4 to List(4) { 228 } + List(4) { 1024 },            // James's phone, as it says itself
            8 to List(6) { 760 } + List(2) { 1024 }, 8 to List(8) { 1024 },              // made up: two newer kinds, all cores strong
            6 to List(2) { 250 } + List(5) { 800 } + 1024)) assertEquals("$phone", want, PhoneModel.threads(phone, phone.size))
        assertEquals("a phone that does not say", 4, PhoneModel.threads(emptyList(), 8))
        assertEquals(1, PhoneModel.threads(emptyList(), 1))
    }

    @Test fun thePhoneModelsConfigLeavesA0LitesOwnLimits() {
        val old = JsonObject(mapOf("context" to JsonObject(emptyMap())))                      // as 0.3.1 wrote it for the phone model
        val phone = LiteModel.configure(old, LiteModel.Choice(LiteModel.Kind.PHONE, "https://127.0.0.1:5/v1", "M", "k", "c"))
        assertTrue("A0 Lite does not shorten the chat for it", "context" !in phone)
        assertEquals("This phone", (phone["providers"]!!.jsonObject["phone"]!!.jsonObject["title"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("a removed model leaves no trace but its address", setOf("providers"), LiteModel.without(phone).keys)
        val other = JsonObject(mapOf("provider" to kotlinx.serialization.json.JsonPrimitive("mine")))
        assertEquals("CONTROL: a provider the app did not write stays", other, LiteModel.without(other))
    }
}
