package com.quern.app.data.plugins

import com.quern.app.data.local.toDomain
import com.quern.app.data.local.toEntity
import com.quern.app.domain.model.InstalledPlugin
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.PluginRepository
import com.quern.app.domain.model.PluginValidationErrorCode
import com.quern.app.domain.model.PluginValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginManifestValidatorTest {

    private val repoUrl = "https://example.com/plugins.json"

    private fun sampleManifestJson(
        formatVersion: Int = 1,
        repoId: String = "com.example.repo",
        repoName: String = "Example Repository",
        repoVersion: String = "1.2.0",
        pluginsJson: String = """
            [
              {
                "id": "example_movies",
                "name": "Example Movie Plugin",
                "version": "1.0.0",
                "scriptUrl": "https://example.com/plugins/example_movies.js",
                "sha256": "E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855",
                "types": ["movie", "series"],
                "hosts": ["API.Example.com", "cdn.example.com", "api.example.com"]
              }
            ]
        """.trimIndent()
    ): String = """
        {
          "formatVersion": $formatVersion,
          "id": "$repoId",
          "name": "$repoName",
          "version": "$repoVersion",
          "description": "User-installed sample repository",
          "plugins": $pluginsJson
        }
    """.trimIndent()

    @Test
    fun validV1Manifest_parsesAndNormalizesFields() {
        val result = PluginManifestValidator.validateManifest(sampleManifestJson(), repoUrl)
        assertTrue("Expected Valid, got $result", result is PluginValidationResult.Valid)
        val manifest = (result as PluginValidationResult.Valid).value

        assertEquals(1, manifest.formatVersion)
        assertEquals("com.example.repo", manifest.id)
        assertEquals("Example Repository", manifest.name)
        assertEquals("1.2.0", manifest.version)
        assertEquals("User-installed sample repository", manifest.description)
        assertEquals(1, manifest.plugins.size)

        val plugin = manifest.plugins.single()
        assertEquals("example_movies", plugin.id)
        assertEquals("https://example.com/plugins/example_movies.js", plugin.scriptUrl)
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            plugin.sha256
        )
        assertEquals(listOf(MediaType.MOVIE, MediaType.SERIES), plugin.types)
        assertEquals(listOf("api.example.com", "cdn.example.com"), plugin.hosts)
        assertEquals(listOf("api.example.com", "cdn.example.com"), manifest.allDeclaredHosts)
    }

    @Test
    fun rejectsUnsupportedFormatVersion() {
        val result = PluginManifestValidator.validateManifest(
            sampleManifestJson(formatVersion = 2),
            repoUrl
        )
        assertError(result, PluginValidationErrorCode.UNSUPPORTED_FORMAT_VERSION)
    }

    @Test
    fun rejectsMalformedJson() {
        val result = PluginManifestValidator.validateManifest("{ not valid json", repoUrl)
        assertError(result, PluginValidationErrorCode.INVALID_JSON)
    }

    @Test
    fun rejectsManifestOver256Kb() {
        val oversized = ByteArray(PluginManifestValidator.MAX_MANIFEST_BYTES + 1) { ' '.code.toByte() }
        val result = PluginManifestValidator.validateManifest(oversized, repoUrl)
        assertError(result, PluginValidationErrorCode.MANIFEST_TOO_LARGE)
    }

    @Test
    fun rejectsNonHttpsOrPrivateRepositoryUrls() {
        val badUrls = listOf(
            "http://example.com/plugins.json",
            "file:///sdcard/plugins.json",
            "https://localhost/plugins.json",
            "https://127.0.0.1/plugins.json",
            "https://192.168.1.10/plugins.json",
            "https://10.0.0.1/plugins.json",
            "https://[::1]/plugins.json",
            "https://router.local/plugins.json",
            "https://user:pass@example.com/plugins.json"
        )
        for (badUrl in badUrls) {
            val result = PluginManifestValidator.validateManifest(sampleManifestJson(), badUrl)
            assertError(result, PluginValidationErrorCode.INVALID_REPOSITORY_URL)
        }
    }

    @Test
    fun rejectsInvalidRepositoryId() {
        for (badId in listOf("a", "UPPERCASE", "bad id", "bad/id", "x".repeat(65))) {
            val result = PluginManifestValidator.validateManifest(
                sampleManifestJson(repoId = badId),
                repoUrl
            )
            assertError(result, PluginValidationErrorCode.INVALID_REPOSITORY_ID)
        }
    }

    @Test
    fun rejectsEmptyPluginsList() {
        val result = PluginManifestValidator.validateManifest(
            sampleManifestJson(pluginsJson = "[]"),
            repoUrl
        )
        assertError(result, PluginValidationErrorCode.EMPTY_PLUGINS)
    }

    @Test
    fun rejectsMoreThan50Plugins() {
        val plugins = (1..51).joinToString(prefix = "[", postfix = "]") { idx ->
            """
            {
              "id": "plugin_$idx",
              "name": "Plugin $idx",
              "version": "1.0.0",
              "scriptUrl": "https://example.com/p$idx.js",
              "types": ["movie"],
              "hosts": ["api.example.com"]
            }
            """.trimIndent()
        }
        val result = PluginManifestValidator.validateManifest(
            sampleManifestJson(pluginsJson = plugins),
            repoUrl
        )
        assertError(result, PluginValidationErrorCode.TOO_MANY_PLUGINS)
    }

    @Test
    fun rejectsDuplicatePluginIds() {
        val plugins = """
            [
              {
                "id": "dup_plugin",
                "name": "First",
                "version": "1.0.0",
                "scriptUrl": "https://example.com/a.js",
                "types": ["movie"],
                "hosts": ["api.example.com"]
              },
              {
                "id": "dup_plugin",
                "name": "Second",
                "version": "1.0.0",
                "scriptUrl": "https://example.com/b.js",
                "types": ["series"],
                "hosts": ["cdn.example.com"]
              }
            ]
        """.trimIndent()
        val result = PluginManifestValidator.validateManifest(
            sampleManifestJson(pluginsJson = plugins),
            repoUrl
        )
        assertError(result, PluginValidationErrorCode.DUPLICATE_PLUGIN_ID)
    }

    @Test
    fun rejectsInvalidScriptUrls() {
        val badScriptUrls = listOf(
            "http://example.com/plugin.js",
            "javascript:alert(1)",
            "file:///data/local/tmp/plugin.js",
            "https://127.0.0.1/plugin.js",
            "https://192.168.1.50/plugin.js",
            "https://internal.local/plugin.js"
        )
        for (badScript in badScriptUrls) {
            val plugins = """
                [
                  {
                    "id": "example_plugin",
                    "name": "Example",
                    "version": "1.0.0",
                    "scriptUrl": "$badScript",
                    "types": ["movie"],
                    "hosts": ["api.example.com"]
                  }
                ]
            """.trimIndent()
            val result = PluginManifestValidator.validateManifest(
                sampleManifestJson(pluginsJson = plugins),
                repoUrl
            )
            assertError(result, PluginValidationErrorCode.INVALID_SCRIPT_URL)
        }
    }

    @Test
    fun rejectsUnsupportedTypesOrEmptyTypes() {
        for (typesJson in listOf("""[]""", """["channel"]""", """["movie", "live"]""")) {
            val plugins = """
                [
                  {
                    "id": "example_plugin",
                    "name": "Example",
                    "version": "1.0.0",
                    "scriptUrl": "https://example.com/plugin.js",
                    "types": $typesJson,
                    "hosts": ["api.example.com"]
                  }
                ]
            """.trimIndent()
            val result = PluginManifestValidator.validateManifest(
                sampleManifestJson(pluginsJson = plugins),
                repoUrl
            )
            assertError(result, PluginValidationErrorCode.INVALID_TYPES)
        }
    }

    @Test
    fun rejectsWildcardPrivateOrMalformedHosts() {
        val badHosts = listOf(
            "*.example.com",
            "*",
            "https://api.example.com",
            "api.example.com:443",
            "api.example.com/path",
            "localhost",
            "sub.localhost",
            "box.local",
            "127.0.0.1",
            "192.168.1.10",
            "::1",
            "singlelabel"
        )
        for (badHost in badHosts) {
            assertNull("Expected '$badHost' to be rejected", PluginManifestValidator.normalizePublicHostname(badHost))
            val plugins = """
                [
                  {
                    "id": "example_plugin",
                    "name": "Example",
                    "version": "1.0.0",
                    "scriptUrl": "https://example.com/plugin.js",
                    "types": ["movie"],
                    "hosts": ["$badHost"]
                  }
                ]
            """.trimIndent()
            val result = PluginManifestValidator.validateManifest(
                sampleManifestJson(pluginsJson = plugins),
                repoUrl
            )
            assertError(result, PluginValidationErrorCode.INVALID_HOSTS)
        }
    }

    @Test
    fun rejectsMoreThan10Hosts() {
        val hosts = (1..11).joinToString(prefix = "[", postfix = "]") { "\"h$it.example.com\"" }
        val plugins = """
            [
              {
                "id": "example_plugin",
                "name": "Example",
                "version": "1.0.0",
                "scriptUrl": "https://example.com/plugin.js",
                "types": ["movie"],
                "hosts": $hosts
              }
            ]
        """.trimIndent()
        val result = PluginManifestValidator.validateManifest(
            sampleManifestJson(pluginsJson = plugins),
            repoUrl
        )
        assertError(result, PluginValidationErrorCode.TOO_MANY_HOSTS)
    }

    @Test
    fun rejectsMalformedSha256InManifest() {
        val plugins = """
            [
              {
                "id": "example_plugin",
                "name": "Example",
                "version": "1.0.0",
                "scriptUrl": "https://example.com/plugin.js",
                "sha256": "not-a-valid-sha256",
                "types": ["movie"],
                "hosts": ["api.example.com"]
              }
            ]
        """.trimIndent()
        val result = PluginManifestValidator.validateManifest(
            sampleManifestJson(pluginsJson = plugins),
            repoUrl
        )
        assertError(result, PluginValidationErrorCode.INVALID_SHA256)
    }

    @Test
    fun validateScriptBytes_verifiesSizeAndSha256() {
        val script = "globalThis.quernPlugin = { version: 1, async getStreams() { return { streams: [] }; } };"
        val bytes = script.toByteArray(Charsets.UTF_8)
        val digest = PluginManifestValidator.sha256Hex(bytes)

        val ok = PluginManifestValidator.validateScriptBytes(bytes, digest)
        assertTrue(ok is PluginValidationResult.Valid)
        assertEquals(script, (ok as PluginValidationResult.Valid).value)

        val okNoHash = PluginManifestValidator.validateScriptBytes(bytes, null)
        assertTrue(okNoHash is PluginValidationResult.Valid)

        val mismatch = PluginManifestValidator.validateScriptBytes(
            bytes,
            "0".repeat(64)
        )
        assertError(mismatch, PluginValidationErrorCode.SHA256_MISMATCH)

        val oversized = ByteArray(PluginManifestValidator.MAX_SCRIPT_BYTES + 1) { 'a'.code.toByte() }
        val tooBig = PluginManifestValidator.validateScriptBytes(oversized, null)
        assertError(tooBig, PluginValidationErrorCode.SCRIPT_TOO_LARGE)
    }

    @Test
    fun entityDomainMappers_roundTripCleanly() {
        val repo = PluginRepository(
            id = "com.example.repo",
            manifestUrl = repoUrl,
            name = "Example Repository",
            version = "1.0.0",
            enabled = true,
            priority = 2,
            lastUpdatedAt = 1_700_000_000_000L,
            manifestEtag = "\"v1\""
        )
        assertEquals(repo, repo.toEntity().toDomain())

        val plugin = InstalledPlugin(
            repoId = repo.id,
            pluginId = "example_movies",
            name = "Example Movie Plugin",
            version = "1.0.0",
            scriptUrl = "https://example.com/plugins/example_movies.js",
            scriptSha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            supportedTypes = listOf(MediaType.MOVIE, MediaType.SERIES),
            declaredHosts = listOf("api.example.com", "cdn.example.com"),
            cachedScript = "// cached",
            enabled = true,
            autoDisabled = false,
            consecutiveFailures = 0,
            priority = 1
        )
        val roundTripped = plugin.toEntity().toDomain()
        assertEquals(plugin, roundTripped)
        assertEquals("com.example.repo/example_movies", roundTripped.compositeId)
        assertTrue(roundTripped.isRunnable)
        assertFalse(roundTripped.copy(autoDisabled = true).isRunnable)
    }

    private fun assertError(
        result: PluginValidationResult<*>,
        expected: PluginValidationErrorCode
    ) {
        assertTrue("Expected Invalid($expected), got $result", result is PluginValidationResult.Invalid)
        assertEquals(expected, (result as PluginValidationResult.Invalid).code)
    }
}
