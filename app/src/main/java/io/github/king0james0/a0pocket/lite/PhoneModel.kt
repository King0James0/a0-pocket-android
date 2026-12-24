package io.github.king0james0.a0pocket.lite

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * X2: a small model that runs on this phone. The app carries the engine (llama.cpp's server, pinned in
 * app/build.gradle.kts, arm64 only); the user downloads the model. The engine is a child of A0 Lite's process and ends
 * with it, listens on 127.0.0.1 alone, over https with a certificate made for that one start, and asks for a key made
 * for it too, so no other app on the phone can use it.
 */
object PhoneModel {
    /**
     * One model of the list. It joins only after it was tested on a real phone; [memory] is what the phone must have.
     * [old]: shown only to someone who has its file, to use on or to delete.
     */
    data class Entry(val name: String, val file: String, val bytes: Long, val memory: Long, val url: String, val sha256: String, val licence: String,
        val old: Boolean = false)

    val LIST = listOf(
        // trained for A0 Lite (James, 2026-12-24). Measured on a phone: 2.2 GB with a context of 16,384; more with [CONTEXT]
        Entry("Qwen3.5 0.8B for A0 Lite", "a0lite-qwen3.5-0.8b-Q4_0.gguf", 501_455_936, 3_000_000_000,
            "https://github.com/King0James0/a0-pocket-android/releases/download/phone-model-1/a0lite-qwen3.5-0.8b-Q4_0.gguf",
            "814c43be41e9488fe98c536123e719b9bcb77de8e4c7d576e3b94b00df21b1f6",
            "Apache 2.0, Copyright 2026 Alibaba Cloud. Changed: trained for A0 Lite"),
        Entry("Qwen3.5 0.8B", "Qwen3.5-0.8B-Q4_0.gguf", 507_154_688, 3_000_000_000,
            "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/6ab461498e2023f6e3c1baea90a8f0fe38ab64d0/Qwen3.5-0.8B-Q4_0.gguf",
            "444406ddd926550c724ec18d5120a9d40ded44908a063b0e66e9a7e5464c652c", "Apache 2.0, Copyright 2026 Alibaba Cloud", old = true),
    )

    const val DAMAGED = "The download was damaged, so the app deleted it. Try again."
    const val STOPPED = "Android stopped the phone model to free memory. Close other apps and send the message again."
    const val CONTEXT = 32_768                            // tokens (James, 2026-12-24: "32k not 16k")

