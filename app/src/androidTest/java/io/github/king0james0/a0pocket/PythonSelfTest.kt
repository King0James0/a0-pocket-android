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
 * version, the imports A0 Lite needs, one https call that works with Android's certificates, and three servers inside
 * the script (127.0.0.1, certificates made for this run) that Python refuses for the certificate, each for its own
 * reason. CONTROL: a fourth one with a valid certificate is accepted, so "refused" means the check.
 */
@RunWith(AndroidJUnit4::class)
class PythonSelfTest {
    @Test fun pythonStartsAndPassesTheSelfTest() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val app = ins.targetContext
        val script = File(app.cacheDir, "python_selftest.py")
        ins.context.assets.open("python_selftest.py").use { input -> script.outputStream().use { input.copyTo(it) } }
        val result = File(app.cacheDir, "python_selftest.txt").apply { delete() }

        val ca = ThrowawayCa()
        val certificates = File(app.cacheDir, "selftest-certificates").apply { mkdirs() }
        mapOf("ca" to ca.pem, "good" to ca.issue().pem, "expired" to ca.issue(untilMs = -60_000).pem,
            "self-signed" to ThrowawayCa.selfSigned().pem, "wrong-host" to ca.issue(ip = "127.0.0.2").pem)
            .forEach { (name, pem) -> File(certificates, "$name.pem").writeText(pem) }

        assertEquals(0, PythonRuntime.run(app, listOf(script.path, result.path, certificates.path)))

        val lines = result.readLines()
        assertTrue(lines.toString(), lines.first().startsWith("version 3.14."))
        listOf("ssl", "asyncio", "urllib.request", "pty", "termios", "compression.zstd", "zipfile._path").forEach { name ->
            assertTrue(lines.toString(), "import $name PASS" in lines)
        }
        assertTrue(lines.toString(), lines.any { it == "https good PASS 200" })
        assertTrue(lines.toString(), "https local good PASS 200" in lines)
        // OpenSSL's reasons: the certificate has expired, signs itself, is for another address
        mapOf("expired" to 10, "self-signed" to 18, "wrong-host" to 64).forEach { (name, reason) ->
            assertTrue(lines.toString(), "https bad $name PASS refused SSLCertVerificationError $reason" in lines)
        }
        assertTrue(lines.toString(), lines.none { "FAIL" in it })
    }
}
