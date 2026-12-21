package io.github.king0james0.a0pocket.pairing

import android.content.Context
import android.content.SharedPreferences
import io.github.king0james0.a0pocket.live.PocketServer
import io.github.king0james0.a0pocket.util.LogCollector
import io.github.king0james0.a0pocket.util.Sealed
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.crypto.SecretKey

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
    internal var secret: () -> SecretKey = { Sealed.key(ALIAS) }
    internal var dropSecret: () -> Unit = { Sealed.drop(ALIAS) }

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

    private fun seal(text: String) = Sealed.seal(text, secret())

    private fun open(sealed: String) = Sealed.open(sealed, secret())
}
