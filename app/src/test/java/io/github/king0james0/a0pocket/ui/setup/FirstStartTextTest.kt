package io.github.king0james0.a0pocket.ui.setup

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
        assertTrue("the agreement changed, so it is asked again", FirstStartText.VERSION >= 2)
    }

    /** James, 2026-12-21: "the chat so far" is said nowhere. */
    @Test fun noTextSaysSoFar() {
        all.forEach { assertTrue(it, "so far" !in it) }
        assertTrue("the check reads the texts", all.size > 10)
    }
}
