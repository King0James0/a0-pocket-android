package io.github.king0james0.a0pocket

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.python.PythonRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * L2's soak (pre-flight row 2): 1,000 starts of A0 Lite's own shell under load, 0 hangs. Python runs once per
 * process, so this class runs alone (`am instrument -e class ...A0LiteSoakTest`). `-e starts N` runs N instead.
 * Its CONTROL: a start whose prompt never comes (the shell without `ENV=/dev/null`) counts as a hang.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteSoakTest {
    @Test fun aThousandShellStartsUnderLoad() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val app = ins.targetContext.applicationContext
        val starts = InstrumentationRegistry.getArguments().getString("starts") ?: "1000"
        val script = File(app.cacheDir, "a0lite_soak.py")
        ins.context.assets.open("a0lite_soak.py").use { input -> script.outputStream().use { input.copyTo(it) } }
        val result = File(app.cacheDir, "a0lite_soak.txt").apply { delete() }
        val a0lite = File(PythonRuntime.home(app), "app/a0lite")
        val code = PythonRuntime.run(app, listOf(script.path, result.path, starts, a0lite.path), A0Lite.work(app)) { A0Lite.prepare(app, it) }
        val line = result.takeIf { it.isFile }?.readText()?.trim() ?: "no result file"
        println(line)
        assertEquals("Python's exit status ($line)", 0, code)
        assertTrue(line, "ok=$starts hangs=0 fails=0" in line)
    }
}
