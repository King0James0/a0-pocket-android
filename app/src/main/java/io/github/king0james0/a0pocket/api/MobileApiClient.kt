package io.github.king0james0.a0pocket.api

import io.github.king0james0.a0pocket.api.models.HealthResponse
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * What is left of the old patch's client: the old setup screen's one server check. Every screen now uses
 * [PocketApi] on the contract; A3's pairing (Stage 12b) replaces the old setup and this file with it.
 */
object MobileApiClient {
    private const val TAG = "MobileApiClient"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true).build()
    }

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun health(): Result<HealthResponse> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url(buildUrl("/health")).get().build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw IOException("HTTP ${r.code} ${r.message}: ${body.take(200)}")
                json.decodeFromString(HealthResponse.serializer(), body)
            }
        }.onFailure { LogCollector.w(TAG, "health() failed: ${it.message}") }
    }

    private fun buildUrl(pathSuffix: String): String {
        val rawHost = ConfigManager.a0Host ?: throw IllegalStateException("a0_host not configured")
        val hostNoPort = rawHost.removePrefix("http://").removePrefix("https://").substringBefore(':')
        val base = ConfigManager.mobileApiBase.trimEnd('/')
        return "https://$hostNoPort:${ConfigManager.port}$base$pathSuffix"
    }
}
