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
        assertTrue(point2, "the agent can also send data to a website, for example to search the web or read a page" in point2)
        assertEquals("the agreement changed, so it is asked again", 4, FirstStartText.VERSION)
    }

    /** "prices change too much, we should not track or display price" (James, 2026-12-22): no "$" with a digit in any text of the app. */
    @Test fun noTextOfTheAppNamesAPrice() {
        val price = Regex("(\\\\?\\$|€|£)\\d")
        val files = java.io.File("src/main").walk().filter { it.isFile && it.extension in setOf("kt", "py", "xml") }.toList()
        val found = files.flatMap { f -> f.readLines().filter { price.containsMatchIn(it) && !it.trimStart().startsWith("*") }.map { "${f.name}: ${it.trim()}" } }
        assertEquals(emptyList<String>(), found)
        assertTrue("CONTROL: the check reads the files and knows a price", files.size > 60 && price.containsMatchIn("usually \\$" + "5"))
    }

    /** T1 (0.3.1, 0.3.2): where a voice note, a picture, a search and the memory go, and who can bill what. */
    @Test fun theA0LitePagesTellOfPicturesVoiceAndSearch() {
        val lite = FirstStartText.ABOUT_LITE.toMap()
        for (words in listOf("the pictures and files you add", "a web search runs at that provider.", "A voice note goes to Gemini as sound",
            "often Google", "DuckDuckGo, Bing, Brave or Yahoo", "What A0 Lite remembers about you goes to that provider", "A picture request goes to",
            "your messages stay on the phone, but web searches and web pages still use the internet")) assertTrue(words, words in lite["What leaves your phone."]!!)
        assertTrue("photos, videos, voice notes and files" in lite["What it can do on a phone."]!!)
        assertTrue("your provider's own page has the prices" in lite["What it costs."]!!)
        for (kind in listOf(Kind.OPENAI, Kind.CLAUDE, Kind.GEMINI)) assertTrue(kind.label, "can bill" in LiteModelText.extras(kind)!!)
        assertEquals(null, LiteModelText.extras(Kind.PHONE))
    }

    /** James, 2026-12-21: "the chat so far" is said nowhere. */
    @Test fun noTextSaysSoFar() {
        all.forEach { assertTrue(it, "so far" !in it) }
        assertTrue("the check reads the texts", all.size > 10)
    }
}
