package io.github.king0james0.a0pocket.lite

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.MimeTypeMap
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

/**
 * M4, M5: what the model gets for a file the user gives A0 Lite. A picture goes as a picture. Gemini hears a recording
 * and sees a video itself; for every other model a recording is written out (by OpenAI when the user's model runs on an
 * OpenAI key, else by the phone's speech service) and a video becomes pictures and its sound as text.
 */
object LiteMedia {
    /** One part for the model: the user's [file], the bytes to send ([data], a copy in the cache when it is another file), their [type]. */
    data class Part(val file: File, val data: File, val type: String)

    /** The parts, the words that join the user's message, and a document's text, which only the model gets. */
    data class Given(val parts: List<Part>, val words: String? = null, val document: String? = null)

    /** F1: characters of a document that go with the message; the phone model's window holds 8,192 tokens in all. */
    private const val DOCUMENT = 30_000
    private const val DOCUMENT_PHONE = 6_000

    /** The whole request to Gemini may be 20 MB, and a file grows by a third on its way (base64). */
    private const val GEMINI_BYTES = 14_000_000L
    private val GEMINI_SOUND = setOf("wav", "mp3", "aiff", "aac", "ogg", "flac", "mpeg", "m4a", "opus")
    private val GEMINI_VIDEO = setOf("video/mp4", "video/mpeg", "video/quicktime", "video/webm", "video/3gpp")
    private const val OPENAI_BYTES = 25_000_000L
    private val OPENAI_SOUND = setOf("flac", "mp3", "mp4", "mpeg", "mpga", "m4a", "ogg", "wav", "webm")
    private const val RATE = 16_000                          // Hz, what the phone's speech service reads

    const val NO_SPEECH = "This phone cannot write out voice notes in your language. The recording is sent as a file."
    const val NO_WORDS = "No words were heard in this voice note. The recording is sent as a file."

    /** X2: the phone model reads text only; a picture would end its reply with an error, so it is told in its place. */
    suspend fun given(context: Context, file: File): Given {
        val given = forKind(context, file)
        if (LiteModel.saved.value?.kind != LiteModel.Kind.PHONE || given.parts.isEmpty()) return given
        given.parts.forEach { if (it.data != file) it.data.delete() }
        return Given(emptyList(), listOfNotNull(given.words, A0Lite.UNSEEN).joinToString("\n"))
    }

