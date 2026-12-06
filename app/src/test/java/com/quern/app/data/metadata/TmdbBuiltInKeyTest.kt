package com.quern.app.data.metadata

import com.quern.app.data.stability.DiagnosticSanitizer
import com.quern.app.data.sync.QuernSyncEngine
import com.quern.app.domain.model.TMDB_HOME_ROW_SPECS
import com.quern.app.domain.model.TmdbConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TmdbBuiltInKeyTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun builtInKeyIsUsedWhenNoUserKeyIsSetAndNeverLeaksIntoSyncSecrets() {
        val fakeBuiltIn = "FAKE_BUILT_IN_TMDB_KEY_999"
        val client = TmdbClient(
            httpClient = OkHttpClient(),
            json = json,
            vault = null,
            defaultApiKeyProvider = { fakeBuiltIn }
        )

        val active = client.getConfig()
        assertEquals(fakeBuiltIn, active.apiKey)
        assertTrue(active.isConfigured)
        assertTrue(active.isUsingBuiltInKey)
        assertFalse(active.hasUserKey)

        // Vault-only config must be blank
        val userOnly = client.getUserConfig()
        assertEquals("", userOnly.apiKey)
        assertFalse(userOnly.isUsingBuiltInKey)

        // Sync secrets payload must NEVER contain the built-in key
        val secretsTmdb = QuernSyncEngine.buildTmdbSecretsJson(client)
        assertEquals("", secretsTmdb["apiKey"]?.jsonPrimitive?.content)
        assertEquals("en-US", secretsTmdb["language"]?.jsonPrimitive?.content)
        assertFalse(secretsTmdb.toString().contains(fakeBuiltIn))
    }

    @Test
    fun missingBuiltInKeyAndNoUserKeyLeavesTmdbUnconfigured() {
        val client = TmdbClient(
            httpClient = OkHttpClient(),
            json = json,
            vault = null,
            defaultApiKeyProvider = { "" }
        )

        val cfg = client.getConfig()
        assertFalse(cfg.isConfigured)
        assertFalse(cfg.isUsingBuiltInKey)
        assertFalse(cfg.hasUserKey)
    }

    @Test
    fun personalKeyOverridesBuiltInKey() {
        val fakeBuiltIn = "FAKE_BUILT_IN_TMDB_KEY_999"
        val personalKey = "USER_PERSONAL_KEY_123"
        val client = TmdbClient(
            httpClient = OkHttpClient(),
            json = json,
            vault = null,
            configOverride = { TmdbConfig(apiKey = personalKey, language = "ar-SA", isUsingBuiltInKey = false) },
            defaultApiKeyProvider = { fakeBuiltIn }
        )

        val cfg = client.getConfig()
        assertEquals(personalKey, cfg.apiKey)
        assertEquals("ar-SA", cfg.language)
        assertTrue(cfg.isConfigured)
        assertTrue(cfg.hasUserKey)
        assertFalse(cfg.isUsingBuiltInKey)
    }

    @Test
    fun diagnosticSanitizerRedactsBuiltInKey() {
        val fakeBuiltIn = "FAKE_BUILT_IN_TMDB_KEY_999"
        val raw = "IOException calling https://api.themoviedb.org/3/movie/1?api_key=$fakeBuiltIn"
        val sanitized = DiagnosticSanitizer.sanitizeMessage(raw, knownSecrets = listOf(fakeBuiltIn))
        assertFalse(sanitized.contains(fakeBuiltIn))
    }

    @Test
    fun fetchHomeCatalogRowCachesWithinSessionTtl() = runBlocking {
        val calls = AtomicInteger(0)
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                calls.incrementAndGet()
                val body = """
                    {"results":[{"id":10,"title":"Cached Movie","release_date":"2025-01-01","poster_path":"/p.jpg"}]}
                """.trimIndent().toResponseBody("application/json".toMediaType())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            })
            .build()

        val client = TmdbClient(
            httpClient = okHttp,
            json = json,
            vault = null,
            configOverride = { TmdbConfig(apiKey = "FAKE_USER_TMDB_KEY_111", language = "en-US", isUsingBuiltInKey = false) }
        )

        val spec = TMDB_HOME_ROW_SPECS.first()
        val first = client.fetchHomeCatalogRow(spec)
        val second = client.fetchHomeCatalogRow(spec)

        assertNotNull(first)
        assertEquals(first, second)
        assertEquals(1, calls.get())
    }

    @Test
    fun builtInKeyNeverAddsHomeRows() = runBlocking {
        val calls = AtomicInteger(0)
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                calls.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"results":[]}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val client = TmdbClient(
            httpClient = okHttp,
            json = json,
            vault = null,
            defaultApiKeyProvider = { "FAKE_BUILT_IN_TMDB_KEY_999" }
        )

        assertTrue(client.getConfig().isConfigured)
        assertTrue(client.plannedHomeRowSpecs().isEmpty())
        assertEquals(null, client.fetchHomeCatalogRow(TMDB_HOME_ROW_SPECS.first()))
        assertTrue(client.getHomeCatalogRows().isEmpty())
        assertEquals(0, calls.get())
    }
}