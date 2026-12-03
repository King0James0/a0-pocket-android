package io.github.king0james0.a0pocket.config

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class QrConfigPayloadTest {
    @Test
    fun aPayloadWithNoPortGetsTheHttpsPort() {
        val p = Json.decodeFromString(
            QrConfigPayload.serializer(),
            """{"v":1,"a0_host":"https://a0.example.com","mobile_api_base":"/m","client_id":"c","display_name":"d"}"""
        )
        assertEquals(443, p.port)
        assertEquals("https://a0.example.com", p.a0Host)
    }
}
