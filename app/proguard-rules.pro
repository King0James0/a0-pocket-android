# A0 Pocket ProGuard rules. Add rules here as new dependencies require them.

# sshj pulls in net.i2p EdDSA, which names a JDK-only class Android does not have (R8: missing class).
-dontwarn sun.security.x509.X509Key
# BouncyCastle loads its algorithm classes by name (reflection); sshj asks the "BC" provider for curve25519.
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { *; }
# termlib's native libvterm reads and writes CellRun, ScreenCell, TermRect, ... by their field and method NAMES (JNI);
# termlib 0.1.0's own rules keep only public members, so R8 renamed fgRed to a and the terminal aborted in a release
# build (2026-12-21). tools/check_native_names.py checks every class a native library names.
-keep class org.connectbot.terminal.** { *; }
