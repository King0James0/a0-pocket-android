package io.github.king0james0.a0pocket.ssh

import android.content.Context
import io.github.king0james0.a0pocket.chat.ChatDatabase
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.coroutines.runBlocking
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.security.PublicKey

/**
 * The saved host keys (Room `ssh_known_hosts`), checked with [HostKeys.verdict]. Only a SAME key connects.
 * A NEW host and a CHANGED key are refused here; the terminal then reads [last] and asks (NEW) or blocks
 * with a warning (CHANGED). Nothing is saved until the user says yes ([trust]).
 */
class KnownHostsVerifier(context: Context) : HostKeyVerifier {

    data class Seen(
        val host: String,
        val port: Int,
        val keyType: String,
        val fingerprint: String,
        val pinned: String?,
        val verdict: HostKeys.Verdict,
    )

    private val dao = ChatDatabase.get(context.applicationContext).knownHostDao()

    /** What the last check saw. The terminal clears it before each connect. */
    @Volatile var last: Seen? = null

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val keyType = KeyType.fromKey(key).toString()
        val fingerprint = HostKeys.fingerprint(Buffer.PlainBuffer().putPublicKey(key).compactData)
        val pinned = runBlocking { dao.find(hostname, port, keyType) }?.fingerprint
        val verdict = HostKeys.verdict(pinned, fingerprint)
        last = Seen(hostname, port, keyType, fingerprint, pinned, verdict)
        if (verdict == HostKeys.Verdict.CHANGED) {
            LogCollector.w(TAG, "host key CHANGED for $hostname:$port $keyType: saved=$pinned now=$fingerprint")
        }
        return verdict == HostKeys.Verdict.SAME
    }

    /** The user checked a NEW host's fingerprint and said yes. A CHANGED key is never saved this way. */
    suspend fun trust(seen: Seen) {
        if (seen.verdict != HostKeys.Verdict.NEW) return
        dao.upsert(
            KnownHostEntity(
                host = seen.host,
                port = seen.port,
                key_type = seen.keyType,
                fingerprint = seen.fingerprint,
                first_seen_ms = System.currentTimeMillis()
            )
        )
        LogCollector.d(TAG, "saved ${seen.host}:${seen.port} ${seen.keyType} ${seen.fingerprint}")
    }

    /** The user removed a host's saved key after a CHANGED warning. The next connect asks again. */
    suspend fun forget(host: String, port: Int) = dao.forget(host, port)

    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()

    companion object {
        private const val TAG = "KnownHostsVerifier"
    }
}