    private suspend fun forKind(context: Context, file: File): Given = withContext(Dispatchers.IO) {
        val ending = file.extension.lowercase()
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ending).orEmpty()
        val gemini = LiteModel.saved.value?.kind == LiteModel.Kind.GEMINI && file.length() <= GEMINI_BYTES
        when {
            type.startsWith("audio/") ->
                if (gemini && ending in GEMINI_SOUND) Given(listOf(Part(file, file, "audio/$ending")))
                else Given(emptyList(), written(context, file)?.let { (by, words) -> if (words.isEmpty()) NO_WORDS else "(voice note, written out by $by)\n$words" } ?: NO_SPEECH)
            type.startsWith("video/") ->
                if (gemini && type in GEMINI_VIDEO) Given(listOf(Part(file, file, type)))
                else stills(context, file).takeIf { it.isNotEmpty() }?.let { stills ->
                    val words = if (hasSound(file)) written(context, file)?.second.orEmpty() else ""
                    Given(stills.map { Part(file, it, "image/jpeg") },
                        if (words.isEmpty()) "(video: ${stills.size} pictures from it)" else "(video: ${stills.size} pictures from it, and its sound as text)\n$words")
                } ?: Given(emptyList())
            LiteDocs.knows(file) -> try {
                document(context, file)
            } catch (e: LiteDocs.Unreadable) {
                LogCollector.w("LiteMedia", "a .$ending file was not read: ${e.message} (${e.cause?.javaClass?.simpleName})")
                Given(emptyList(), e.message)
            }
            else -> LiteFiles.forModel(context, file)?.let {
                Given(listOf(Part(file, it, MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.extension.lowercase())!!)))
            } ?: Given(emptyList())
        }
    }

    /**
     * F1, F2: a short document's text goes with the message; of a longer one its first part, and the path of a text file
     * with all of it, in `text` beside the document. A PDF with no text (a scan) goes as pictures of its first pages.
     */
    private fun document(context: Context, file: File): Given {
        val doc = LiteDocs.read(file)
        val phone = LiteModel.saved.value?.kind == LiteModel.Kind.PHONE
        if (doc.text.isEmpty()) {
            if (file.extension.lowercase() != "pdf") return Given(emptyList(), document = "(${doc.size}, no text)")
            if (phone) throw LiteDocs.Unreadable(LiteDocs.SCANNED_UNSEEN)
            val pages = LiteDocs.pages(file, File(context.cacheDir, "pictures").apply { mkdirs() })
            return Given(pages.map { Part(file, it, "image/jpeg") }, document = "(${doc.size}, no text: pictures of the first ${pages.size})")
        }
        val all = File(File(file.parentFile, "text").apply { mkdirs() }, "${file.name}.txt")
        all.writeText(doc.text)
        val most = if (phone) DOCUMENT_PHONE else DOCUMENT
        if (doc.text.length <= most) return Given(emptyList(), document = "(${doc.size})\n${doc.text}")
        return Given(emptyList(), document = "(${doc.size}; this is the first part, ${doc.text.length} characters${if (doc.cut) " and the end left out" else ""} " +
            "are in ${all.toRelativeString(A0Lite.work(context))}). For a question about the rest, call helper with this file.\n${doc.text.take(most)}")
    }

    /** At most 10 pictures of a video, one every 2 s or, for a longer one, spread over it. */
    private fun stills(context: Context, video: File): List<File> {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(video.path)
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            val times = times(ms)
            val folder = File(context.cacheDir, "pictures").apply { mkdirs() }
            times.mapNotNull { at ->
                r.getScaledFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 768, 768)?.let { frame ->
                    File(folder, "${System.nanoTime()}.jpg").also { f -> f.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 80, it) } }
                }
            }
        } catch (_: RuntimeException) {                      // a file the phone cannot read as a video: it goes as a file only
            emptyList()
        } finally {
            runCatching { r.release() }
        }
    }

    internal fun times(ms: Long): List<Long> {
        val n = ((ms + 1900) / 2000).coerceIn(1, 10)                // 10.02 s is a video of 10 s
        return List(n.toInt()) { it * maxOf(2000, ms / n) }
    }

    private fun hasSound(video: File) = track(video) { _, format -> format != null }

    /** Who wrote the sound out, and the words ("" when there are none); null when nobody can. */
    private suspend fun written(context: Context, file: File): Pair<String, String>? {
        val openAi = LiteModel.saved.value?.takeIf { it.kind == LiteModel.Kind.OPENAI }
        if (openAi != null && file.extension.lowercase() in OPENAI_SOUND && file.length() <= OPENAI_BYTES) return "OpenAI" to openAi(openAi, file)
        val sound = File(File(context.cacheDir, "pictures").apply { mkdirs() }, "${System.nanoTime()}.wav")
        try {
            if (!runCatching { decode(file, sound) }.getOrDefault(false)) return null
            return if (openAi != null) "OpenAI" to openAi(openAi, sound)
            else phone(context, sound)?.let { "this phone's speech service" to it }
        } finally {
            sound.delete()
        }
    }

    private fun openAi(choice: LiteModel.Choice, sound: File): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("model", "gpt-transcribe")
            .addFormDataPart("file", "sound.${sound.extension.lowercase()}", sound.asRequestBody("application/octet-stream".toMediaType())).build()
        val request = Request.Builder().url(choice.url.trimEnd('/') + "/audio/transcriptions").header("User-Agent", "a0pocket")
            .header("Authorization", "Bearer ${choice.key}").post(body).build()
        try {
            LiteModel.http.newBuilder().callTimeout(5, TimeUnit.MINUTES).readTimeout(5, TimeUnit.MINUTES).build().newCall(request).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw LiteModel.Refused(r.code, LiteModel.said(text))
                return (Json.parseToJsonElement(text).jsonObject["text"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            }
        } catch (e: Exception) {
            throw PocketApiException(0, "not_written_out", "The sound was not written out. ${LiteModel.problem(choice.kind, choice.url, e)}")
        }
    }

    /**
     * The phone's own speech service on a recording: the one on the phone first, then its default one, asked to stay
     * offline; the second also gets a recording in which the first heard no words. The sound comes through a pipe at
     * [PACE] times its own speed: from a file the service reads it at once and loses words, often all of them (James's
     * phone, 2026-12-22). A service that does not take the pipe opens the microphone instead: its words are then not the
     * recording's, so an answer counts only when something was read from the pipe.
     */
    private suspend fun phone(context: Context, sound: File): String? = withContext(Dispatchers.Main) {
        val services = listOfNotNull(
            { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.takeIf { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) },
            { SpeechRecognizer.createSpeechRecognizer(context) }.takeIf { SpeechRecognizer.isRecognitionAvailable(context) })
        var heard: String? = null
        for (service in services) {
            val (from, to) = ParcelFileDescriptor.createPipe()
            val given = AtomicLong()
            val feed = launch(Dispatchers.IO) { runCatching { feed(sound, to, given) } }     // the pipe breaks when the service ends first
            from.use {
                val words = withTimeoutOrNull(sound.length() / (RATE * 2 / 1000) + 60_000) { listen(service(), from) }
                if (words != null && FileInputStream(from.fileDescriptor).available() < given.get()) heard = words
            }
            feed.cancel()
            if (!heard.isNullOrBlank()) break
        }
        heard
    }

    private const val PACE = 4

    /** Writes the sound behind the WAV head into the pipe, a tenth of a second at a time. */
    private suspend fun feed(sound: File, to: ParcelFileDescriptor, given: AtomicLong) =
        ParcelFileDescriptor.AutoCloseOutputStream(to).use { out ->
            sound.inputStream().use { input ->
                input.skip(WAV_HEAD.toLong())
                val piece = ByteArray(RATE * 2 / 10)
                while (true) {
                    val n = input.read(piece)
                    if (n < 0) break
                    out.write(piece, 0, n); given.addAndGet(n.toLong())
                    delay(100L / PACE)
                }
            }
        }

    private suspend fun listen(service: SpeechRecognizer, sound: ParcelFileDescriptor): String? = try {
        suspendCancellableCoroutine { done ->
            val words = mutableListOf<String>()
            fun add(results: Bundle?) { results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { words += it.trim() } }
            fun end(said: String?) { if (done.isActive) done.resume(said) }
            service.setRecognitionListener(object : RecognitionListener {
                override fun onSegmentResults(segment: Bundle) = add(segment)
                override fun onEndOfSegmentedSession() = end(words.joinToString(" "))
                override fun onResults(results: Bundle?) { add(results); end(words.joinToString(" ")) }
                override fun onError(error: Int) {
                    LogCollector.w("LiteMedia", "the speech service ended with error $error after ${words.size} parts")
                    end(when {
                        words.isNotEmpty() -> words.joinToString(" ")
                        error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> ""
                        else -> null
                    })
                }
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            service.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, sound)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
                .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE))
        }
    } finally {
        service.destroy()
    }

    /** Runs [use] on the file's first sound track; its format is null when there is none. */
    private fun <T> track(file: File, use: (MediaExtractor, MediaFormat?) -> T): T {
        val from = MediaExtractor()
        try {
            from.setDataSource(file.path)
            val n = (0 until from.trackCount).firstOrNull { from.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
            n?.let(from::selectTrack)
            return use(from, n?.let(from::getTrackFormat))
        } catch (e: IOException) {
            return use(from, null)
        } finally {
            from.release()
        }
    }

    private const val WAV_HEAD = 44

    /** The file's sound as a WAV of 16-bit samples, one channel, [RATE] a second; false when it has none. */
    private fun decode(file: File, to: File): Boolean = track(file) { from, format ->
        if (format == null) return@track false
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val info = MediaCodec.BufferInfo()
            var read = false
            var samples = 0L
            var place = 0.0                                  // where the next sample to write is, in samples of the source
            var seen = 0L
            var last = 0f
            to.outputStream().buffered().use { out ->
                out.write(ByteArray(WAV_HEAD))
                while (true) {
                    if (!read) codec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i ->
                        val size = from.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (size < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); read = true }
                        else { codec.queueInputBuffer(i, 0, size, from.sampleTime, 0); from.advance() }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (o < 0) continue
                    val pcm = codec.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }.order(ByteOrder.nativeOrder()).asShortBuffer()
                    repeat(pcm.remaining() / channels) {
                        var now = 0f
                        repeat(channels) { now += pcm.get() }
                        now /= channels
                        while (place <= seen) {                // between this sample and the one before
                            val s = (now + (last - now) * (seen - place).toFloat()).toInt().coerceIn(-32768, 32767)
                            out.write(s and 255); out.write(s shr 8 and 255)
                            samples++; place += rate.toDouble() / RATE
                        }
                        last = now; seen++
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            java.io.RandomAccessFile(to, "rw").use { it.write(head(samples * 2)) }
            samples > 0
        } finally {
            codec.release()
        }
    }

    private fun head(bytes: Long): ByteArray = ByteBuffer.allocate(WAV_HEAD).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt((36 + bytes).toInt()).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        .putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(bytes.toInt()).array()
}
