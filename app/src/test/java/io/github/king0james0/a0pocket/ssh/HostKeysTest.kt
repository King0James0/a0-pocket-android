package io.github.king0james0.a0pocket.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class HostKeysTest {
    // A throwaway ed25519 public key and the fingerprint `ssh-keygen -lf` printed for it (2026-12-03).
    private val blob = Base64.getDecoder().decode("AAAAC3NzaC1lZDI1NTE5AAAAIKdXEbQ3pKcGfsL0kHpoq6JcYILLcahKZ+skkOXDr8ZX")
    private val keygen = "SHA256:xX4BU7X/9VeEqZzBex0H+PdzAtTqEee0DZQxABjtGoA"

    @Test
    fun theFingerprintIsWhatSshKeygenPrints() {
        assertEquals(keygen, HostKeys.fingerprint(blob))
    }

    @Test
    fun oneChangedByteGivesAnotherFingerprint() {                // CONTROL: the test above is not a constant
        val other = blob.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertNotEquals(keygen, HostKeys.fingerprint(other))
    }

    @Test
    fun aNewHostAsksTheSameKeyConnectsAChangedKeyBlocks() {     // HR11, with the SAME key as the control
        assertEquals(HostKeys.Verdict.NEW, HostKeys.verdict(null, keygen))
        assertEquals(HostKeys.Verdict.SAME, HostKeys.verdict(keygen, keygen))
        assertEquals(HostKeys.Verdict.CHANGED, HostKeys.verdict("SHA256:other", keygen))
    }

    @Test
    fun thereIsNoDefaultTarget() {
        assertNull(SshTarget.of("", "", ""))
        assertNotNull(SshTarget.problem("", "", ""))
    }

    @Test
    fun eachWrongFieldIsNamedAndAGoodTargetIsKept() {
        assertEquals("Type the user name.", SshTarget.problem("server.lan", " ", "22"))
        assertEquals("The port is a number from 1 to 65535.", SshTarget.problem("server.lan", "me", "0"))
        assertEquals("The port is a number from 1 to 65535.", SshTarget.problem("server.lan", "me", "70000"))
        assertNotNull(SshTarget.problem("me@server.lan", "me", "22"))
        assertEquals(SshTarget("server.lan", "me", 2222), SshTarget.of(" server.lan ", "me", "2222"))
        assertEquals(SshTarget("fd00::1", "me", 22), SshTarget.of("fd00::1", "me", "22"))
        assertNotNull(SshTarget.problem("server lan", "me", "22"))        // CONTROL: a space INSIDE is still wrong
    }
}
