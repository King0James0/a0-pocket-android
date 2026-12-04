package io.github.king0james0.a0pocket.ui.about

/**
 * The About screen's words (house rule 24), kept apart from Compose for the unit test. The licence line is
 * Agent Zero's own LICENSE file (github.com/agent0ai/agent-zero): its lines 1 and 3.
 */
object AboutText {
    const val UNOFFICIAL = "A0 Pocket is an unofficial client for Agent Zero. It is not made by the Agent Zero project."
    const val AGENT_ZERO_LICENCE = "Agent Zero is open source under the MIT License. Copyright (c) 2025 Agent Zero, s.r.o"
    const val AGENT_ZERO_SOURCE = "https://github.com/agent0ai/agent-zero"
    const val LIBRARIES = "A0 Pocket is built with these open-source libraries. Each one shows its licence."

    fun version(name: String) = "A0 Pocket $name"
}
