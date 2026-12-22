package io.github.king0james0.a0pocket.lite

import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.ui.chats.ServerLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** P2, P3: which files of the phone an A0 Lite chat may show, and which a reply names. A symbolic link: A0LitePicturesTest. */
class LiteFilesTest {
    @get:Rule val folder = TemporaryFolder()
    private val data by lazy { folder.newFolder("io.example.app") }
    private val work by lazy { File(data, "files/work").apply { mkdirs() } }
    private val chat by lazy { File(data, "files/a0lite/chats/abc").apply { mkdirs() } }

    private fun find(path: String) = LiteFiles.find(data, work, chat, path)
    private fun refusal(path: String) = runCatching { find(path) }.exceptionOrNull().let { (it as PocketApiException).message }

    @Test fun aFileInTheWorkFolderOrTheChatOpensByEachOfItsNames() {
        val cat = File(work, "cat.png").apply { writeText("x") }.canonicalFile
        val up = File(chat, "uploads/1.png").apply { parentFile!!.mkdirs(); writeText("x") }.canonicalFile
        for (path in listOf("cat.png", "./cat.png", "../work/cat.png", "/data/data/io.example.app/files/work/cat.png", "/data/user/0/io.example.app/files/work/cat.png", cat.path))
            assertEquals(path, cat, find(path))
        assertEquals(up, find("/data/data/io.example.app/files/a0lite/chats/abc/uploads/1.png"))
    }

    /** M2: a given file never replaces another, never leaves the folder, and its name cannot break the message's file line. */
    @Test fun aGivenFileGetsAFreeAndSafeName() {
        val uploads = File(work, "uploads").apply { mkdirs() }
        fun place(name: String) = LiteFiles.place(uploads, name).also { it.writeText("x") }.name
        assertEquals(listOf("cat.png", "cat-2.png", "cat-3.png"), List(3) { place("cat.png") })
        assertEquals(listOf("notes", "notes-2"), List(2) { place("notes") })
        assertEquals("_.._shared_prefs_x.xml", place("../../shared_prefs/x.xml"))
        assertEquals("a_ b_c.txt", place("a, b\nc.txt"))
        assertEquals("r\u00e9sum\u00e9 (1).pdf", place("r\u00e9sum\u00e9 (1).pdf"))
        assertEquals("file", place("..."))
        assertEquals("a long name keeps its ending", true, place("x".repeat(300) + ".jpg").let { it.length == 100 && it.endsWith(".jpg") })
    }

    /** M4: a picture every 2 s of a video, at most 10, and never one behind its end. */
    @Test fun aVideoGivesAtMostTenPicturesSpreadOverIt() {
        assertEquals(listOf(0L), LiteMedia.times(0))
        assertEquals(listOf(0L, 2000L), LiteMedia.times(3_000))
        assertEquals(listOf(0L, 2000L, 4000L, 6000L, 8000L), LiteMedia.times(10_000))
        assertEquals("a few ms more are no picture more", 5, LiteMedia.times(10_020).size)
        assertEquals(List(10) { it * 6000L }, LiteMedia.times(60_000))
        for (ms in 1L..70_000L step 37) assertEquals("$ms", true, LiteMedia.times(ms).let { it.size <= 10 && it.last() < ms })
    }

    @Test fun aFileAnywhereElseIsRefused() {
        val outside = "This file is outside A0 Lite's work folder."
        File(data, "files/a0lite/chats/other").mkdirs()
        for (path in listOf("files/a0lite/config/.a0lite/.env", "files/a0lite/chats/other/messages.jsonl", "files/workshop/x.txt", "shared_prefs/x.xml"))
            File(data, path).apply { parentFile!!.mkdirs(); writeText("x") }
        for (path in listOf("../a0lite/config/.a0lite/.env", "../workshop/x.txt", "../../shared_prefs/x.xml", "/data/data/io.example.app/shared_prefs/x.xml",
            "/data/data/io.example.app/files/work/../a0lite/chats/other/messages.jsonl", "/data/data/io.example.app2/files/work/cat.png", "/system/build.prop"))
            assertEquals(path, outside, refusal(path))
        assertEquals("a file that is gone says so", "This file is no longer on the phone.", refusal("gone.png"))
        assertEquals("a folder is no file", "This file is no longer on the phone.", refusal("."))
    }

    private fun named(reply: String) = ServerLinks.findLocal(reply) { runCatching { find(it) }.getOrNull() }

    @Test fun aReplyShowsThePicturesAndFilesItNames() {
        val cat = File(work, "my cat.png").apply { writeText("x") }.canonicalPath
        val notes = File(work, "notes.txt").apply { writeText("x") }.canonicalPath
        val own = "/data/data/io.example.app/files/work"
        val f = named("Here:\n![cat](sandbox:$own/my%20cat.png)\n[Download the notes](sandbox:$own/notes.txt)")
        assertEquals(listOf(cat), f.pictures)
        assertEquals(listOf(notes), f.files)
        assertEquals("Here:\n\n[Download the notes](sandbox:$own/notes.txt)", f.text)
        for (reply in listOf("[notes](notes.txt)", "It is $own/notes.txt.", "It is `$own/notes.txt`", "See file://$own/notes.txt and more.txt"))
            assertEquals(reply, listOf(notes), named(reply).files)
        val dog = File(work, "dog.svg").apply { writeText("x") }.canonicalPath
        assertEquals("an SVG is a picture, no file row", listOf(dog) to emptyList<String>(), named("[dog](sandbox:$own/dog.svg)").let { it.pictures to it.files })
        assertEquals("a drawn picture that is gone keeps its place, for its sentence", listOf("$own/gone.png"), named("![x](sandbox:$own/gone.png)").pictures)
    }

    @Test fun wordsAndForeignPathsMakeNoRow() {                              // CONTROL
        File(work, "notes.txt").writeText("x")
        val box = "```\n![x](notes.png)\n[x](notes.txt)\n```"
        for (reply in listOf("Read [the guide](https://example.org/notes.txt) or https://example.org/notes.txt", "The shell is /system/bin/sh.txt", "[x](missing.txt)",
            "[top](#notes.txt)", "[mail](mailto:notes.txt)", box)) {
            val f = named(reply)
            assertEquals(reply, f.text)
            assertTrue(reply, f.pictures.isEmpty() && f.files.isEmpty())
        }
    }

    @Test fun aTapInAnA0LiteChatFindsThePhonesFile() {
        fun path(uri: String) = (ServerLinks.target(uri, lite = true) as ServerLinks.Target.File).path
        assertEquals("/data/data/a/files/work/x y.png", path("sandbox:/data/data/a/files/work/x%20y.png"))
        assertEquals("/data/data/a/x.png", path("sandbox:///data/data/a/x.png"))
        assertEquals("cat.png", path("cat.png"))
        assertEquals("../secret.txt", path("../secret.txt"))
        assertEquals(ServerLinks.Target.Other, ServerLinks.target("tel:12345", lite = true))
        assertEquals("a server chat as before", ServerLinks.Target.Other, ServerLinks.target("sandbox:/mnt/data/x.png"))
        assertEquals("a server chat as before", ServerLinks.Target.Other, ServerLinks.target("cat.png"))
    }
}
