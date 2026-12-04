package io.github.king0james0.a0pocket.pairing

import android.content.SharedPreferences
import io.github.king0james0.a0pocket.demo.DemoServer
import io.github.king0james0.a0pocket.live.PocketServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** A3: what a cold start finds after a pairing, a Forget and demo mode. The phone's own Keystore is not on the JVM. */
class ServerStoreTest {
    private val file = MemoryPrefs()
    private var key: SecretKey? = null                               // stands in for the Keystore entry

    @Before fun on() {
        ServerStore.secret = { key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it } }
        ServerStore.dropSecret = { key = null }
        coldStart()
    }

    @After fun off() { PocketServer.url = null; PocketServer.key = null }

    /** A new process: the memory is empty, the file and the Keystore entry are what they were. */
    private fun coldStart() {
        PocketServer.url = null
        PocketServer.key = null
        ServerStore.init(file)
    }

    @Test
    fun aKeptServerComesBackOnAColdStartSealed() {                   // CONTROL for the Forget test: the store keeps it
        ServerStore.save("https://a0.example.com:8443", "ph-947d1cb1df1e923c.secret")
        val sealed = file.values.values.single() as String
        assertTrue("sealed, not plain", "a0.example.com" !in sealed && "ph-947d1cb1df1e923c" !in sealed)
        coldStart()
        assertEquals("https://a0.example.com:8443", PocketServer.url)
        assertEquals("ph-947d1cb1df1e923c.secret", PocketServer.key)
    }

    @Test
    fun afterAForgetAColdStartFindsNoAddressAndNoKey() {
        ServerStore.save("https://a0.example.com:8443", "ph-947d1cb1df1e923c.secret")
        ServerStore.clear()
        assertNull(PocketServer.url)
        assertNull(PocketServer.key)
        assertTrue("the sealed text is gone", file.values.isEmpty())
        assertNull("the sealing key is gone", key)
        coldStart()
        assertNull(PocketServer.url)
        assertNull(PocketServer.key)
    }

    @Test
    fun demoModeKeepsNothingAndAForgetThenAPairingLeavesOnlyTheRealServer() {
        DemoServer.attach()
        assertEquals(DemoServer.URL, PocketServer.url)
        assertTrue("demo mode writes nothing", file.values.isEmpty())
        ServerStore.clear()                                          // "Forget this server" in demo mode
        coldStart()
        assertNull(PocketServer.url)
        assertNull(PocketServer.key)
        ServerStore.save("https://a0.example.com:8443", "ph-947d1cb1df1e923c.secret")
        coldStart()
        assertEquals("https://a0.example.com:8443", PocketServer.url)
        assertEquals("ph-947d1cb1df1e923c.secret", PocketServer.key)
    }
}

/** SharedPreferences in memory: only the calls ServerStore makes do something. */
class MemoryPrefs : SharedPreferences {
    val values = mutableMapOf<String, Any?>()

    override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val put = mutableMapOf<String, Any?>()
        private val gone = mutableSetOf<String>()
        override fun putString(key: String, value: String?) = apply { put[key] = value }
        override fun remove(key: String) = apply { gone += key }
        override fun commit(): Boolean { gone.forEach(values::remove); values.putAll(put); return true }
        override fun apply() { commit() }
        override fun putStringSet(key: String, values: MutableSet<String>?) = throw UnsupportedOperationException()
        override fun putInt(key: String, value: Int) = throw UnsupportedOperationException()
        override fun putLong(key: String, value: Long) = throw UnsupportedOperationException()
        override fun putFloat(key: String, value: Float) = throw UnsupportedOperationException()
        override fun putBoolean(key: String, value: Boolean) = throw UnsupportedOperationException()
        override fun clear() = throw UnsupportedOperationException()
    }
    override fun getAll(): MutableMap<String, *> = values
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = throw UnsupportedOperationException()
    override fun getInt(key: String, defValue: Int) = throw UnsupportedOperationException()
    override fun getLong(key: String, defValue: Long) = throw UnsupportedOperationException()
    override fun getFloat(key: String, defValue: Float) = throw UnsupportedOperationException()
    override fun getBoolean(key: String, defValue: Boolean) = throw UnsupportedOperationException()
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
}
