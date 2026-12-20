package io.github.king0james0.a0pocket.lite

import io.github.king0james0.a0pocket.config.ConfigManager.CommandMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** L9's token numbers and L8's stored mode, below the screens. */
class A0LiteUsageTest {
    private fun usage(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test fun theProvidersTotalIsTheTokens() {
        assertEquals(133L, LiteLink.tokens(usage("""{"prompt_tokens": 111, "completion_tokens": 22, "total_tokens": 133}""")))
        assertEquals(30L, LiteLink.tokens(usage("""{"prompt_tokens": 20, "completion_tokens": 10}""")))
        assertNull("no numbers: not reported", LiteLink.tokens(usage("{}")))
        assertNull(LiteLink.tokens(null))
    }

    @Test fun theLineSaysNotReportedOnlyAfterATurn() {
        assertNull("nothing to say before a turn", LiteUsage("c", null, false, null).line())
        assertEquals("Tokens: last reply 1,266 · this chat 12,532", LiteUsage("c", 1266, true, 12532).line())
        assertEquals("Tokens: last reply not reported · this chat not reported", LiteUsage("c", null, true, null).line())
        assertEquals("Tokens: last reply - · this chat 532", LiteUsage("c", null, false, 532).line())
    }

    @Test fun anUnknownStoredModeIsTheSafeOne() {
        assertEquals(CommandMode.ASK, CommandMode.of(null))
        assertEquals(CommandMode.ASK, CommandMode.of("RUN_FREELY"))
        assertEquals(CommandMode.PLAN, CommandMode.of("PLAN"))
        assertEquals("Restricted", CommandMode.ASK.label)
        assertEquals("Unrestricted", CommandMode.FREE.label)
    }
}
