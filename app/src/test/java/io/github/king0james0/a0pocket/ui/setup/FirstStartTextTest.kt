package io.github.king0james0.a0pocket.ui.setup

import io.github.king0james0.a0pocket.lite.LiteModel.Kind
import io.github.king0james0.a0pocket.ui.settings.LiteModelText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstStartTextTest {
    private val pages = FirstStartText.ABOUT_LITE + FirstStartText.ABOUT_SERVER
    private val all = pages.map { it.second } + FirstStartText.AGREEMENT.flatMap { it.second }

    /** R5: A0 Lite's pages say what python3 brings, and that a command can reach a website. */
    @Test fun theA0LitePagesTellOfPythonAndTheWeb() {
        val lite = FirstStartText.ABOUT_LITE.toMap()
        assertTrue(lite["What it can do on a phone."]!!, "run Python" in lite["What it can do on a phone."]!!)
        assertTrue(lite["What leaves your phone."]!!, "A command can also reach a website" in lite["What leaves your phone."]!!)
        val point2 = FirstStartText.AGREEMENT.flatMap { it.second }.first { it.startsWith("2.") }
        assertTrue(point2, "can also send data to a website" in point2)
        assertTrue(point2, "Your phone's speech service can write out a voice note; on some phones it sends the sound to its maker." in point2)
        assertEquals("the agreement changed, so it is asked again", 3, FirstStartText.VERSION)
    }

    /** T1 (0.3.1): where a voice note, a picture and a search go, and that the model page names a price where there is one. */
    @Test fun theA0LitePagesTellOfPicturesVoiceAndSearch() {
        val lite = FirstStartText.ABOUT_LITE.toMap()
        for (words in listOf("the pictures and files you add", "A web search runs at that provider.", "A voice note goes to Gemini as sound",
            "often Google", "With a model on this phone, your messages stay on the phone.")) assertTrue(words, words in lite["What leaves your phone."]!!)
        assertTrue("photos, videos, voice notes and files" in lite["What it can do on a phone."]!!)
        assertTrue("the model page names the price" in lite["What it costs."]!!)
        for (kind in listOf(Kind.OPENAI, Kind.CLAUDE, Kind.GEMINI)) assertTrue(kind.label, "\$1" in LiteModelText.price(kind)!!)
        assertEquals(null, LiteModelText.price(Kind.PHONE))
    }

    /** James, 2026-12-21: "the chat so far" is said nowhere. */
    @Test fun noTextSaysSoFar() {
        all.forEach { assertTrue(it, "so far" !in it) }
        assertTrue("the check reads the texts", all.size > 10)
    }
}
