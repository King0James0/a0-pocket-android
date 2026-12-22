package io.github.king0james0.a0pocket.lite

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.webkit.MimeTypeMap
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.chats.Picked
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The files of A0 Lite's chats: what the agent makes and what the user gives it, both on this phone. */
object LiteFiles {
    /**
     * The file behind a [path] that a chat names. Only A0 Lite's work folder and the open [chat]'s own folder are
     * open: a path that ends anywhere else, also through `..` or a symbolic link, is refused with a sentence.
     */
    fun find(context: Context, chat: String?, path: String): File =
        find(context.dataDir, A0Lite.work(context), chat?.let { File(A0Lite.chats(context), it) }, path)

    internal fun find(data: File, work: File, chat: File?, path: String): File {
        // Android has two names for an app's own folder: /data/data/<app> and /data/user/<n>/<app>
        val own = Regex("^/data/(?:data|user/\\d+)/${Regex.escape(data.name)}(?=/)").find(path)
            ?.let { data.path + path.substring(it.range.last + 1) } ?: path
        val named = if (own.startsWith("/") || File(own).isAbsolute) File(own) else File(work, own)
        val real = runCatching { named.canonicalFile }.getOrNull()
        if (real == null || listOfNotNull(work, chat).none { real.toPath().startsWith(it.canonicalFile.toPath()) })
            throw PocketApiException(0, "path_forbidden", "This file is outside A0 Lite's work folder.")
        if (!real.isFile) throw PocketApiException(0, "not_found", "This file is no longer on the phone.")
        return real
    }

    private const val UPLOADS = "uploads"
    /** M2: the last line of a message with files, which tells the agent where they are; the chat shows the files instead. */
    private val LINE = Regex("(?:^|\n\n)Files: ($UPLOADS/[^\n]+)$")

    /** F1: the start of a document's text, which stands between the user's words and [LINE] and is for the model only. */
    private val DOCUMENT = Regex("(?:^|\n\n)<document file=\"$UPLOADS/")

    /** [documents]: each document's file, by its name in [names], and what the model gets of it. */
    fun message(text: String, names: List<String>, documents: List<Pair<String, String>> = emptyList()) =
        if (names.isEmpty()) text
        else (listOf(text) + documents.map { (name, words) -> "<document file=\"$name\">\n$words\n</document>" } + "Files: ${names.joinToString(", ")}")
            .filter { it.isNotEmpty() }.joinToString("\n\n")

    /** The user's own words and the files of a message that [message] made. */
    fun split(message: String): Pair<String, List<String>> = LINE.find(message)?.let { files ->
        val own = message.substring(0, files.range.first)
        own.substring(0, DOCUMENT.find(own)?.range?.first ?: own.length) to files.groupValues[1].split(", ")
    } ?: (message to emptyList())

    /**
     * M2: a file the user gives A0 Lite, copied into the work folder's `uploads`; the answer is its path from the work
     * folder. A HEIC picture becomes a JPEG, which the models and Python can read. A recording is copied too, so a send
     * that fails can be tried again.
     */
    suspend fun add(context: Context, file: Picked, progress: (got: Long, total: Long) -> Unit): String = withContext(Dispatchers.IO) {
        val r = context.contentResolver
        val folder = File(A0Lite.work(context), UPLOADS).apply { mkdirs() }
        val ending = file.name.substringAfterLast('.', "").ifEmpty { MimeTypeMap.getSingleton().getExtensionFromMimeType(file.mime).orEmpty() }.lowercase()
        val base = file.name.substringBeforeLast('.')
        val heic = ending == "heic" || ending == "heif"
        val to = place(folder, base + if (heic) ".jpg" else if (ending.isEmpty()) "" else ".$ending")
        try {
            if (heic) jpeg(ImageDecoder.createSource(r, file.uri), Int.MAX_VALUE, to)
            else {
                val total = runCatching { r.openAssetFileDescriptor(file.uri, "r")?.use { it.length } }.getOrNull() ?: -1L
                (r.openInputStream(file.uri) ?: throw IOException("no stream")).use { input ->
                    to.outputStream().use { out ->
                        val buf = ByteArray(256 * 1024)
                        var got = 0L
                        while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); got += n; progress(got, total) }
                    }
                }
            }
        } catch (e: IOException) {
            to.delete()
            throw PocketApiException(0, "bad_attachment", "${file.name} cannot be read, or the phone has no space for it.")
        } catch (e: SecurityException) {
            to.delete()
            throw PocketApiException(0, "bad_attachment", "${file.name} cannot be read. Choose it again.")
        }
        "$UPLOADS/${to.name}"
    }

    /** A free name in [folder] near the [wanted] one: no path, no comma or line end ([message]'s own), `-2` for a second file. */
    internal fun place(folder: File, wanted: String): File {
        val name = wanted.map { if (it.isLetterOrDigit() || it in " ._-()+@") it else '_' }.joinToString("").trim().trimStart('.').takeLast(100).ifEmpty { "file" }
        val base = name.substringBeforeLast('.')
        val ending = name.removePrefix(base)
        return generateSequence(1) { it + 1 }.map { File(folder, if (it == 1) name else "$base-$it$ending") }.first { !it.exists() }
    }

    private const val SIDE = 2000                 // px; a bigger picture costs more tokens and shows a model no more
    private const val BYTES = 3_500_000L          // under the 5 MB in base64 that the strictest provider page names

    /**
     * What goes to the model for the [picture]: the file itself, or a JPEG copy in the cache of at most [SIDE] pixels
     * when it is bigger, or when its name says another type than its bytes (a provider refuses that); null for a file
     * that is no picture, which then goes as a file only.
     */
    fun forModel(context: Context, picture: File): File? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(picture.path, it) }
        val type = size.outMimeType ?: return null
        val named = type in setOf("image/png", "image/jpeg", "image/webp", "image/gif") &&
            type == MimeTypeMap.getSingleton().getMimeTypeFromExtension(picture.extension.lowercase())
        if (named && maxOf(size.outWidth, size.outHeight) <= SIDE && picture.length() <= BYTES) return picture
        val small = File(File(context.cacheDir, "pictures").apply { mkdirs() }, "${System.nanoTime()}.jpg")
        return runCatching { jpeg(ImageDecoder.createSource(picture), SIDE, small); small }.getOrNull()
    }

    /** Writes the picture as a JPEG with its longest side at most [side], turned by its EXIF orientation. */
    private fun jpeg(source: ImageDecoder.Source, side: Int, to: File) {
        val b = ImageDecoder.decodeBitmap(source) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > side) d.setTargetSize(maxOf(1, info.size.width * side / longest), maxOf(1, info.size.height * side / longest))
        }
        to.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        b.recycle()
    }
}
