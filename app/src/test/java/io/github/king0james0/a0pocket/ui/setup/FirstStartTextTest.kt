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
    }

    /** James, 2026-12-21: "the chat so far" is said nowhere. */
    @Test fun noTextSaysSoFar() {
        all.forEach { assertTrue(it, "so far" !in it) }
        assertTrue("the check reads the texts", all.size > 10)
    }
}
