package io.github.king0james0.a0pocket.ssh

import net.schmizz.sshj.signature.AbstractSignature
import net.schmizz.sshj.signature.Signature

/**
 * sshj `Signature` for ecdsa-sha2-nistp256 that signs through the default JCA lookup, for the same reason as
 * [JcaEd25519Signature]: sshj's own SignatureECDSA asks for provider "BC" once BouncyCastle is registered, and BC
 * cannot sign with a Keystore-backed private key. JCA gives a DER signature; SSH wants mpint r, mpint s.
 */
class JcaEcdsaP256Signature : AbstractSignature(
    java.security.Signature.getInstance(SshKeyKind.ECDSA_P256.jcaSignature),
    SshKeyKind.ECDSA_P256.sshName
) {

    override fun encode(sig: ByteArray): ByteArray = SshKeyFormats.ecdsaDerToSsh(sig)

    override fun verify(H: ByteArray): Boolean =
        signature.verify(SshKeyFormats.ecdsaSshToDer(extractSig(H, SshKeyKind.ECDSA_P256.sshName)))

    class Factory : net.schmizz.sshj.common.Factory.Named<Signature> {
        override fun create(): Signature = JcaEcdsaP256Signature()
        override fun getName(): String = SshKeyKind.ECDSA_P256.sshName
    }
}
