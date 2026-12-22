package io.github.king0james0.a0pocket

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Date

/** A certificate authority made for one test run only, and the server certificates it issues for 127.0.0.1. */
class ThrowawayCa(name: String = "CN=a0pocket throwaway test CA") {
    class Issued(val keys: KeyPair, val certificate: X509Certificate) {
        /** The private key and the certificate in one PEM text, as Python's `load_cert_chain` reads them. */
        val pem get() = pem("PRIVATE KEY", keys.private.encoded) + pem("CERTIFICATE", certificate.encoded)
    }

    private val keys = newKeys()
    val certificate: X509Certificate = JcaX509CertificateConverter().getCertificate(
        X500Name(name).let { JcaX509v3CertificateBuilder(it, BigInteger.ONE, at(-60_000), at(DAY), it, keys.public) }
            .addExtension(Extension.basicConstraints, true, BasicConstraints(true))
            .addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign))
            .addExtension(Extension.subjectKeyIdentifier, false, JcaX509ExtensionUtils().createSubjectKeyIdentifier(keys.public))
            .build(JcaContentSignerBuilder("SHA256withECDSA").build(keys.private)))
    val pem get() = pem("CERTIFICATE", certificate.encoded)

    /** A server certificate for the address [ip], good until [untilMs] from now (a time in the past: expired). */
    fun issue(ip: String = "127.0.0.1", untilMs: Long = DAY): Issued {
        val own = newKeys()
        val ext = JcaX509ExtensionUtils()
        return Issued(own, JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(certificate, BigInteger.TWO, at(minOf(-60_000, untilMs - DAY)), at(untilMs), X500Name("CN=$ip"), own.public)
                .addExtension(Extension.basicConstraints, true, BasicConstraints(false))
                .addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature))
                .addExtension(Extension.extendedKeyUsage, false, ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth))
                .addExtension(Extension.subjectAlternativeName, false, GeneralNames(GeneralName(GeneralName.iPAddress, ip)))
                .addExtension(Extension.authorityKeyIdentifier, false, ext.createAuthorityKeyIdentifier(certificate))
                .addExtension(Extension.subjectKeyIdentifier, false, ext.createSubjectKeyIdentifier(own.public))
                .build(JcaContentSignerBuilder("SHA256withECDSA").build(keys.private))))
    }

    companion object {
        const val DAY = 86_400_000L

        /** A server certificate for 127.0.0.1 that signs itself, as a model app on the phone makes one. */
        fun selfSigned(): Issued {
            val own = newKeys()
            val name = X500Name("CN=127.0.0.1")
            return Issued(own, JcaX509CertificateConverter().getCertificate(
                JcaX509v3CertificateBuilder(name, BigInteger.ONE, at(-60_000), at(DAY), name, own.public)
                    .addExtension(Extension.subjectAlternativeName, false, GeneralNames(GeneralName(GeneralName.iPAddress, "127.0.0.1")))
                    .build(JcaContentSignerBuilder("SHA256withECDSA").build(own.private))))
        }

        private fun newKeys(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        private fun at(fromNowMs: Long) = Date(System.currentTimeMillis() + fromNowMs)
        private fun pem(kind: String, der: ByteArray) = "-----BEGIN $kind-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n-----END $kind-----\n"
    }
}
