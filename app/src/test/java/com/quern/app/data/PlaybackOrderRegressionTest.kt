package com.quern.app.data

import com.quern.app.data.addons.StremioAddonClient
import com.quern.app.data.local.SourceMemoryEntity
import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MaxResolutionCap
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.PreferredQuality
import com.quern.app.domain.model.ResourceDescriptor
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class PlaybackOrderRegressionTest {
    private val manifest = AddonManifest(
        "fixture", "Sample", resources = listOf(ResourceDescriptor("stream")), idPrefixes = listOf("tt")
    )
    private fun installed(path: String): InstalledAddon {
        val base = "https://example.com/$path"
        return InstalledAddon("$base/manifest.json", base, manifest)
    }
    private val a = installed("a")
    private val b = installed("b")
    private val server = MediaServerConfig("one", "Test", MediaServerType.JELLYFIN, "https://example.com")
    private val second = server.copy(id = "two", baseUrl = "https://example.com/two")
    private val order = listOf(SourceOrder.addonKey(a), SourceOrder.addonKey(b))
    private val filter = DeviceSourceFilter(preferredQuality = PreferredQuality.HIGHEST, sourceOrder = order)
    private val item = MediaItem("srv:one:series", "Test", MediaType.SERIES, imdbId = "tt0000000",
        origin = SourceOrigin.JELLYFIN, sourceId = server.id)
    private fun stream(addon: InstalledAddon, quality: String) = StreamSource(
        id = SourceOrder.addonKey(addon) + quality, title = quality, url = "https://example.com/$quality",
        origin = SourceOrigin.ADDON, providerName = manifest.name, addonId = manifest.id,
        qualityBadges = listOf(quality), isCached = true, sourceOrderKey = SourceOrder.addonKey(addon)
    )
    private val low = stream(a, "720p")
    private val high = stream(b, "1080p")

    @Test fun actualParserKeepsBothInstallationsInFailover() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.pathSegments.first()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"streams":[{"url":"https://example.com/$path.mp4","title":"1080p"}]}""".toResponseBody()).build()
        }.build()
        val client = StremioAddonClient(http, Json { ignoreUnknownKeys = true })
        suspend fun fetch(addon: InstalledAddon) = client.fetchStreams(addon, MediaType.MOVIE, "tt0000000").single()
        val first = fetch(a)
        val other = fetch(b)
        assertNotEquals(first.id, other.id)
        assertEquals(first.id, fetch(a.copy(manifest = manifest.copy(name = "Renamed"))).id)
        assertEquals(order, listOf(first.sourceOrderKey, other.sourceOrderKey))
        assertFalse(first.id.contains("example.com"))
        val ranked = rankPlaybackSourcesWithMemory(listOf(other, first), emptyMap(), deviceFilter = filter)
        assertEquals(first, ranked.first())
        assertEquals(listOf(other), PlayStartPolicy.alternatives(ranked, first.id, first.url))
        assertTrue(PlayStartPolicy.alternatives(ranked, first.id, first.url, setOf(other.id)).isEmpty())
    }

    @Test fun sameNameServersAreIndependentAndRenamingKeepsOrder() {
        val keys = listOf(SourceOrder.serverKey(server), SourceOrder.serverKey(second))
        assertNotEquals(keys.first(), keys.last())
        assertEquals(keys.first(), SourceOrder.serverKey(server.copy(name = "Updated")))
        val source = high.copy(addonId = null, origin = SourceOrigin.JELLYFIN, providerName = server.name)
        assertEquals(1, SourceOrder.rank(source.copy(sourceOrderKey = keys.last()), keys))
        assertEquals(0, SourceOrder.rank(source.copy(sourceOrderKey = keys.first()), keys))
    }

    @Test fun olderOrdersExpandWithoutDroppingHiddenChoices() {
        val old = listOf("server:Test", "addon:fixture|Sample", "server:Hidden")
        assertEquals(listOf(SourceOrder.serverKey(server), SourceOrder.serverKey(second)) + order + "server:Hidden",
            SourceOrder.expandLegacy(old, listOf(a, b.copy(enabled = false)), listOf(server, second)))
        assertEquals(1, SourceOrder.rank(low, old))
        assertEquals(1, SourceOrder.rank(high, old))
        assertTrue(SourceOrder.expandLegacy(emptyList(), listOf(a), listOf(server)).isEmpty())
    }

    @Test fun firstSourceUsesTheSameIdAsTheRequestForServerEpisodes() {
        val episode = "srv:one:episode"
        val keys = order + SourceOrder.serverKey(server)
        assertEquals(item.imdbId, playbackAddonLookupId(item, episode))
        val ordered = SourceOrder.PlaybackOrder(keys, listOf(a, b), listOf(server))
        val required = ordered.firstForTitle(item, episode)
        assertEquals(keys.first(), required)
        assertTrue(PlayStartPolicy.canStartEarly(low, null, required))
        assertFalse(PlayStartPolicy.canStartEarly(high, null, required))
        val unknown = item.copy(imdbId = null)
        assertNull(playbackAddonLookupId(unknown, episode))
        assertEquals(keys.last(), ordered.firstForTitle(unknown, episode))
        assertEquals("tt1:2:3", playbackAddonLookupId(item, "tt1:2:3"))
    }

    @Test fun labelOnlyCreditsOrderWhenItChangesTheWinner() {
        fun reason(vararg sources: StreamSource) =
            playbackRankingWithMemory(sources.toList(), emptyMap(), deviceFilter = filter).reason
        assertEquals(SourceSelectionReason.YOUR_ORDER, reason(low, high))
        assertNotEquals(SourceSelectionReason.YOUR_ORDER, reason(low))
        assertNotEquals(SourceSelectionReason.YOUR_ORDER, reason(low, stream(a, "1080p")))
        assertNotEquals(SourceSelectionReason.YOUR_ORDER, reason(low.copy(isCached = false), high))
        val capped = filter.copy(maxResolutionCap = MaxResolutionCap.P720, sourceOrder = order.reversed())
        val result = playbackRankingWithMemory(listOf(high, low), emptyMap(), deviceFilter = capped)
        assertEquals(low, result.sources.first())
        assertEquals(SourceSelectionReason.DEVICE_COMPATIBLE, result.reason)
    }

    @Test fun knownFailuresTakePriorityOverOrderAndItsLabel() {
        val key = sourceMemoryKey(low)
        val bad = SourceMemoryEntity("test", key.first, key.second, key.third, 0, 3, 1L)
        val result = playbackRankingWithMemory(listOf(low, high), mapOf(key to bad), deviceFilter = filter)
        assertEquals(high, result.sources.first())
        assertNotEquals(SourceSelectionReason.YOUR_ORDER, result.reason)
    }
}
