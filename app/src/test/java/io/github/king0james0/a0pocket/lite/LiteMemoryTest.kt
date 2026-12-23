package io.github.king0james0.a0pocket.lite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import kotlin.concurrent.thread

/** K1: the memory's one file: what goes in, what is refused, and what a line looks like. */
class LiteMemoryTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var file: File

    @Before fun setUp() { file = File(folder.root, "root/AGENTS.md") }

    private fun texts() = LiteMemory.lines(file).map { it.text }
    private fun refused(work: () -> Unit) = runCatching(work).exceptionOrNull().let { (it as LiteMemory.Refused).message.orEmpty() }

    @Test fun aLineIsKeptWithItsDate() {
        assertEquals("Saved to memory: Lives in Rome.", LiteMemory.add(file, "  Lives in\n Rome. "))
        assertTrue(file.readText(), "- ${LocalDate.now()}: Lives in Rome.\n" in file.readText())
        LiteMemory.add(file, "lives in rome.")
        assertEquals("the same words are one line", listOf("Lives in Rome."), texts())
        LiteMemory.add(file, "Likes short answers.")
        assertEquals(listOf("Lives in Rome.", "Likes short answers."), texts())
        assertTrue(refused { LiteMemory.add(file, " \n ") }.isNotEmpty())
    }

    @Test fun aLineIsForgottenByItsWords() {
        listOf("Likes tea.", "Likes tea with milk.", "Lives in Rome.").forEach { LiteMemory.add(file, it) }
        val two = refused { LiteMemory.forget(file, "likes") }
        assertTrue(two, "Likes tea.\nLikes tea with milk." in two)
        assertTrue(refused { LiteMemory.forget(file, "Paris") }.let { "No line" in it && "Lives in Rome." in it })
        refused { LiteMemory.forget(file, " ") }
        assertEquals("nothing went so far", 3, texts().size)
        assertEquals("the whole line wins", "Removed from memory: Likes tea.", LiteMemory.forget(file, "likes tea."))
        assertEquals("Removed from memory: Lives in Rome.", LiteMemory.forget(file, "rome"))
        assertEquals(listOf("Likes tea with milk."), texts())
        LiteMemory.forget(file, "milk")
        assertFalse("an empty memory is no file, so no section in the chat", file.exists())
    }

    @Test fun thePageChangesDeletesAndClears() {
        LiteMemory.add(file, "Likes tea."); LiteMemory.add(file, "Lives in Rome.")
        LiteMemory.change(file, LiteMemory.lines(file)[0], "Likes coffee.")
        assertEquals("in its place", listOf("Likes coffee.", "Lives in Rome."), texts())
        LiteMemory.change(file, LiteMemory.lines(file)[0], "Lives in Rome.")
        assertEquals("changed into a line that is there", listOf("Lives in Rome."), texts())
        LiteMemory.delete(file, LiteMemory.lines(file)[0])
        assertEquals(emptyList<String>(), texts())
        LiteMemory.add(file, "One."); LiteMemory.add(file, "Two."); LiteMemory.clear(file)
        assertFalse(file.exists())
    }

    @Test fun aFullMemorySaysSoAndLosesNothing() {
        val line = "word ".repeat(30)
        var n = 0
        val said = refused { while (n < 100) { LiteMemory.add(file, "$n $line"); n++ } }
        assertEquals(LiteMemory.FULL, said)
        assertEquals(n, texts().size)
        assertTrue("${file.length()}", n > 20 && file.length() <= LiteMemory.LIMIT)
        LiteMemory.forget(file, "0 $line".trim())
        LiteMemory.add(file, "there is room again")
    }

    @Test fun secretsAreRefused() {
        // made up, or the card companies' own test numbers
        for (text in listOf("My password is hunter2", "Password for the wifi: tulip", "PIN = 4711", "the api key is abc",
            "sk" + "-throwaway-123456", "AIza" + "SyThrowaway00", "Use 9f8e7d6c5b4a39281706f5e4d3c2b1a0", "Card 4111 1111 1111 1111", "4111-1111-1111-1111","Card 378282246310005"))
            assertEquals(text, LiteMemory.SECRET, refused { LiteMemory.add(file, text) })
        assertFalse(file.exists())
        for (text in listOf("Uses a password manager", "Favorite token is SOL", "Phone 416 555 0100", "Card 4111 1111 1111 1112 has a wrong check digit",
            "Works on supercalifragilisticexpialidocious things", "Born 1980-01-02, moved 2019-05-06", "Likes to pin photos", "Site: https://example.com/a-long-name-of-2024"))
            assertEquals("CONTROL", LiteMemory.SAVED + text, LiteMemory.add(file, text))
    }

    /** A line that something else wrote into the file is shown and kept, not lost. */
    @Test fun aLineWithoutADateStays() {
        LiteMemory.add(file, "Likes tea.")
        file.appendText("- by hand\nplain words\n")
        LiteMemory.add(file, "Lives in Rome.")
        assertEquals(listOf("Likes tea.", "by hand", "plain words", "Lives in Rome."), texts())
    }

    @Test fun manyAtOnceLoseNoLine() {
        (1..20).map { thread { LiteMemory.add(file, "fact $it") } }.forEach { it.join() }
        assertEquals((1..20).map { "fact $it" }.toSet(), texts().toSet())
    }

    @Test fun theFileIsInNoBackup() {
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        assertEquals("cloud and phone to phone", 2, Regex(Regex.escape("path=\"a0lite/config/.a0lite/AGENTS.md\"")).findAll(rules).count())
    }
}
