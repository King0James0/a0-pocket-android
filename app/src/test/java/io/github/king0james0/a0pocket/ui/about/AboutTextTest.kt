package io.github.king0james0.a0pocket.ui.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** House rule 24: the About screen says the app is unofficial and credits Agent Zero's MIT licence as written. */
class AboutTextTest {
    @Test
    fun theAppIsNamedAnUnofficialClientForAgentZero() {
        assertTrue(AboutText.UNOFFICIAL.startsWith("A0 Pocket is an unofficial client for Agent Zero."))
        assertEquals("A0 Pocket 0.1.0", AboutText.version("0.1.0"))
    }

    @Test
    fun theCreditQuotesAgentZerosLicenceLines() {                   // Agent Zero's LICENSE, lines 1 and 3
        assertTrue(AboutText.AGENT_ZERO_LICENCE.contains("MIT License"))
        assertTrue(AboutText.AGENT_ZERO_LICENCE.endsWith("Copyright (c) 2025 Agent Zero, s.r.o"))
        assertEquals("https://github.com/agent0ai/agent-zero", AboutText.AGENT_ZERO_SOURCE)
    }
}
