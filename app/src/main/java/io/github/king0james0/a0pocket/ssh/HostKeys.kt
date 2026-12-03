package io.github.king0james0.a0pocket.ssh

import java.security.MessageDigest
import java.util.Base64

/** The terminal's host-key rule (A7, HR11): a new host asks, a changed key blocks, the same key connects. */
object HostKeys {
    enum class Verdict { NEW, SAME, CHANGED }

    /** OpenSSH's form, as `ssh-keygen -l` prints it: "SHA256:" + base64 (no padding) of the key's SSH blob. */
    fun fingerprint(blob: ByteArray): String =
        "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(blob))

    fun verdict(pinned: String?, presented: String): Verdict = when (pinned) {
        null -> Verdict.NEW
        presented -> Verdict.SAME
        else -> Verdict.CHANGED
    }
}

/** Where the terminal connects. There is no default: the user types all three (A7). */
data class SshTarget(val host: String, val user: String, val port: Int) {
    companion object {
        /**
         * The sentence for the first wrong field, or null when all three are good. Spaces at the ends are
         * ignored (a phone keyboard often adds one); a space inside a field is wrong.
         */
        fun problem(host: String, user: String, port: String): String? {
            val h = host.trim()
            val u = user.trim()
            return when {
                h.isEmpty() -> "Type the host name or address."
                h.any { it.isWhitespace() || it == '@' || it == '/' } ->
                    "Type only the host name or address. Put the user and the port in their own fields."
                u.isEmpty() -> "Type the user name."
                u.any { it.isWhitespace() || it == '@' } -> "The user name has no spaces and no @."
                port.trim().toIntOrNull()?.let { it in 1..65535 } != true -> "The port is a number from 1 to 65535."
                else -> null
            }
        }

        fun of(host: String, user: String, port: String): SshTarget? =
            if (problem(host, user, port) != null) null else SshTarget(host.trim(), user.trim(), port.trim().toInt())
    }
}
