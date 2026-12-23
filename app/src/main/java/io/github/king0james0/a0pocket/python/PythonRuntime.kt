package io.github.king0james0.a0pocket.python

import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import android.system.Os
import io.github.king0james0.a0pocket.BuildConfig
import java.io.File
import java.security.KeyStore
import java.util.Base64

/**
 * python.org's Python 3.14 inside the app (app/build.gradle.kts pins the packages). [run] unpacks the library from
 * the APK once per install, writes Android's trusted certificates for Python's ssl module, and starts Python by JNI
 * (src/main/cpp/a0python.c). Python runs ONCE per process: Py_RunMain ends by shutting the interpreter down.
 */
object PythonRuntime {
    /** O6: python.org ships Python for 64-bit Android only. */
    const val NEEDS_64_BIT = "A0 Lite needs a 64-bit phone. This phone is 32-bit, and an Android update does not " +
        "change that. Agent Zero on your server works on this phone."

    /** Debug builds only, in the app's files folder: a test's throwaway certificate authority, trusted by Python next to Android's own. */
    const val TEST_CA = "a0lite-test-ca.pem"

    private val abis = listOf("arm64-v8a", "x86_64")
    private var started = false

    /** The ABI whose Python this phone runs, or null on a phone with no 64-bit ABI that Python ships. */
    fun abiFor(supported: Array<String>): String? = supported.firstOrNull { it in abis }

    /** Null when Python can run here, else the sentence to show. */
    fun unavailableReason(supported: Array<String> = Build.SUPPORTED_ABIS): String? =
        if (abiFor(supported) == null) NEEDS_64_BIT else null

    /** Python's home: the library, and in `app/` the app's own Python files with A0 Lite (assets `python-app/`). */
    fun home(context: Context) = File(context.filesDir, "python")

    /**
     * Runs Python with [args] (the command line after the program name) in [cwd] and returns its exit status.
     * [prepare] runs after the unpacking, before Python starts.
     */
    @Synchronized
    fun run(context: Context, args: List<String>, cwd: File = context.filesDir, prepare: (home: File) -> Unit = {}): Int {
        val abi = abiFor(Build.SUPPORTED_ABIS) ?: throw IllegalStateException(NEEDS_64_BIT)
        check(!started) { "Python runs once per process" }
        started = true
        val home = unpack(context, abi)
        Os.setenv("TMPDIR", context.cacheDir.path, false)
        // python.org's build has no certificate store of its own; it reads the file this variable names
        Os.setenv("SSL_CERT_FILE", writeCertificates(home).path, true)
        prepare(home)
        System.loadLibrary("a0python")
        return runPython(home.path, cwd.path, arrayOf("") + args)
    }

    private fun unpack(context: Context, abi: String): File {
        val home = home(context)
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val stamp = File(home, ".unpacked")
        val build = "${info.longVersionCode} ${info.lastUpdateTime} $abi"
        if (stamp.isFile && stamp.readText() == build) return home
        home.deleteRecursively()
        copyAssets(context.assets, "python", home)
        copyAssets(context.assets, "python-abi/$abi", home)
        copyAssets(context.assets, "python-app", File(home, "app"))
        stamp.writeText(build)
        return home
    }

    private fun copyAssets(assets: AssetManager, path: String, target: File) {
        val names = assets.list(path).orEmpty()
        if (names.isNotEmpty()) return names.forEach { copyAssets(assets, "$path/$it", File(target, it)) }
        target.parentFile?.mkdirs()
        assets.open(path).use { input -> target.outputStream().use { input.copyTo(it) } }
    }

    /** The certificates Android itself trusts for this app: the system store (network_security_config.xml). */
    private fun writeCertificates(home: File): File {
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val encoder = Base64.getMimeEncoder(64, "\n".toByteArray())
        val pem = store.aliases().toList().filter { it.startsWith("system:") }.joinToString("") {
            "-----BEGIN CERTIFICATE-----\n" + encoder.encodeToString(store.getCertificate(it).encoded) +
                "\n-----END CERTIFICATE-----\n"
        }
        val test = File(home.parentFile, TEST_CA).takeIf { BuildConfig.DEBUG && it.isFile }?.readText().orEmpty()
        // in one step: another chat's Python may read it at this moment
        val fresh = File.createTempFile("cacerts", ".pem", home).apply { writeText(pem + test) }
        return File(home, "cacerts.pem").also { fresh.renameTo(it) }
    }

    private external fun runPython(home: String, cwd: String, args: Array<String>): Int
}
