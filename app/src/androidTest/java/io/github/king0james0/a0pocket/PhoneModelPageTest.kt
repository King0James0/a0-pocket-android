package io.github.king0james0.a0pocket

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.lite.PhoneModel
import io.github.king0james0.a0pocket.lite.PhoneModel.Entry
import io.github.king0james0.a0pocket.ui.settings.LiteModelScreen
import io.github.king0james0.a0pocket.ui.settings.LiteModelText
import io.github.king0james0.a0pocket.ui.settings.PhoneModels
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** X2's page on a phone that has the engine (faked here, the rig has none): the list, the download, a damaged one, and use. */
@RunWith(AndroidJUnit4::class)
class PhoneModelPageTest {
    @get:Rule val ui = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val engine = PhoneModel.engine
    private val http = PhoneModel.http
    private val stub = StubModel()

    @After fun tearDown() {
        PhoneModel.engine = engine; PhoneModel.http = http
        File(app.filesDir, "models").deleteRecursively()
        LiteModel.clear(); stub.close()
    }

    private fun count(text: String) = ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size
    private fun see(text: String) = ui.waitUntil("not seen: $text", 20_000) { count(text) > 0 }
    private fun shot(name: String) {
        ui.waitForIdle()
        val dir = File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { b -> File(dir, "x-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun thePageOffersTheTestedModelWithItsNeeds() {
        PhoneModel.engine = { File(it.packageCodePath) }                     // any file: the page asks only whether there is one
        ui.setContent { LiteModelScreen(onBack = {}) }
        ui.onNodeWithText("This phone").performScrollTo().performClick()
        see("Download a phone model")
        see("Qwen3.5 0.8B for A0 Lite. Tested. Download: 501 MB. Needs 3 GB of memory. Licence: Apache 2.0, Copyright 2026 Alibaba Cloud. Changed: trained for A0 Lite.")
        see("This downloads 501 MB. Use Wi-Fi if your mobile data is limited.")
        assertEquals("the old model is not offered", 0, count("Qwen3.5 0.8B. Tested."))
        for (gone in listOf("API key", "Test", "Save")) assertEquals("a phone model has no $gone", 0, ui.onAllNodes(hasText(gone)).fetchSemanticsNodes().size)
        shot("6-phone-model")
    }

    /** Someone with the model of 0.3.1 keeps it until they delete it. */
    @Test fun theOldModelStaysWhereItIsAndGoesWhenDeleted() {
        val old = PhoneModel.LIST.single { it.old }
        val file = PhoneModel.file(app, old).apply { parentFile!!.mkdirs(); writeText("x") }
        val used = mutableListOf<String?>()
        ui.setContent { Column { PhoneModels(inUse = old.name) { used += it?.name } } }
        see("Qwen3.5 0.8B. Tested."); see("In use"); see("Qwen3.5 0.8B for A0 Lite."); shot("9-old-model")
        ui.onNodeWithText("Delete the model").performClick()
        ui.waitUntil("the old model goes", 5_000) { count("Qwen3.5 0.8B. Tested.") == 0 }
        assertEquals(listOf<String?>(null), used)
        assertTrue(!file.exists())
    }

    @Test fun aDownloadIsCheckedBeforeItCanBeUsed() {
        PhoneModel.http = stub.client()
        val good = Entry("Good one", "good.gguf", StubModel.FILE.size.toLong(), 1_000_000_000, stub.url.removeSuffix("/v1") + "/file", sha256(File(app.cacheDir, "f").apply { writeBytes(StubModel.FILE) }), "MIT")
        val bad = good.copy(name = "Bad one", file = "bad.gguf", sha256 = "0".repeat(64))
        val big = good.copy(name = "Big one", file = "big.gguf", memory = Long.MAX_VALUE)
        val used = mutableListOf<String?>()
        var list by androidx.compose.runtime.mutableStateOf(listOf(bad, big))
        ui.setContent { Column { PhoneModels(inUse = null, list = list) { used += it?.name } } }
        assertEquals("too big for this phone", 0, count("Big one"))
        ui.onNodeWithText("Download").performClick()
        see(PhoneModel.DAMAGED); shot("7-damaged")
        assertTrue("nothing is kept", File(app.filesDir, "models").list().orEmpty().isEmpty())
        list = listOf(good)
        ui.waitForIdle()
        ui.onNodeWithText("Download").performClick()
        see("Use this model"); shot("8-downloaded")
        assertEquals("the old problem is gone", 0, count(PhoneModel.DAMAGED))
        ui.onNodeWithText("Use this model").performClick()
        ui.onNodeWithText("Delete the model").performClick()
        see("This downloads")
        assertEquals(listOf("Good one"), used)
        list = listOf(big)
        see(LiteModelText.TOO_BIG)
    }

    private operator fun <T> androidx.compose.runtime.MutableState<T>.getValue(o: Any?, p: kotlin.reflect.KProperty<*>) = value
    private operator fun <T> androidx.compose.runtime.MutableState<T>.setValue(o: Any?, p: kotlin.reflect.KProperty<*>, v: T) { value = v }
}
