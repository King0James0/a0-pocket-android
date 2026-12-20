package io.github.king0james0.a0pocket

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.python.PythonRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * L1: the app starts python.org's Python 3.14 by JNI and runs python_selftest.py (this test's own asset): the
 * version, the imports A0 Lite needs, one https call that works with Android's certificates and three hosts with
 * bad certificates that Python refuses for the certificate. CONTROL: each bad host is a real host that answers,
 * so "refused" means the check, and the good call proves the certificates arrived.
 */
@RunWith(AndroidJUnit4::class)
class PythonSelfTest {
    @Test fun pythonStartsAndPassesTheSelfTest() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val app = ins.targetContext
        val script = File(app.cacheDir, "python_selftest.py")
        ins.context.assets.open("python_selftest.py").use { input -> script.outputStream().use { input.copyTo(it) } }
        val result = File(app.cacheDir, "python_selftest.txt").apply { delete() }

        assertEquals(0, PythonRuntime.run(app, listOf(script.path, result.path)))

        val lines = result.readLines()
        assertTrue(lines.toString(), lines.first().startsWith("version 3.14."))
        listOf("ssl", "asyncio", "urllib.request", "pty", "termios", "compression.zstd", "zipfile._path").forEach { name ->
            assertTrue(lines.toString(), "import $name PASS" in lines)
        }
        assertTrue(lines.toString(), lines.any { it == "https good PASS 200" })
        listOf("expired.badssl.com", "self-signed.badssl.com", "wrong.host.badssl.com").forEach { host ->
            assertTrue(lines.toString(), lines.any { it.startsWith("https bad $host PASS refused SSLCertVerificationError") })
        }
        assertTrue(lines.toString(), lines.none { "FAIL" in it })
    }
}
