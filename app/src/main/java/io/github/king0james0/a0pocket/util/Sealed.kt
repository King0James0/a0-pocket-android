package io.github.king0james0.a0pocket.util

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A text sealed with an AES-GCM key that lives in Android Keystore (it never leaves the phone); only the sealed text is written. */
object Sealed {
    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /** The Keystore key named [alias], made the first time. */
    fun key(alias: String): SecretKey = keystore().getKey(alias, null) as SecretKey?
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }

    fun drop(alias: String) = keystore().deleteEntry(alias)

    fun seal(text: String, key: SecretKey): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val body = c.doFinal(text.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(c.iv) + ":" + Base64.getEncoder().encodeToString(body)
    }

    fun open(sealed: String, key: SecretKey): String {
        val (iv, body) = sealed.split(":", limit = 2).map { Base64.getDecoder().decode(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        return String(c.doFinal(body), Charsets.UTF_8)
    }
}
