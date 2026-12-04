# A0 Pocket ProGuard rules. Add rules here as new dependencies require them.

# sshj pulls in net.i2p EdDSA, which names a JDK-only class Android does not have (R8: missing class).
-dontwarn sun.security.x509.X509Key
# BouncyCastle loads its algorithm classes by name (reflection); sshj asks the "BC" provider for curve25519.
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { *; }
