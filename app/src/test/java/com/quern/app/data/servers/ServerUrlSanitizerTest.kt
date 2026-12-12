package com.quern.app.data.servers

import com.quern.app.data.local.MediaServerEntity
import com.quern.app.data.stability.DiagnosticSanitizer
import com.quern.app.data.sync.cleanSyncedMediaUrls
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

class ServerUrlSanitizerTest {
    private val base = "https://example.com/asset"

    private val origins = setOf(checkNotNull(ServerOrigin.parse("https://EXAMPLE.com:443/root")))
    private val stream = "https://media.example.com/play?token=abc"
    private val poster = "https://images.example.com/p?api_key=x"

    private fun record(id: String, image: String, backdrop: String) = buildJsonObject {
        put("contentId", id)
        put("posterUrl", image)
        put("backdropUrl", backdrop)
        put("updatedAt", 27)
    }

    @Test fun signedAddonUrlsSurviveStorageAndSyncByteForByte() {
        for (url in listOf(stream, poster, "$poster&apikey=a%2fb+C&x=&x=1#f")) {
            assertSame(url, ServerUrlSanitizer.stripIfServer(url, "addon", origins))
            val item = record("addon", url, url)
            assertSame(item, item.cleanSyncedMediaUrls(origins))
        }
    }

    @Test fun matchingOriginStripsOnlyItsOwnFields() {
        assertEquals(base, ServerUrlSanitizer.stripIfServer("$base?token=abc", "item", origins))
        val item = record("item", "$base?api_key=x", stream)
        assertEquals(record("item", base, stream), item.cleanSyncedMediaUrls(origins))
    }

    @Test fun syncedServerIdWorksWithoutAnyLocalServer() {
        assertEquals(stream.substringBefore('?'), ServerUrlSanitizer.stripIfServer(stream, "srv:1:2", emptySet()))
        assertEquals(record("srv:1:2", poster.substringBefore('?'), stream.substringBefore('?')),
            record("srv:1:2", poster, stream).cleanSyncedMediaUrls(emptySet()))
    }

    @Test fun differentPortOrSchemePreservesSignedUrls() {
        for (url in listOf("https://example.com:8443/p?token=abc", "http://example.com:443/p?apikey=x")) {
            assertSame(url, ServerUrlSanitizer.stripIfServer(url, "item", origins))
            val item = record("item", url, poster)
            assertSame(item, item.cleanSyncedMediaUrls(origins))
        }
    }

    @Test fun mixedSyncRoundTripIsStableAfterOneCleanup() {
        val addon = record("addon", poster, stream)
        val server = record("srv:1:2", "$base?token=abc", "$base?width=8&api_key=x")
        val pulled = listOf(server, addon).map { it.cleanSyncedMediaUrls(origins) }
        assertEquals(record("srv:1:2", base, "$base?width=8"), pulled.first())
        assertSame(addon, pulled.last())
        val wire = JsonArray(pulled.map { it.cleanSyncedMediaUrls(origins) }).toString()
        val again = Json.parseToJsonElement(wire).jsonArray.map { it.jsonObject }
        assertEquals(pulled, again)
        again.forEach { assertSame(it, it.cleanSyncedMediaUrls(origins)) }
    }

    @Test fun onlyConfiguredMediaServerTypesCountEvenIfDisabled() {
        val row = MediaServerEntity("id", "Test", "PLEX", base, "", "", false)
        for (type in listOf("JELLYFIN", "EMBY", "PLEX")) {
            assertEquals(origins, listOf(row.copy(type = type)).serverOrigins())
        }
        assertTrue(listOf(row.copy(type = "WEBDAV", enabled = true)).serverOrigins().isEmpty())
    }

    @Test fun stripsEveryPositionAndPreservesEncodedData() {
        for (key in listOf("Api_KEY", "aPIkey", "X-PlEx-ToKen", "X-EmBy-ToKen", "TOKEN", "%74oken")) {
            val secret = "$key=a%2Fb%26other%3D2"
            assertEquals(base, ServerUrlSanitizer.strip("$base?$secret"))
            assertEquals("$base?a=1", ServerUrlSanitizer.strip("$base?$secret&a=1"))
            assertEquals("$base?a=1", ServerUrlSanitizer.strip("$base?a=1&$secret"))
            assertEquals("$base?a=1&a=%2f+b#f", ServerUrlSanitizer.strip("$base?a=1&$secret&a=%2f+b&$secret#f"))
        }
    }

    @Test fun untouchedWhenNoCredentials() {
        for (suffix in listOf("", "#x?token=a", "?a=1&b&c=&a=2", "?mytoken=x&name=token%3Dx")) {
            assertEquals(base + suffix, ServerUrlSanitizer.strip(base + suffix))
        }
    }

    @Test fun syncRoundTripRemovesLegacySecretsWithoutChangingProgress() {
        val incoming = buildJsonObject {
            put("posterUrl", "$base?X-Plex-Token=private&width=10")
            put("backdropUrl", "$base?api_key=private")
            put("lastStreamUrl", "$base?token=private")
            put("updatedAt", 27)
        }
        val clean = incoming.cleanSyncedMediaUrls(origins)
        assertNotSame(incoming, clean)
        assertEquals(buildJsonObject {
            put("posterUrl", "$base?width=10")
            put("backdropUrl", base)
            put("updatedAt", 27)
        }, clean)
        val wire = clean.cleanSyncedMediaUrls(origins).toString()
        assertFalse(wire.contains("private"))
        assertEquals(clean, Json.parseToJsonElement(wire).jsonObject.cleanSyncedMediaUrls(origins))
        assertSame(clean, clean.cleanSyncedMediaUrls(origins))
    }

    @Test fun diagnosticsHideShortSecretsAndHeaders() {
        for (key in listOf("Api_KEY", "aPIkey", "X-PlEx-ToKen", "X-EmBy-ToKen", "TOKEN")) {
            assertFalse(DiagnosticSanitizer.sanitizeMessage("/asset?$key=z9&x=1").contains("z9"))
            assertFalse(DiagnosticSanitizer.sanitizeMessage("$key: z9").contains("z9"))
        }
    }
}
