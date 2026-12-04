package io.github.king0james0.a0pocket.pairing

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.king0james0.a0pocket.live.PocketServer
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A3: the paired server, kept on the phone. The address and the key are sealed with an AES key that lives in
 * Android Keystore (it never leaves the phone), and only the sealed text is written, to its own file. That file
 * is out of every backup and device transfer (`res/xml/data_extraction_rules.xml`, `allowBackup="false"`).
 * A sealed text that cannot be opened (a restored copy, a wiped Keystore) is dropped, and the phone pairs again.
 */
object ServerStore {
    private const val FILE = "a0pocket_server"
    private const val K_SEALED = "sealed"
    private const val ALIAS = "a0pocket_server"
    private const val TAG = "ServerStore"

    private lateinit var prefs: SharedPreferences

    /** The sealing key and its removal: Android Keystore on the phone; a JVM unit test gives a plain AES key. */
    internal var secret: () -> SecretKey = { keystoreSecret() }
    internal var dropSecret: () -> Unit = { keystore().deleteEntry(ALIAS) }

    /** At app start, before the first screen: fills [PocketServer] when a server is kept. */
    fun init(context: Context) = init(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    internal fun init(prefs: SharedPreferences) {
        this.prefs = prefs
        val sealed = prefs.getString(K_SEALED, null) ?: return
        runCatching {
            val o = Json.parseToJsonElement(open(sealed)).jsonObject
            PocketServer.url = o.getValue("url").jsonPrimitive.content
            PocketServer.key = o.getValue("key").jsonPrimitive.content
        }.onFailure {
            LogCollector.w(TAG, "the kept server could not be opened (${it::class.simpleName}); pair again")
            clear()
        }
    }

    /** After a good `pair`: keep it, then the app uses it. */
    fun save(url: String, key: String) {
        val text = buildJsonObject { put("url", url); put("key", key) }.toString()
        check(prefs.edit().putString(K_SEALED, seal(text)).commit()) { "the server could not be kept" }
        PocketServer.url = url
        PocketServer.key = key
    }

    /** "Forget this server": the sealed text AND its Keystore key go. */
    fun clear() {
        prefs.edit().remove(K_SEALED).commit()
        runCatching { dropSecret() }
        PocketServer.url = null
        PocketServer.key = null
    }

    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun keystoreSecret(): SecretKey = keystore().getKey(ALIAS, null) as SecretKey?
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }

    private fun seal(text: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val body = c.doFinal(text.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(c.iv) + ":" + Base64.getEncoder().encodeToString(body)
    }

    private fun open(sealed: String): String {
        val (iv, body) = sealed.split(":", limit = 2).map { Base64.getDecoder().decode(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, iv)) }
        return String(c.doFinal(body), Charsets.UTF_8)
    }
}
