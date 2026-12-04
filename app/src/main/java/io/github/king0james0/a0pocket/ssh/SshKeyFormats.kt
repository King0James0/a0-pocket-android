package io.github.king0james0.a0pocket.ssh

import java.io.ByteArrayOutputStream
import java.math.BigInteger

/** The SSH key kinds the phone can hold. Ed25519 first; ECDSA P-256 where the Keystore refuses Ed25519. */
enum class SshKeyKind(val sshName: String, val alias: String, val jcaSignature: String) {
    ED25519("ssh-ed25519", "a0pocket_ssh_v1", "Ed25519"),
    ECDSA_P256("ecdsa-sha2-nistp256", "a0pocket_ssh_ecdsa_v1", "SHA256withECDSA"),
}

/** Pure SSH encodings and the key choice. No Android class here, so the JVM tests reach every line. */
internal object SshKeyFormats {

    /**
     * Which key to use. A kept ECDSA key wins (the choice was made at first use and stays); then a kept Ed25519
     * key; then a new Ed25519 key; and only when the Keystore refuses Ed25519, a new ECDSA key.
     */
    fun <K : Any> chooseKey(
        keptEcdsa: () -> K?,
        keptEd25519: () -> K?,
        newEd25519: () -> K?,
        newEcdsa: () -> K,
    ): Pair<SshKeyKind, K> =
        keptEcdsa()?.let { SshKeyKind.ECDSA_P256 to it }
            ?: keptEd25519()?.let { SshKeyKind.ED25519 to it }
            ?: newEd25519()?.let { SshKeyKind.ED25519 to it }
            ?: (SshKeyKind.ECDSA_P256 to newEcdsa())

    // An X.509 SubjectPublicKeyInfo of a P-256 key with an uncompressed point is this header, then 04 || X || Y.
    private val P256_SPKI_HEADER = BigInteger("3059301306072a8648ce3d020106082a8648ce3d030107034200", 16)
        .toByteArray()

    /** RFC 5656 3.1 public key: string "ecdsa-sha2-nistp256", string "nistp256", string Q (04 || X || Y). */
    fun ecdsaP256Wire(spki: ByteArray): ByteArray {
        require(spki.size == 91 && spki.copyOfRange(0, 26).contentEquals(P256_SPKI_HEADER) && spki[26] == 4.toByte()) {
            "not an uncompressed P-256 public key (${spki.size} bytes)"
        }
        return ByteArrayOutputStream().apply {
            sshString(SshKeyKind.ECDSA_P256.sshName.toByteArray(Charsets.US_ASCII))
            sshString("nistp256".toByteArray(Charsets.US_ASCII))
            sshString(spki.copyOfRange(26, 91))
        }.toByteArray()
    }

    /** JCA's DER signature SEQUENCE { INTEGER r, INTEGER s } -> RFC 5656 3.1.2 blob: mpint r, mpint s. */
    fun ecdsaDerToSsh(der: ByteArray): ByteArray {
        require(der.size >= 8 && der[0] == 0x30.toByte() && (der[1].toInt() and 0xff) == der.size - 2) { "not a DER ECDSA signature" }
        var at = 2
        fun integer(): BigInteger {
            require(der[at] == 0x02.toByte()) { "DER: INTEGER expected at $at" }
            val len = der[at + 1].toInt() and 0xff
            require(len in 1..0x7f && at + 2 + len <= der.size) { "DER: bad INTEGER length at $at" }
            return BigInteger(der.copyOfRange(at + 2, at + 2 + len)).also { at += 2 + len }
        }
        val r = integer()
        val s = integer()
        require(at == der.size && r.signum() > 0 && s.signum() > 0) { "DER: not two positive INTEGERs" }
        return ByteArrayOutputStream().apply { sshString(r.toByteArray()); sshString(s.toByteArray()) }.toByteArray()
    }

    /** The reverse of [ecdsaDerToSsh]: a server's mpint r, mpint s -> DER, for JCA's verify. */
    fun ecdsaSshToDer(blob: ByteArray): ByteArray {
        var at = 0
        fun mpint(): ByteArray {
            require(at + 4 <= blob.size) { "SSH: short blob" }
            val len = ((blob[at].toInt() and 0xff) shl 24) or ((blob[at + 1].toInt() and 0xff) shl 16) or
                ((blob[at + 2].toInt() and 0xff) shl 8) or (blob[at + 3].toInt() and 0xff)
            require(len in 1..33 && at + 4 + len <= blob.size) { "SSH: bad mpint length" }
            return BigInteger(blob.copyOfRange(at + 4, at + 4 + len)).also { at += 4 + len }.toByteArray()
        }
        val r = mpint()
        val s = mpint()
        require(at == blob.size) { "SSH: bytes after r and s" }
        val body = byteArrayOf(0x02, r.size.toByte()) + r + byteArrayOf(0x02, s.size.toByte()) + s
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    private fun ByteArrayOutputStream.sshString(data: ByteArray) {
        write(byteArrayOf((data.size ushr 24).toByte(), (data.size ushr 16).toByte(), (data.size ushr 8).toByte(), data.size.toByte()))
        write(data)
    }
}