    data class Download(val file: String, val got: Long, val total: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _download = MutableStateFlow<Download?>(null)
    val download: StateFlow<Download?> = _download
    private val _problem = MutableStateFlow<String?>(null)
    /** Why the last download did not end well. */
    val problem: StateFlow<String?> = _problem
    internal var http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
    internal var engine: (Context) -> File = { File(it.applicationInfo.nativeLibraryDir, "libllama-server.so") }

    /** Whether this phone's processor has the engine; without it the choice is not shown. */
    fun available(context: Context) = engine(context).isFile

    /** The models this phone has the memory for, and of the old ones only those that are here. */
    fun fitting(context: Context, list: List<Entry> = LIST): List<Entry> {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return fitting(info.totalMem, list).filter { !it.old || file(context, it).isFile }
    }

    internal fun fitting(memory: Long, list: List<Entry>) = list.filter { it.memory <= memory }

    fun file(context: Context, e: Entry) = File(context.filesDir, "models/${e.file}")

    /**
     * The engine's threads: one for each strong core of this phone. The weak ones hold the strong ones back (measured on a
     * phone with 4 + 4: 8 threads wrote 17 tokens a second, 4 wrote 27). Android names each core's strength, 1024 = the
     * strongest; a weak core has less than a third of it. A phone that does not say: half of its cores.
     */
    internal fun threads(strengths: List<Int>, cores: Int): Int =
        if (strengths.isEmpty()) maxOf(1, cores / 2) else strengths.count { it * 3 >= strengths.max() }

    private fun threads(): Int {
        val cores = Runtime.getRuntime().availableProcessors()
        return threads((0 until cores).mapNotNull { n ->
            runCatching { File("/sys/devices/system/cpu/cpu$n/cpu_capacity").readText().trim().toInt() }.getOrNull()
        }, cores)
    }

    @Synchronized
    fun download(context: Context, e: Entry) {
        if (job?.isActive == true) return
        _problem.value = null
        _download.value = Download(e.file, 0, e.bytes)
        job = scope.launch {
            try {
                fetch(e, file(context, e))
            } catch (x: IOException) {
                _problem.value = x.message ?: "The download stopped. Try again."
            } finally {
                _download.value = null
            }
        }
    }

    fun cancel() { job?.cancel() }

    /** The file is there only when every byte is the pinned one: it gets its name after the check. */
    internal suspend fun fetch(e: Entry, to: File) {
        to.parentFile!!.mkdirs()
        val part = File(to.path + ".part")
        try {
            if (to.parentFile!!.usableSpace < e.bytes + 200_000_000) throw IOException("The phone has not enough free space for this model.")
            val digest = MessageDigest.getInstance("SHA-256")
            var got = 0L
            http.newCall(Request.Builder().url(e.url).header("User-Agent", "a0pocket").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("The download server answered ${r.code}. Try again later.")
                r.body!!.byteStream().use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(1 shl 18)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            got += n
                            if (got > e.bytes) throw IOException(DAMAGED)
                            out.write(buf, 0, n); digest.update(buf, 0, n)
                            _download.value = Download(e.file, got, e.bytes)
                        }
                    }
                }
            }
            coroutineContext.ensureActive()                // Cancel can end the stream too: that is no damage
            if (got != e.bytes || digest.digest().joinToString("") { "%02x".format(it) } != e.sha256) throw IOException(DAMAGED)
            if (!part.renameTo(to)) throw IOException("The model could not be kept.")
        } finally {
            part.delete()
        }
    }

    /** What A0 Lite needs to reach the engine: LiteModel's choice with this start's address, key and certificate. */
    fun start(context: Context, choice: LiteModel.Choice): LiteModel.Choice {
        val entry = LIST.first { it.name == choice.model }
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val name = X500Name("CN=127.0.0.1")
        val now = System.currentTimeMillis()
        val certificate = JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(name, BigInteger(64, SecureRandom()), Date(now - 86_400_000), Date(now + 365 * 86_400_000L), name, keys.public)
                .addExtension(Extension.subjectAlternativeName, false, GeneralNames(GeneralName(GeneralName.iPAddress, "127.0.0.1")))
                .build(JcaContentSignerBuilder("SHA256withECDSA").build(keys.private)))
        val run = File(context.filesDir, "phone-model").apply { mkdirs() }
        val cert = File(run, "cert.pem").apply { writeText(pem("CERTIFICATE", certificate.encoded)) }
        val key = File(run, "key.pem").apply { writeText(pem("PRIVATE KEY", keys.private.encoded)) }
        val secret = ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val process = ProcessBuilder(engine(context).path, "-m", file(context, entry).path, "--host", "127.0.0.1", "--port", "$port",
            "--ssl-cert-file", cert.path, "--ssl-key-file", key.path, "--jinja", "-np", "1", "-c", "$CONTEXT", "-t", "${threads()}",
            "--cache-ram", "256")                         // MB for the text of other chats and helpers; the engine's own limit is 8 GB
            .directory(run).redirectErrorStream(true).redirectOutput(File(run, "engine.log"))
            .apply { environment()["LD_LIBRARY_PATH"] = context.applicationInfo.nativeLibraryDir; environment()["LLAMA_API_KEY"] = secret }
            .start()
        val ready = choice.copy(url = "https://127.0.0.1:$port/v1", key = secret, cert = Base64.getEncoder().encodeToString(certificate.encoded))
        try {
            val client = LiteModel.local(ready.cert)
            val health = Request.Builder().url("https://127.0.0.1:$port/health").build()
            while (System.currentTimeMillis() - now < 90_000) {
                if (!process.isAlive) throw IOException("the phone model's engine ended with ${process.exitValue()}: ${File(run, "engine.log").readLines().takeLast(3)}")
                if (runCatching { client.newCall(health).execute().use { it.isSuccessful } }.getOrDefault(false)) return ready
                Thread.sleep(200)
            }
            process.destroyForcibly()
            throw IOException("the phone model did not load in 90 s")
        } finally {
            key.delete()                                  // the engine has read it
        }
    }

    private fun pem(kind: String, der: ByteArray) =
        "-----BEGIN $kind-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n-----END $kind-----\n"
}
