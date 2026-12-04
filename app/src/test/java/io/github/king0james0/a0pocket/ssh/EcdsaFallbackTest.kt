package io.github.king0james0.a0pocket.ssh

import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.signature.SignatureECDSA
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** The ECDSA P-256 fallback for phones whose Keystore refuses Ed25519. The message text below is what ssh-keygen signed, so it stays as it is. */
class EcdsaFallbackTest {
    // A throwaway key from `ssh-keygen -t ecdsa -b 256` (OpenSSH 10.5, 2026-12-03): its .pub line, and the same
    // public key from `ssh-keygen -e -m PKCS8` (X.509 SubjectPublicKeyInfo, what the Keystore's getEncoded() gives).
    private val pubLine = "ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBMF5vfi8qVKtVct7tyfFgyTInOhVkOQeibnjv86J7LoDmpsYGH94atwVelnlX6Pr9/nzySEgEQ6URu+cRSu3WHk= j62-vector"
    private val spki = Base64.getDecoder().decode(
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEwXm9+LypUq1Vy3u3J8WDJMic6FWQ5B6JueO/zonsugOamxgYf3hq3BV6WeVfo+v3+fPJISARDpRG75xFK7dYeQ=="
    )
    // `ssh-keygen -Y sign -f <that key> -n j62` over MESSAGE: OpenSSH's own ecdsa-sha2-nistp256 signature.
    private val sshsig = Base64.getDecoder().decode(
        "U1NIU0lHAAAAAQAAAGgAAAATZWNkc2Etc2hhMi1uaXN0cDI1NgAAAAhuaXN0cDI1NgAAAEEEwXm9+LypUq1Vy3u3J8WDJMic6FWQ5B6JueO/zonsugOamxgYf3hq3BV6WeVfo+v3+fPJISARDpRG75xFK7dYeQAAAANqNjIAAAAAAAAABnNoYTUxMgAAAGUAAAATZWNkc2Etc2hhMi1uaXN0cDI1NgAAAEoAAAAhAPOGujiRnqsGhhNW/Ui3dol9N+JvRl8wk5bx+m0rV79+AAAAIQCYDDy6IfcDamJpYwVWugJhcICwzaMEob1bLXsYDcgpVA=="
    )
    private val message = "J62 test message\n".toByteArray()

    @Test
    fun thePublicKeyLineIsWhatSshKeygenWrote() {
        val wire = SshKeyFormats.ecdsaP256Wire(spki)
        assertEquals(pubLine.split(" ")[1], Base64.getEncoder().encodeToString(wire))
    }

    @Test
    fun aKeyThatIsNotP256IsRefused() {                            // CONTROL: the encoder checks its input
        val p384 = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }
            .generateKeyPair().public.encoded
        assertFalse(runCatching { SshKeyFormats.ecdsaP256Wire(p384) }.isSuccess)
    }

    @Test
    fun sshjWritesTheSamePublicKeyBlobForAFreshKey() {
        repeat(20) {
            val pub = newKey().public
            val sshj = Buffer.PlainBuffer().putPublicKey(pub).compactData
            assertArrayEquals(sshj, SshKeyFormats.ecdsaP256Wire(pub.encoded))
        }
    }

    @Test
    fun openSshsOwnSignatureVerifiesThroughOurSigner() {
        assertTrue(verifySshsig(message))
        assertFalse(verifySshsig("J62 test messagE\n".toByteArray())) // CONTROL: one changed byte fails
    }

    @Test
    fun ourSignaturesVerifyInSshjsOwnEcdsaCode() {
        val kp = newKey()
        repeat(200) { i ->                                         // ~half of r and s have the high bit set
            val data = "message $i".toByteArray()
            val ours = JcaEcdsaP256Signature().apply { initSign(kp.private); update(data) }
            val blob = sshString(SshKeyKind.ECDSA_P256.sshName.toByteArray()) + sshString(ours.encode(ours.sign()))
            val sshj = SignatureECDSA.Factory256().create().apply { initVerify(kp.public); update(data) }
            assertTrue("signature $i", sshj.verify(blob))
            val other = SignatureECDSA.Factory256().create().apply { initVerify(kp.public); update("other".toByteArray()) }
            assertFalse("control $i", other.verify(blob))       // CONTROL: another message fails
        }
    }

    @Test
    fun derAndSshFormsMatchSshjAtTheEdges() {
        val r = byteArrayOf(0) + ByteArray(32) { 0xff.toByte() }   // high bit: needs the 0x00 in DER and mpint
        val s = ByteArray(31) { 0x11 }                             // short: 31 bytes
        val der = byteArrayOf(0x30, (2 + r.size + 2 + s.size).toByte(), 0x02, r.size.toByte()) + r +
            byteArrayOf(0x02, s.size.toByte()) + s
        val sshjBlob = SignatureECDSA.Factory256().create().encode(der)
        assertArrayEquals(sshjBlob, SshKeyFormats.ecdsaDerToSsh(der))
        assertArrayEquals(der, SshKeyFormats.ecdsaSshToDer(sshjBlob))
    }

    @Test
    fun theKeyKindIsPickedOnceAndKept() {
        val calls = mutableListOf<String>()
        fun pick(ecdsa: String?, ed: String?, newEd: String?) = SshKeyFormats.chooseKey(
            { calls += "keptEcdsa"; ecdsa }, { calls += "keptEd"; ed }, { calls += "newEd"; newEd }, { calls += "newEcdsa"; "E2" })

        assertEquals(SshKeyKind.ED25519 to "D1", pick(null, "D1", "D2"))          // an existing Ed25519 key is kept
        assertEquals(listOf("keptEcdsa", "keptEd"), calls); calls.clear()
        assertEquals(SshKeyKind.ED25519 to "D2", pick(null, null, "D2"))          // first use: Ed25519 when it can
        assertEquals(SshKeyKind.ECDSA_P256 to "E2", pick(null, null, null))       // the Keystore refuses Ed25519
        assertEquals(listOf("keptEcdsa", "keptEd", "newEd", "keptEcdsa", "keptEd", "newEd", "newEcdsa"), calls); calls.clear()
        assertEquals(SshKeyKind.ECDSA_P256 to "E1", pick("E1", "D1", "D2"))       // once ECDSA, always ECDSA
        assertEquals(listOf("keptEcdsa"), calls)                                   // CONTROL: no new key is made
    }

    private fun newKey() = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun verifySshsig(signed: ByteArray): Boolean {
        val b = Buffer.PlainBuffer(sshsig)
        assertEquals("SSHSIG", String(ByteArray(6).also { b.readRawBytes(it) }))
        b.readUInt32()
        b.readBytes()                                              // the public key (the same key as spki)
        val namespace = b.readBytes(); val reserved = b.readBytes(); val hashAlg = b.readBytes()
        val signature = b.readBytes()                              // string "ecdsa-sha2-nistp256", string (mpint r, mpint s)
        val toSign = "SSHSIG".toByteArray() + sshString(namespace) + sshString(reserved) + sshString(hashAlg) +
            sshString(MessageDigest.getInstance("SHA-512").digest(signed))
        val pub: PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
        return JcaEcdsaP256Signature().apply { initVerify(pub); update(toSign) }.verify(signature)
    }

    private fun sshString(data: ByteArray): ByteArray =
        byteArrayOf((data.size ushr 24).toByte(), (data.size ushr 16).toByte(), (data.size ushr 8).toByte(), data.size.toByte()) + data
}
