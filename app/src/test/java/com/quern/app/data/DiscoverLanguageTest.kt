package com.quern.app.data

import com.quern.app.data.addons.CatalogFetchResult
import com.quern.app.data.metadata.TmdbClient
import com.quern.app.domain.model.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class DiscoverLanguageTest {
    private fun addon(id: String, vararg languages: String): InstalledAddon {
        val catalog = CatalogDefinition("movie", id, id, extra = listOf(
            CatalogExtra("lang", options = languages.toList()),
            CatalogExtra("genre", options = listOf("Sci-Fi", "Custom"))
        ))
        val base = "https://example.com/$id"
        return InstalledAddon("$base/manifest.json", base, AddonManifest(id, id, catalogs = listOf(catalog)))
    }

    private val first = addon("a", "ara", "English", "Other option", "Arabic", "nl")
    private val second = addon("b")
    private val all = DiscoverPolicy.buildCatalogsByType(listOf(first, second), true)
    private val ar = DiscoverSelection("movie", selectedLanguage = "ar")
    private fun entries(choice: DiscoverSelection) = DiscoverPolicy.activeCatalogsForSelection(all, choice)

    @Test fun canonicalCodesOrderAndOriginalSpellings() {
        assertEquals(listOf("de", "ar", "en", "tr", "ko", "ja", "hi", "fr", "es", "it", "pt", "ru", "Other option", "nl"),
            DiscoverPolicy.availableLanguagesForChoice(all, "movie", null, "de"))
        for (value in listOf("ar", "Arabic", "ara", " ARABIC ", "العربية")) assertEquals("ar", DiscoverLanguage.key(value))
        assertEquals("العربية", DiscoverLanguage.label("ar", Locale.forLanguageTag("ar")))
        assertEquals("ara", DiscoverPolicy.buildExtraParamsForCatalog(entries(ar).first(), ar)["lang"])
        assertEquals(1, entries(ar.copy(selectedLanguage = "Other option")).size)
    }

    @Test fun addonScopeAndNoLanguageNeverUseTmdb() {
        assertEquals(2, entries(DiscoverSelection("movie")).size)
        assertTrue(entries(DiscoverSelection("movie")).none { it.isTmdb })
        assertEquals(listOf("ar", "en", "Other option", "nl"),
            DiscoverPolicy.availableLanguagesForChoice(all, "movie", first.manifestUrl, "ar"))
        assertTrue(DiscoverPolicy.availableLanguagesForChoice(all, "movie", second.manifestUrl).isEmpty())
        val scoped = DiscoverPolicy.onAddonChanged(all, ar, first.manifestUrl)
        assertEquals(first, entries(scoped).single().addon)
        assertNull(DiscoverPolicy.onAddonChanged(all, ar, second.manifestUrl).selectedLanguage)
    }

    @Test fun noKeyOnlyOffersDeclaredOptions() {
        val client = TmdbClient(OkHttpClient(), Json, null, defaultApiKeyProvider = { "" })
        val map = DiscoverPolicy.buildCatalogsByType(listOf(second), client.getConfig().isConfigured)
        assertTrue(DiscoverPolicy.availableLanguagesForChoice(map, "movie", null).isEmpty())
        val declared = DiscoverPolicy.buildCatalogsByType(listOf(first), false)
        assertEquals(listOf("en", "ar", "Other option", "nl"), DiscoverPolicy.availableLanguagesForChoice(declared, "movie", null))
        assertEquals(first, DiscoverPolicy.activeCatalogsForSelection(declared, ar).single().addon)
    }

    @Test fun oldChoicesAndGenreChanges() {
        val legacy = Json.decodeFromString<SavedDiscoverChoice>("""{"typeKey":"movie","catalogKey":"old"}""")
        assertEquals(DiscoverSelection("movie"), DiscoverPolicy.resolveInitialSelection(all, legacy))
        val restored = DiscoverPolicy.resolveInitialSelection(all, legacy.copy(language = "Arabic", genre = "Custom"))!!
        assertEquals("ar", restored.selectedLanguage)
        assertEquals("Custom", restored.selectedGenre)
        assertNull(DiscoverPolicy.onLanguageChanged(all, restored, "ko").selectedGenre)
        val sci = DiscoverPolicy.onLanguageChanged(all, restored.copy(selectedGenre = "Sci-Fi"), "ko")
        assertEquals("Science Fiction", sci.selectedGenre)
        assertEquals(878, DiscoverGenres.id("movie", "Sci-Fi"))
        assertEquals(10759, DiscoverGenres.id("series", "Action"))
        assertEquals(10765, DiscoverGenres.id("series", "Sci-Fi"))
        assertNull(DiscoverGenres.id("series", "Horror"))
    }

    @Test fun knownIdsAndNormalizedTitleYear() {
        val seen = mutableSetOf<String>()
        val film = MediaItem("tt100", "Test-A", MediaType.MOVIE, year = "2024", tmdbId = 12)
        assertTrue(DiscoverIdentity.add(film, seen))
        assertFalse(DiscoverIdentity.add(film.copy(id = "tmdb:movie:12", title = "B", tmdbId = null), seen))
        assertFalse(DiscoverIdentity.add(film.copy(id = "x", imdbId = "tt100", tmdbId = null, year = null), seen))
        assertFalse(DiscoverIdentity.add(film.copy(id = "y", title = " TEST a ", tmdbId = null), seen))
        assertTrue(DiscoverIdentity.add(film.copy(id = "z", tmdbId = null, year = "2025"), seen))
        assertTrue(DiscoverIdentity.add(film.copy(id = "tmdb:series:12", type = MediaType.SERIES), seen))
    }

    private fun client(status: Int, check: (okhttp3.HttpUrl) -> Unit): TmdbClient {
        val http = OkHttpClient.Builder().addInterceptor {
            check(it.request().url)
            Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
                .body("""{"total_pages":2,"results":[{"id":42,"title":"Test","release_date":"2024-01-01","poster_path":"/test.jpg"}]}""".toResponseBody()).build()
        }.build()
        return TmdbClient(http, Json, null, defaultApiKeyProvider = { "fixture" })
    }

    @Test fun animationUsesBothEndpointsAndCachesByPage() = runBlocking {
        val paths = mutableListOf<String>()
        val client = client(200) { url ->
            paths += url.encodedPath + "/" + url.queryParameter("page")
            assertEquals("16,18", url.queryParameter("with_genres"))
            assertEquals("ar", url.queryParameter("with_original_language"))
            assertEquals("popularity.desc", url.queryParameter("sort_by"))
        }
        assertTrue(client.plannedHomeRowSpecs().isEmpty())
        val selection = ar.copy(typeKey = "anime", selectedGenre = "Drama")
        for (entry in entries(selection)) {
            for (page in listOf(1, 1, 2)) {
                val result = client.fetchDiscoverPage(selection, entry.rawType, page) as CatalogFetchResult.Success
                assertEquals(page == 2, result.lastPage)
                assertEquals("tmdb:" + entry.rawType + ":42", result.items.single().id)
                assertNotNull(result.items.single().posterUrl)
            }
        }
        assertEquals(listOf("/3/discover/movie/1", "/3/discover/movie/2", "/3/discover/tv/1", "/3/discover/tv/2"), paths)
    }

    @Test fun rateLimitAndRejectedKeyAreFailures() = runBlocking {
        for (status in listOf(429, 401, 403)) {
            var calls = 0
            val client = client(status) { calls++ }
            assertTrue(client.fetchDiscoverPage(ar, "movie", 1) is CatalogFetchResult.Failure)
            assertEquals(1, calls)
        }
    }

    private fun withPaging(fetcher: DiscoverPageFetcher, check: (DiscoverPagingController, DiscoverPolicyTest.VirtualClock) -> Unit) {
        val clock = DiscoverPolicyTest.VirtualClock()
        val scope = CoroutineScope(clock)
        try {
            check(DiscoverPagingController(scope, fetcher, fastFillGraceMs = 0), clock)
        } finally { scope.cancel() }
    }

    @Test fun mixedPagesDeduplicateAndAdvanceByPageNumber() {
        val pages = mutableListOf<Int?>()
        val item = MediaItem("tt101", "Test", MediaType.MOVIE, year = "2024")
        withPaging({ entry, _, page ->
            if (!entry.isTmdb) CatalogFetchResult.Success(listOf(item), 1)
            else {
                pages += page
                val rows = listOf(item.copy(id = "tmdb:movie:1"), item.copy(id = "tmdb:movie:${page}0", title = "T$page"))
                CatalogFetchResult.Success(rows, 2, page == 2)
            }
        }) { ctrl, time ->
            ctrl.loadChoice(entries(ar), ar, false)
            time.advanceTo(299)
            assertTrue(pages.isEmpty())
            time.advanceTo(300)
            ctrl.loadNextPage()
            assertEquals(listOf(1, 2), pages)
            assertEquals(listOf("Test", "T1", "T2"), ctrl.state.value.items.map { it.title })
            assertTrue(ctrl.state.value.endReached)
        }
    }

    @Test fun failedTmdbIsSilentWithAddonAndRetryableAlone() {
        var requests = 0
        withPaging({ entry, _, _ ->
            if (entry.isTmdb) { requests++; CatalogFetchResult.Failure("429") }
            else CatalogFetchResult.Success(listOf(MediaItem("a", "A", MediaType.MOVIE)), 1)
        }) { ctrl, time ->
            ctrl.loadChoice(entries(ar), ar, false)
            time.advanceTo(300)
            assertEquals(1, ctrl.state.value.items.size)
            assertFalse(ctrl.state.value.firstPageError || ctrl.state.value.nextPageError)
            val ko = ar.copy(selectedLanguage = "ko")
            ctrl.loadChoice(entries(ko), ko, false)
            time.advanceTo(900)
            assertTrue(ctrl.state.value.firstPageError)
            assertEquals(2, requests)
            ctrl.retry()
            assertEquals(3, requests)
        }
    }

    @Test fun staleAnswerAndDebouncedChoiceCannotReplaceNewLanguage() {
        val calls = mutableListOf<String?>()
        withPaging({ _, choice, _ ->
            calls += choice.selectedLanguage
            if (choice.selectedLanguage == "ja") withContext(NonCancellable) { delay(900) }
            CatalogFetchResult.Success(listOf(MediaItem("x", choice.selectedLanguage!!, MediaType.MOVIE)), 1, true)
        }) { ctrl, time ->
            fun load(lang: String) {
                val next = ar.copy(selectedLanguage = lang)
                ctrl.loadChoice(entries(next), next, false)
            }
            load("ko")
            time.advanceTo(200)
            load("ja")
            time.advanceTo(500)
            load("de")
            time.advanceTo(1500)
            assertEquals(listOf("ja", "de"), calls)
            assertEquals("de", ctrl.state.value.items.single().title)
        }
    }
}
