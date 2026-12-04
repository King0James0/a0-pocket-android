package io.github.king0james0.a0pocket.chats

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * A small first-frame picture of a chat video, kept in the cache, so a video bubble shows what it holds while the
 * video itself stays on the server until Play (James, 2026-12-04: a 500 MB video must not download when a chat
 * opens). It is made from the phone's own copy (a video this phone sent), from the full file when it was already
 * played, or else from a few parts of the file read with HTTP Range requests.
 */
object VideoStill {
    private const val BLOCK = 256 * 1024
    private const val BUDGET = 24L * 1024 * 1024        // a still that needs more of the file than this is not made

    fun file(context: Context, contextId: String, name: String) =
        File(context.cacheDir, "stills/$contextId/${name.substringAfterLast('/')}.jpg")

    /** Writes the still from a retriever that [source] points at a video; false when no frame came out. */
    fun save(context: Context, contextId: String, name: String, source: (MediaMetadataRetriever) -> Unit): Boolean {
        val out = file(context, contextId, name)
        val r = MediaMetadataRetriever()
        return try {
            source(r)
            val frame = r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 640, 360) ?: return false
            out.parentFile?.mkdirs()
            val part = File(out.path + ".part")
            part.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            part.renameTo(out)
        } catch (_: Exception) {
            false
        } finally {
            runCatching { r.release() }
        }
    }

    /** The still, made now if it is not in the cache yet; null when none can be made (the bubble shows a sign). */
    fun get(context: Context, contextId: String, name: String, full: File, http: OkHttpClient, request: () -> Request): File? {
        val out = file(context, contextId, name)
        if (out.length() > 0) return out
        val made = if (full.length() > 0) save(context, contextId, name) { it.setDataSource(full.path) }
        else save(context, contextId, name) { it.setDataSource(RangeSource(http, request)) }
        return if (made) out else null
    }

    /** The video on the server, read in 256 KB parts by Range requests, at most [BUDGET] in all. */
    private class RangeSource(private val http: OkHttpClient, private val request: () -> Request) : MediaDataSource() {
        private val parts = LinkedHashMap<Long, ByteArray>(16, 0.75f, true)
        private var total = -1L
        private var read = 0L

        private fun part(i: Long): ByteArray {
            parts[i]?.let { return it }
            if (read >= BUDGET) throw IOException("the still needs more than ${BUDGET / (1024 * 1024)} MB of the video")
            val from = i * BLOCK
            val req = request().newBuilder().header("Range", "bytes=$from-${from + BLOCK - 1}").build()
            return http.newCall(req).execute().use { r ->
                if (r.code != 206) throw IOException("the server sent ${r.code}, not a part of the file")
                total = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: throw IOException("no Content-Range")
                val bytes = r.body!!.bytes()
                read += bytes.size
                parts[i] = bytes
                if (parts.size > 32) parts.remove(parts.keys.first())
                bytes
            }
        }

        @Synchronized
        override fun getSize(): Long {
            if (total < 0) part(0)
            return total
        }

        @Synchronized
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= getSize()) return -1
            var done = 0
            while (done < size && position + done < total) {
                val at = position + done
                val bytes = part(at / BLOCK)
                val inPart = (at % BLOCK).toInt()
                if (inPart >= bytes.size) break
                val n = minOf(size - done, bytes.size - inPart)
                System.arraycopy(bytes, inPart, buffer, offset + done, n)
                done += n
            }
            return if (done == 0) -1 else done
        }

        override fun close() = parts.clear()
    }
}
