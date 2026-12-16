package com.quern.app.data

import com.quern.app.data.addons.CatalogFetchResult
import com.quern.app.data.addons.StremioAddonClient
import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.CatalogDefinition
import com.quern.app.domain.model.CatalogExtra
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.ResourceDescriptor
import kotlin.coroutines.resume
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class DiscoverPolicyTest {

    private fun addon(
        id: String,
        name: String,
        priority: Int = 0,
        enabled: Boolean = true,
        catalogs: List<CatalogDefinition>,
        secretTokenInUrl: String? = null
    ): InstalledAddon {
        val base = if (secretTokenInUrl != null) {
            "https://$id.example.com/$secretTokenInUrl"
        } else {
            "https://$id.example.com"
        }
        return InstalledAddon(
            manifestUrl = "$base/manifest.json",
            baseUrl = base,
            manifest = AddonManifest(
                id = id,
                name = name,
                catalogs = catalogs
            ),
            enabled = enabled,
            priority = priority
        )
    }

    private fun item(id: String, type: MediaType = MediaType.MOVIE, rawType: String? = null, year: String? = "2024") =
        MediaItem(
            id = id,
            title = "Title $id",
            type = type,
            year = year,
            rawType = rawType
        )

    @Test
    fun usableCatalogsExcludeCustomNonAnimeTypesAndDisambiguateAddonNamesWithoutUrls() {
        val usableMovie = CatalogDefinition(type = "movie", id = "top", name = "Popular")
        val searchOnly = CatalogDefinition(
            type = "movie",
            id = "search_only",
            extra = listOf(CatalogExtra(name = "search", isRequired = true))
        )
        val requiredNoOpts = CatalogDefinition(
            type = "movie",
            id = "broken",
            extra = listOf(CatalogExtra(name = "region", isRequired = true, options = emptyList()))
        )
        val customDoc = CatalogDefinition(type = "documentary", id = "docs", name = "Docs")

        assertTrue(DiscoverPolicy.isCatalogUsable(usableMovie))
        assertFalse(DiscoverPolicy.isCatalogUsable(searchOnly))
        assertFalse(DiscoverPolicy.isCatalogUsable(requiredNoOpts))

        val a1 = addon("a1", "Shared Name", priority = 0, catalogs = listOf(usableMovie, searchOnly, requiredNoOpts, customDoc), secretTokenInUrl = "secret_key_123")
        val a2 = addon("a2", "Shared Name", priority = 1, catalogs = listOf(CatalogDefinition(type = "movie", id = "top2", name = "Top")), secretTokenInUrl = "secret_key_456")
        val a3 = addon("a3", "Disabled", priority = 2, enabled = false, catalogs = listOf(CatalogDefinition(type = "movie", id = "off")))

        val grouped = DiscoverPolicy.buildCatalogsByType(listOf(a2, a3, a1))
        // Custom non-Anime type "documentary" must NOT appear in Discover
        assertEquals(listOf("movie"), grouped.keys.toList())
        assertEquals(2, grouped["movie"]!!.size)

        val addonOpts = DiscoverPolicy.availableAddonsForType(grouped, "movie")
        assertEquals(listOf("Shared Name (1)", "Shared Name (2)"), addonOpts.map { it.displayName })
        addonOpts.forEach { opt ->
            assertFalse("Addon label must never contain URL or key", opt.displayName.contains("http") || opt.displayName.contains("secret_key"))
        }
    }

    @Test
    fun genreUnionMergesCaseAndSpacesSortsAlphabeticallyAndPreservesCatalogSpelling() {
        val a1 = addon(
            id = "a1",
            name = "Alpha",
            priority = 0,
            catalogs = listOf(
                CatalogDefinition(
                    type = "movie",
                    id = "m1",
                    extra = listOf(
                        CatalogExtra(name = "genre", options = listOf("  sci-fi ", "Action", "Drama")),
                        CatalogExtra(name = "language", options = listOf("English", "Arabic"))
                    )
                )
            )
        )
        val a2 = addon(
            id = "a2",
            name = "Beta",
            priority = 1,
            catalogs = listOf(
                CatalogDefinition(
                    type = "movie",
                    id = "m2",
                    extra = listOf(CatalogExtra(name = "genre", options = listOf("SCI-FI", "Comedy", "drama ")))
                )
            )
        )
        val a3 = addon(
            id = "a3",
            name = "Gamma",
            priority = 2,
            catalogs = listOf(
                CatalogDefinition(
                    type = "movie",
                    id = "m3",
                    extra = listOf(CatalogExtra(name = "year", isRequired = true, options = listOf("2025", "2024")))
                )
            )
        )

        val grouped = DiscoverPolicy.buildCatalogsByType(listOf(a1, a2, a3))
        val union = DiscoverPolicy.availableGenresForChoice(grouped, "movie", selectedAddonKey = null)
        // Merged case/whitespace-insensitively and sorted alphabetically
        assertEquals(listOf("Action", "Comedy", "Drama", "sci-fi"), union)

        assertEquals(listOf("en", "ar"), DiscoverPolicy.availableLanguagesForChoice(grouped, "movie", null))
        assertEquals(
            listOf("en", "ar"),
            DiscoverPolicy.availableLanguagesForChoice(grouped, "movie", selectedAddonKey = DiscoverPolicy.addonKey(a1))
        )

        // With genre "sci-fi" selected: only a1 and a2 are queried (a3 has no genres), each with its OWN spelling!
        val selSciFi = DiscoverSelection(typeKey = "movie", selectedAddonKey = null, selectedGenre = "sci-fi")
        val active = DiscoverPolicy.activeCatalogsForSelection(grouped, selSciFi)
        assertEquals(listOf("m1", "m2"), active.map { it.catalog.id })
        assertEquals("  sci-fi ", DiscoverPolicy.resolveGenreParamForCatalog(active[0], selSciFi))
        assertEquals("SCI-FI", DiscoverPolicy.resolveGenreParamForCatalog(active[1], selSciFi))

        // Catalog with a required extra (a3: year) uses its first option automatically
        val selAll = DiscoverSelection(typeKey = "movie")
        val entry3 = grouped["movie"]!!.first { it.catalog.id == "m3" }
        assertEquals(mapOf("year" to "2025"), DiscoverPolicy.buildExtraParamsForCatalog(entry3, selAll))
    }

    @Test
    fun animeRulesSkipGenreBackedCatalogsWhenAnotherGenreSelectedAndExcludeAnimeFromGenreList() {
        val a1 = addon(
            id = "a1",
            name = "One",
            catalogs = listOf(
                CatalogDefinition(
                    type = "anime",
                    id = "an_main",
                    extra = listOf(CatalogExtra(name = "genre", options = listOf("Anime", "Shonen", "Mecha")))
                )
            )
        )
        val a2 = addon(
            id = "a2",
            name = "Two",
            catalogs = listOf(
                CatalogDefinition(
                    type = "series",
                    id = "pop_series",
                    extra = listOf(CatalogExtra(name = "genre", options = listOf("Drama", "Anime", "Shonen")))
                )
            )
        )
        val a3 = addon(
            id = "a3",
            name = "Three",
            catalogs = listOf(
                CatalogDefinition(
                    type = "movie",
                    id = "anime_movies",
                    name = "Anime Movies",
                    extra = listOf(CatalogExtra(name = "genre", options = listOf("Mecha", "Fantasy")))
                )
            )
        )

        val grouped = DiscoverPolicy.buildCatalogsByType(listOf(a1, a2, a3))
        val animeCatalogs = grouped[DiscoverPolicy.TYPE_ANIME].orEmpty()
        assertEquals(listOf("an_main", "anime_movies", "pop_series"), animeCatalogs.map { it.catalog.id })
        assertEquals("anime", animeCatalogs[0].rawType)
        assertEquals("movie", animeCatalogs[1].rawType)
        assertEquals("series", animeCatalogs[2].rawType)
        assertEquals("Anime", animeCatalogs[2].presetGenre)

        // Anime genre list excludes "Anime" and ignores presetGenre-backed catalog's other genres ("Drama")
        val animeGenres = DiscoverPolicy.availableGenresForChoice(grouped, DiscoverPolicy.TYPE_ANIME, null)
        assertEquals(listOf("Fantasy", "Mecha", "Shonen"), animeGenres)

        // When Genre = All in Anime: all 3 catalogs are used, and pop_series sends genre="Anime"
        val selAll = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_ANIME)
        val activeAll = DiscoverPolicy.activeCatalogsForSelection(grouped, selAll)
        assertEquals(3, activeAll.size)
        assertEquals("Anime", DiscoverPolicy.resolveGenreParamForCatalog(activeAll[2], selAll))

        // When Genre = "Shonen" in Anime: pop_series (presetGenre) is SKIPPED, only an_main is used!
        val selShonen = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_ANIME, selectedGenre = "Shonen")
        val activeShonen = DiscoverPolicy.activeCatalogsForSelection(grouped, selShonen)
        assertEquals(listOf("an_main"), activeShonen.map { it.catalog.id })
    }

    @Test
    fun genreKeptOrResetOnChangeOldSavedChoiceLoadsAndRemovedAddonReturnsToAll() {
        val a1 = addon(
            id = "a1",
            name = "Alpha",
            priority = 0,
            catalogs = listOf(
                CatalogDefinition(type = "movie", id = "m1", extra = listOf(CatalogExtra("genre", options = listOf("Action", "Drama")))),
                CatalogDefinition(type = "series", id = "s1", extra = listOf(CatalogExtra("genre", options = listOf("Drama", "Crime"))))
            )
        )
        val a2 = addon(
            id = "a2",
            name = "Beta",
            priority = 1,
            catalogs = listOf(
                CatalogDefinition(type = "movie", id = "m2", extra = listOf(CatalogExtra("genre", options = listOf("Comedy", "Drama"))))
            )
        )
        val grouped = DiscoverPolicy.buildCatalogsByType(listOf(a1, a2))

        // Type change keeps Drama, resets Action
        val start = DiscoverSelection(typeKey = "movie", selectedAddonKey = null, selectedGenre = "Drama")
        val toSeries = DiscoverPolicy.onTypeChanged(grouped, start, "series")
        assertEquals("Drama", toSeries.selectedGenre)

        val withCrime = toSeries.copy(selectedGenre = "Crime")
        val backToMovies = DiscoverPolicy.onTypeChanged(grouped, withCrime, "movie")
        assertNull(backToMovies.selectedGenre)

        // Addon change: Action exists in a1, not in a2 -> resets to All
        val onA1Action = DiscoverSelection(typeKey = "movie", selectedAddonKey = DiscoverPolicy.addonKey(a1), selectedGenre = "Action")
        val onA2 = DiscoverPolicy.onAddonChanged(grouped, onA1Action, DiscoverPolicy.addonKey(a2))
        assertEquals(DiscoverPolicy.addonKey(a2), onA2.selectedAddonKey)
        assertNull(onA2.selectedGenre)

        // Old Step 1 saved choice JSON (has catalogKey, no addonKey) loads cleanly -> keeps type & genre, sets Addons to All
        val json = Json { ignoreUnknownKeys = true }
        val legacyJson = """{"typeKey":"movie","catalogKey":"a1_movie_m1","genre":"Action","otherExtras":{"year":"2025"}}"""
        val decodedLegacy = json.decodeFromString<SavedDiscoverChoice>(legacyJson)
        val migrated = DiscoverPolicy.resolveInitialSelection(grouped, decodedLegacy)!!
        assertEquals("movie", migrated.typeKey)
        assertNull(migrated.selectedAddonKey)
        assertEquals("Action", migrated.selectedGenre)

        // Removed or disabled addon in saved choice -> returns Addons to All
        val removedAddonSaved = SavedDiscoverChoice(typeKey = "movie", addonKey = "https://gone.example.com/manifest.json", genre = "Drama")
        val recovered = DiscoverPolicy.resolveInitialSelection(grouped, removedAddonSaved)!!
        assertNull(recovered.selectedAddonKey)
        assertEquals("Drama", recovered.selectedGenre)
    }

    @Test
    fun multiAddonPagingHandlesTurnOrderBatchLimitDeduplicationSeparateSkipSlowAndFailingAddons() = runBlocking {
        // 3 addons with 6 catalogs total (2 per addon): tests turn order, batching <= 4, separate skip, dedup
        val a1 = addon("a1", "Alpha", priority = 0, catalogs = listOf(
            CatalogDefinition("movie", "c1", extra = listOf(CatalogExtra("skip"))),
            CatalogDefinition("movie", "c2", extra = emptyList()) // no skip -> read once!
        ))
        val a2 = addon("a2", "Beta", priority = 1, catalogs = listOf(
            CatalogDefinition("movie", "c3", extra = listOf(CatalogExtra("skip"))),
            CatalogDefinition("movie", "c4", extra = listOf(CatalogExtra("skip")))
        ))
        val a3 = addon("a3", "Gamma", priority = 2, catalogs = listOf(
            CatalogDefinition("movie", "c5", extra = listOf(CatalogExtra("skip"))),
            CatalogDefinition("movie", "c6", extra = listOf(CatalogExtra("skip")))
        ))
        val grouped = DiscoverPolicy.buildCatalogsByType(listOf(a1, a2, a3))
        val entries = grouped["movie"]!!
        assertEquals(6, entries.size)
        val sel = DiscoverSelection(typeKey = "movie")

        // 1) Batching <= 4 on first screen + max concurrency <= 4 + turn order + dedup + separate skip
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val inFlight = AtomicInteger(0)
            val maxInFlight = AtomicInteger(0)
            val calls = CopyOnWriteArrayList<Pair<String, Int?>>()
            val ctrl = DiscoverPagingController(
                scope = scope1,
                turnChunkSize = 2,
                pageDisplayTarget = 12,
                fetcher = { entry, _, skip ->
                    val cur = inFlight.incrementAndGet()
                    maxInFlight.accumulateAndGet(cur, ::maxOf)
                    calls.add(entry.catalog.id to skip)
                    try {
                        delay(15L)
                        val cid = entry.catalog.id
                        val base = skip ?: 0
                        if (base >= 6) {
                            CatalogFetchResult.Success(emptyList(), rawCount = 0)
                        } else {
                            // Include a cross-catalog duplicate "shared_dup" on every catalog
                            val list = listOf(
                                item("shared_dup"),
                                item("${cid}_${base + 1}"),
                                item("${cid}_${base + 2}"),
                                item("${cid}_${base + 3}"),
                                item("${cid}_${base + 4}")
                            )
                            CatalogFetchResult.Success(list, rawCount = 5)
                        }
                    } finally {
                        inFlight.decrementAndGet()
                    }
                }
            )
            ctrl.loadChoice(entries, sel, hideUnreleased = false)
            while (ctrl.state.value.isLoadingFirstPage || ctrl.state.value.items.isEmpty()) {
                delay(10L)
            }
            delay(80L)
            // First screen must request at most 4 of the 6 catalogs!
            assertEquals("First screen must batch at most 4 catalogs", 4, calls.size)
            assertTrue("Concurrency must never exceed 4, was ${maxInFlight.get()}", maxInFlight.get() <= 4)
            // Duplicate "shared_dup" must appear exactly ONCE across all catalogs
            assertEquals(1, ctrl.state.value.items.count { it.id == "shared_dup" })
            // Items from multiple catalogs interleaved (not all from c1)
            val distinctCatalogPrefixes = ctrl.state.value.items.map { it.id.substringBefore('_') }.toSet()
            assertTrue("First screen must mix multiple catalogs, got $distinctCatalogPrefixes", distinctCatalogPrefixes.size >= 3)

            // Scrolling loads next wave: remaining 2 never-fetched catalogs (c5, c6) + next page of skip catalogs
            ctrl.loadNextPage()
            delay(100L)
            // c2 had NO skip extra -> must NEVER be requested a second time
            assertEquals("Catalog without skip must be read only once", 1, calls.count { it.first == "c2" })
            // c5 and c6 must now be fetched
            assertTrue(calls.any { it.first == "c5" })
            assertTrue(calls.any { it.first == "c6" })
            // Separate skip per catalog: c1's second request (when triggered) uses rawSkip=5
            ctrl.loadNextPage()
            delay(100L)
            assertTrue(calls.any { it.first == "c1" && it.second == 5 })
        } finally {
            scope1.cancel()
        }

        // 2) One slow addon does NOT block fast addons, and appending never moves existing titles
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val slowGate = CompletableDeferred<Unit>()
            val three = listOf(entries[0], entries[2], entries[4]) // c1 (fast), c3 (slow), c5 (fast)
            val ctrl = DiscoverPagingController(
                scope = scope2,
                turnChunkSize = 2,
                pageDisplayTarget = 12,
                fetcher = { entry, _, _ ->
                    if (entry.catalog.id == "c3") {
                        slowGate.await()
                    }
                    CatalogFetchResult.Success(
                        listOf(item("${entry.catalog.id}_1"), item("${entry.catalog.id}_2")),
                        rawCount = 2
                    )
                }
            )
            ctrl.loadChoice(three, sel, hideUnreleased = false)
            delay(60L)
            val earlyIds = ctrl.state.value.items.map { it.id }
            assertTrue("Fast addons must appear before slow addon finishes", earlyIds.contains("c1_1") && earlyIds.contains("c5_1"))
            assertFalse(earlyIds.contains("c3_1"))

            // Release slow addon -> its items are appended WITHOUT moving earlyIds
            slowGate.complete(Unit)
            delay(60L)
            val finalIds = ctrl.state.value.items.map { it.id }
            assertEquals("Existing items must never move when slow addon finishes", earlyIds, finalIds.take(earlyIds.size))
            assertTrue(finalIds.contains("c3_1"))
        } finally {
            scope2.cancel()
        }

        // 3) One failing addon: shows the rest with NO error page
        val scope3 = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val three = listOf(entries[0], entries[2], entries[4])
            val ctrl = DiscoverPagingController(
                scope = scope3,
                fetcher = { entry, _, _ ->
                    if (entry.catalog.id == "c3") CatalogFetchResult.Failure("503")
                    else CatalogFetchResult.Success(listOf(item("${entry.catalog.id}_1")), rawCount = 1)
                }
            )
            ctrl.loadChoice(three, sel, hideUnreleased = false)
            assertFalse("Partial failure must not show error page", ctrl.state.value.firstPageError)
            assertEquals(setOf("c1_1", "c5_1"), ctrl.state.value.items.map { it.id }.toSet())
        } finally {
            scope3.cancel()
        }

        // 4) All failing -> shows error; Retry requests ONLY failed catalogs and recovers
        val scope4 = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val three = listOf(entries[0], entries[2], entries[4])
            var shouldFail = true
            val requested = mutableListOf<String>()
            val ctrl = DiscoverPagingController(
                scope = scope4,
                fetcher = { entry, _, _ ->
                    requested += entry.catalog.id
                    if (shouldFail) CatalogFetchResult.Failure("offline")
                    else CatalogFetchResult.Success(listOf(item("${entry.catalog.id}_ok")), rawCount = 1)
                }
            )
            ctrl.loadChoice(three, sel, hideUnreleased = false)
            assertTrue("All failing must show firstPageError", ctrl.state.value.firstPageError)
            assertTrue(ctrl.state.value.items.isEmpty())

            shouldFail = false
            requested.clear()
            ctrl.retry()
            assertFalse(ctrl.state.value.firstPageError)
            assertEquals(setOf("c1", "c3", "c5"), requested.toSet())
            assertEquals(3, ctrl.state.value.items.size)
        } finally {
            scope4.cancel()
        }
    }

    @Test
    fun fetchCatalogResultDistinguishesHttpFailureFromEmptyListAndPreservesRawType() = runBlocking {
        val json = Json { ignoreUnknownKeys = true }
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val path = chain.request().url.encodedPath
                when {
                    path.contains("fail_cat") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body("".toResponseBody(null))
                        .build()
                    path.contains("empty_cat") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"metas":[]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            """{"metas":[
                                {"id":"an1","type":"anime","name":"Show A"},
                                {"id":"an1","type":"anime","name":"Show A Dup"},
                                {"id":"an2","type":"anime","name":"Show B"}
                            ]}""".toResponseBody("application/json".toMediaType())
                        )
                        .build()
                }
            })
            .build()

        val stremio = StremioAddonClient(client, json)
        val a = addon("a1", "Example", catalogs = emptyList())

        val failed = stremio.fetchCatalogResult(a, "movie", "fail_cat")
        assertTrue(failed is CatalogFetchResult.Failure)

        val empty = stremio.fetchCatalogResult(a, "movie", "empty_cat")
        assertTrue(empty is CatalogFetchResult.Success)
        assertEquals(0, (empty as CatalogFetchResult.Success).rawCount)
        assertTrue(empty.items.isEmpty())

        val animeRes = stremio.fetchCatalogResult(a, "anime", "anime_cat") as CatalogFetchResult.Success
        assertEquals(3, animeRes.rawCount)
        assertEquals(2, animeRes.items.size)
        assertEquals("anime", animeRes.items.first().rawType)
        assertEquals("anime", animeRes.items.first().effectiveStremioType)
        assertNotNull(animeRes.items.first().id)
    }

    @Test
    fun pagingContinuesPastFourFailingCatalogsToWorkingAddon() = runBlocking {
        val failingAddon = addon(
            id = "fail", name = "Failing", priority = 0,
            catalogs = (1..5).map { CatalogDefinition("movie", "f$it", "Fail $it") }
        )
        val workingAddon = addon(
            id = "ok", name = "Working", priority = 1,
            catalogs = listOf(CatalogDefinition("movie", "w1", "Working 1"))
        )
        val map = DiscoverPolicy.buildCatalogsByType(listOf(failingAddon, workingAddon))
        val sel = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_MOVIES)
        val active = DiscoverPolicy.activeCatalogsForSelection(map, sel)
        val requested = mutableListOf<String>()

        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val ctrl = DiscoverPagingController(
                scope = scope,
                fastFillGraceMs = 0L,
                fetcher = { entry, _, _ ->
                    requested += entry.catalog.id
                    if (entry.catalog.id.startsWith("f")) {
                        CatalogFetchResult.Failure("HTTP 500")
                    } else {
                        CatalogFetchResult.Success(listOf(item("ok1"), item("ok2")), rawCount = 2)
                    }
                }
            )
            ctrl.loadChoice(active, sel, hideUnreleased = false)
            assertEquals(listOf("ok1", "ok2"), ctrl.state.value.items.map { it.id })
            assertFalse("Must not show firstPageError when working addon answered", ctrl.state.value.firstPageError)
            assertTrue("Working catalog must be queried after failing batch", "w1" in requested)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun pagingContinuesPastFourEmptyCatalogsToWorkingAddon() = runBlocking {
        val emptyAddon = addon(
            id = "empty", name = "Empty", priority = 0,
            catalogs = (1..4).map { CatalogDefinition("movie", "e$it", "Empty $it") }
        )
        val workingAddon = addon(
            id = "ok", name = "Working", priority = 1,
            catalogs = listOf(CatalogDefinition("movie", "w1", "Working 1"))
        )
        val map = DiscoverPolicy.buildCatalogsByType(listOf(emptyAddon, workingAddon))
        val sel = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_MOVIES)
        val active = DiscoverPolicy.activeCatalogsForSelection(map, sel)

        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val ctrl = DiscoverPagingController(
                scope = scope,
                fastFillGraceMs = 0L,
                fetcher = { entry, _, _ ->
                    if (entry.catalog.id.startsWith("e")) {
                        CatalogFetchResult.Success(emptyList(), rawCount = 0)
                    } else {
                        CatalogFetchResult.Success(listOf(item("ok1"), item("ok2")), rawCount = 2)
                    }
                }
            )
            ctrl.loadChoice(active, sel, hideUnreleased = false)
            assertEquals(listOf("ok1", "ok2"), ctrl.state.value.items.map { it.id })
            assertFalse(ctrl.state.value.firstPageError)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun activeCatalogsSignatureDetectsAddonChangesWithSameSelection() {
        val a1 = addon("a1", "Alpha", priority = 0, catalogs = listOf(CatalogDefinition("movie", "c1", "Top")))
        val a2 = addon("a2", "Beta", priority = 1, catalogs = listOf(CatalogDefinition("movie", "c2", "New")))
        val sel = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_MOVIES)

        val sigBefore = DiscoverPolicy.activeCatalogsSignature(
            DiscoverPolicy.activeCatalogsForSelection(DiscoverPolicy.buildCatalogsByType(listOf(a1, a2)), sel)
        )
        val sigSame = DiscoverPolicy.activeCatalogsSignature(
            DiscoverPolicy.activeCatalogsForSelection(DiscoverPolicy.buildCatalogsByType(listOf(a1, a2)), sel)
        )
        assertEquals("Unchanged addons must keep identical signature", sigBefore, sigSame)

        val sigDisabled = DiscoverPolicy.activeCatalogsSignature(
            DiscoverPolicy.activeCatalogsForSelection(DiscoverPolicy.buildCatalogsByType(listOf(a1, a2.copy(enabled = false))), sel)
        )
        assertTrue("Disabling an addon must change signature", sigDisabled != sigBefore)

        val sigReordered = DiscoverPolicy.activeCatalogsSignature(
            DiscoverPolicy.activeCatalogsForSelection(
                DiscoverPolicy.buildCatalogsByType(listOf(a1.copy(priority = 1), a2.copy(priority = 0))),
                sel
            )
        )
        assertTrue("Reordering addons must change signature", sigReordered != sigBefore)
    }

    @Test
    fun languageChoiceExcludesCatalogsWithoutLanguageAndFiltersGenres() {
        val mixed = addon(
            id = "mix", name = "Mixed",
            catalogs = listOf(
                CatalogDefinition(
                    "movie", "with_lang", "Localized",
                    extra = listOf(
                        CatalogExtra("genre", options = listOf("Drama", "Sci-Fi")),
                        CatalogExtra("language", options = listOf("Arabic", "English"))
                    )
                ),
                CatalogDefinition(
                    "movie", "no_lang", "Global",
                    extra = listOf(
                        CatalogExtra("genre", options = listOf("Horror", "Drama"))
                    )
                )
            )
        )
        val map = DiscoverPolicy.buildCatalogsByType(listOf(mixed))
        val key = DiscoverPolicy.addonKey(mixed)

        // Without language: both catalogs active, all 3 genres offered
        val allSel = DiscoverSelection(DiscoverPolicy.TYPE_MOVIES, selectedAddonKey = key)
        assertEquals(listOf("with_lang", "no_lang"), DiscoverPolicy.activeCatalogsForSelection(map, allSel).map { it.catalog.id })
        assertEquals(listOf("Drama", "Horror", "Sci-Fi"), DiscoverPolicy.availableGenresForChoice(map, DiscoverPolicy.TYPE_MOVIES, key, null))

        // With language selected: ONLY `with_lang` is active, and "Horror" (only on `no_lang`) is excluded
        val langSel = DiscoverSelection(DiscoverPolicy.TYPE_MOVIES, selectedAddonKey = key, selectedLanguage = "Arabic")
        assertEquals(listOf("with_lang"), DiscoverPolicy.activeCatalogsForSelection(map, langSel).map { it.catalog.id })
        assertEquals(listOf("Drama", "Sci-Fi"), DiscoverPolicy.availableGenresForChoice(map, DiscoverPolicy.TYPE_MOVIES, key, "Arabic"))

        // Switching language when previously selected genre is unavailable resets genre to null
        val prevHorror = DiscoverSelection(DiscoverPolicy.TYPE_MOVIES, selectedAddonKey = key, selectedGenre = "Horror")
        val afterLang = DiscoverPolicy.onLanguageChanged(map, prevHorror, "Arabic")
        assertEquals("ar", afterLang.selectedLanguage)
        assertEquals(null, afterLang.selectedGenre)
    }

    @Test
    fun crossCatalogDuplicatesAdvanceUpToThreePagesWhileOwnRepeatStops() = runBlocking {
        val a = addon(
            id = "a", name = "A",
            catalogs = listOf(
                CatalogDefinition("movie", "c1", "C1", extra = listOf(CatalogExtra("skip"))),
                CatalogDefinition("movie", "c2", "C2", extra = listOf(CatalogExtra("skip"))),
                CatalogDefinition("movie", "c3", "C3", extra = listOf(CatalogExtra("skip")))
            )
        )
        val map = DiscoverPolicy.buildCatalogsByType(listOf(a))
        val sel = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_MOVIES)
        val active = DiscoverPolicy.activeCatalogsForSelection(map, sel)
        val c2Skips = mutableListOf<Int?>()
        val c3Skips = mutableListOf<Int?>()

        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val ctrl = DiscoverPagingController(
                scope = scope,
                maxConcurrentRequests = 1, // deterministic order: c1 first, then c2, then c3
                fastFillGraceMs = 0L,
                fetcher = { entry, _, skip ->
                    when (entry.catalog.id) {
                        "c1" -> {
                            if (skip == null) {
                                CatalogFetchResult.Success(listOf(item("shared1"), item("shared2"), item("shared3")), rawCount = 3)
                            } else {
                                CatalogFetchResult.Success(emptyList(), rawCount = 0)
                            }
                        }
                        "c2" -> {
                            // Cross-catalog duplicates on page 1 (skip=null) and page 2 (skip=2),
                            // then a fresh title on page 3 (skip=3) -> must advance and find "c2_fresh"
                            c2Skips += skip
                            when (skip) {
                                null -> CatalogFetchResult.Success(listOf(item("shared1"), item("shared2")), rawCount = 2)
                                2 -> CatalogFetchResult.Success(listOf(item("shared3")), rawCount = 1)
                                else -> CatalogFetchResult.Success(listOf(item("c2_fresh")), rawCount = 1)
                            }
                        }
                        else -> {
                            // Self-repeats count toward the same three-page limit.
                            c3Skips += skip
                            CatalogFetchResult.Success(listOf(item("c3_only")), rawCount = 1)
                        }
                    }
                }
            )
            ctrl.loadChoice(active, sel, hideUnreleased = false)
            assertTrue("c2 must advance past cross-catalog duplicate pages", "c2_fresh" in ctrl.state.value.items.map { it.id })
            assertEquals(listOf(null, 2, 3), c2Skips)

            ctrl.loadNextPage()
            assertEquals(listOf(null, 1, 2, 3), c3Skips)
            val c3CountAfterFirstNext = c3Skips.size
            ctrl.loadNextPage()
            assertEquals("c3 must stop after repeating its own previous page", c3CountAfterFirstNext, c3Skips.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun fastCatalogFillsFirstScreenWithoutWaitingForSlowCatalogAppendOnly() = runBlocking {
        val a = addon(
            id = "a", name = "A",
            catalogs = listOf(
                CatalogDefinition("movie", "fast", "Fast"),
                CatalogDefinition("movie", "slow", "Slow")
            )
        )
        val map = DiscoverPolicy.buildCatalogsByType(listOf(a))
        val sel = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_MOVIES)
        val active = DiscoverPolicy.activeCatalogsForSelection(map, sel)
        val slowGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val ctrl = DiscoverPagingController(
                scope = scope,
                pageDisplayTarget = 12,
                turnChunkSize = 4,
                fastFillGraceMs = 40L,
                fetcher = { entry, _, _ ->
                    if (entry.catalog.id == "fast") {
                        CatalogFetchResult.Success((1..15).map { item("f$it") }, rawCount = 15)
                    } else {
                        slowGate.await()
                        CatalogFetchResult.Success((1..6).map { item("s$it") }, rawCount = 6)
                    }
                }
            )
            ctrl.loadChoice(active, sel, hideUnreleased = false)

            // Wait briefly (> fastFillGraceMs) while `slow` is still blocked on slowGate
            val deadline = System.currentTimeMillis() + 1_500L
            while (ctrl.state.value.items.size < 12 && System.currentTimeMillis() < deadline) {
                kotlinx.coroutines.delay(15L)
            }
            val snapshotBeforeSlow = ctrl.state.value.items.map { it.id }
            assertEquals(
                "Fast catalog must fill first screen (12 items) without waiting for slow catalog",
                12,
                snapshotBeforeSlow.size
            )

            // Now let slow catalog finish and verify existing items did not move
            slowGate.complete(Unit)
            val endDeadline = System.currentTimeMillis() + 1_500L
            while (ctrl.state.value.isLoadingFirstPage && System.currentTimeMillis() < endDeadline) {
                kotlinx.coroutines.delay(15L)
            }
            assertEquals(
                "Existing items must stay in exact same positions when slow catalog finishes",
                snapshotBeforeSlow,
                ctrl.state.value.items.take(snapshotBeforeSlow.size).map { it.id }
            )
        } finally {
            slowGate.complete(Unit)
            scope.cancel()
        }
    }

    @Test
    fun episodeLookupUsesItemTypeForBothResources() = runBlocking {
        val paths = CopyOnWriteArrayList<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            paths += chain.request().url.encodedPath
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"streams":[],"subtitles":[]}""".toResponseBody()).build()
        }.build()
        val client = StremioAddonClient(http, Json { ignoreUnknownKeys = true })
        val base = addon("a", "A", catalogs = emptyList())
        val source = base.copy(manifest = base.manifest.copy(
            types = listOf("anime", "movie", "series"),
            resources = listOf(ResourceDescriptor("stream"), ResourceDescriptor("subtitles"))
        ))
        suspend fun check(type: MediaType, raw: String?, expected: String) {
            paths.clear()
            QuernRepository.loadPlaybackSources(
                MediaDetail(item("fixture", type, raw)), "e3", { _, _ -> emptyList() },
                { kind, id, key -> client.fetchStreams(source, kind, id, key) },
                { kind, id, key -> client.fetchSubtitles(source, kind, id, key) }
            )
            assertEquals(listOf("/stream/$expected/e3.json", "/subtitles/$expected/e3.json"), paths.sorted())
        }
        check(MediaType.SERIES, null, "series")
        check(MediaType.MOVIE, null, "movie")
        check(MediaType.OTHER, "anime", "anime")
    }

    private val movies = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_MOVIES)

    private fun catalogs(count: Int, paged: Boolean) = DiscoverPolicy.activeCatalogsForSelection(
        DiscoverPolicy.buildCatalogsByType(listOf(addon("a", "A", catalogs = (1..count).map {
            CatalogDefinition("movie", "c$it", "C$it", extra = if (paged) listOf(CatalogExtra("skip")) else emptyList())
        }))), movies
    )

    // A single virtual delay for the slow response. No wall-clock sleep or test dependency.
    @OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
    internal class VirtualClock : kotlinx.coroutines.CoroutineDispatcher(), kotlinx.coroutines.Delay {
        private val events = sortedMapOf<Long, MutableList<Runnable>>()
        private var now = 0L
        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) = block.run()
        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: kotlinx.coroutines.CancellableContinuation<Unit>) {
            events.getOrPut(now + timeMillis) { mutableListOf() }.add(Runnable {
                if (continuation.isActive) continuation.resume(Unit)
            })
        }
        fun advanceTo(end: Long) {
            while (events.isNotEmpty() && events.firstKey() <= end) {
                now = events.firstKey()
                events.remove(now)!!.forEach { it.run() }
            }
            now = end
        }
    }

    @Test
    fun nextPageDuringSlowFirstWaveRunsOnceAfterCompletion() {
        val clock = VirtualClock()
        val scope = CoroutineScope(clock)
        val requests = mutableListOf<String>()
        try {
            val ctrl = DiscoverPagingController(scope, fetcher = { entry, _, _ ->
                requests += entry.catalog.id
                val ids = when (entry.catalog.id) {
                    "c1" -> listOf("a", "b", "c")
                    "c2" -> { delay(12_000); emptyList() }
                    "c5", "c6" -> listOf(entry.catalog.id)
                    else -> emptyList()
                }
                CatalogFetchResult.Success(ids.map { item(it) }, ids.size)
            }, fastFillGraceMs = 0, perRequestTimeoutMs = 20_000)
            ctrl.loadChoice(catalogs(6, false), movies, false)
            assertEquals(3, ctrl.state.value.items.size)
            repeat(3) { ctrl.loadNextPage() }
            clock.advanceTo(11_999)
            assertEquals(4, requests.size)
            clock.advanceTo(12_000)
            assertEquals(listOf("a", "b", "c", "c5", "c6"), ctrl.state.value.items.map { it.id })
            assertEquals(6, requests.size)
        } finally { scope.cancel() }
    }

    @Test
    fun scrollAndRetryEachCoalescePendingRequests() {
        for (retry in listOf(false, true)) {
            val scope = CoroutineScope(Dispatchers.Unconfined)
            val gate = CompletableDeferred<Unit>()
            var calls = 0
            try {
                val ctrl = DiscoverPagingController(scope, fetcher = { _, _, _ ->
                    when (++calls) {
                        1 -> if (retry) CatalogFetchResult.Failure("fixture")
                             else CatalogFetchResult.Success(listOf(item("first")), 1)
                        2 -> {
                            gate.await()
                            CatalogFetchResult.Success(listOf(item("second")), 1)
                        }
                        else -> CatalogFetchResult.Success(listOf(item("page$calls")), 1)
                    }
                }, fastFillGraceMs = 0)
                ctrl.loadChoice(catalogs(1, true), movies, false)
                if (retry) ctrl.retry() else ctrl.loadNextPage()
                repeat(3) { ctrl.loadNextPage() }
                assertEquals(2, calls)
                gate.complete(Unit)
                assertEquals(3, calls)
                assertEquals("page3", ctrl.state.value.items.last().id)
            } finally { scope.cancel() }
        }
    }

    private fun checkEmptyPages(sibling: Boolean, mixed: Boolean) {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        var calls = 0
        try {
            val ctrl = DiscoverPagingController(scope, fetcher = { entry, _, skip ->
                when {
                    entry.catalog.id == "c1" && sibling ->
                        if (skip == null) CatalogFetchResult.Success(listOf(item("visible")), 1)
                        else CatalogFetchResult.Success(emptyList(), 0)
                    ++calls > 6 -> CatalogFetchResult.Failure("guard")
                    mixed && calls == 2 -> CatalogFetchResult.Success(listOf(item("visible")), 1)
                    else -> CatalogFetchResult.Success(listOf(item("future$calls", year = "2099")), 1)
                }
            }, fastFillGraceMs = 0, maxConcurrentRequests = 1)
            ctrl.loadChoice(catalogs(if (sibling) 2 else 1, true), movies, true)
            if (sibling) ctrl.loadNextPage()
            assertEquals(3, calls)
            assertEquals(if (sibling) listOf("visible") else emptyList(), ctrl.state.value.items.map { it.id })
            assertTrue(ctrl.state.value.endReached)
            assertFalse(ctrl.state.value.firstPageError)
        } finally { scope.cancel() }
    }

    @Test fun endlessFuturePagesStopAtThree() = checkEmptyPages(false, false)
    @Test fun futurePagesDoNotBlockAnotherCatalog() = checkEmptyPages(true, false)
    @Test fun filteredAndDuplicatePagesShareOneLimit() = checkEmptyPages(true, true)

    @Test
    fun noAddonsWithTmdbKeyReturnsEmptyCatalogMap() {
        val map = DiscoverPolicy.buildCatalogsByType(emptyList(), tmdbAvailable = true)
        assertTrue("No addons must return empty map even when TMDB key exists", map.isEmpty())
    }

    @Test
    fun disabledAddonWithTmdbKeyCountsAsNone() {
        val disabled = addon(
            id = "a1",
            name = "Disabled",
            enabled = false,
            catalogs = listOf(CatalogDefinition("movie", "top", "Top"))
        )
        val map = DiscoverPolicy.buildCatalogsByType(listOf(disabled), tmdbAvailable = true)
        assertTrue("Disabled addon must count as none even when TMDB key exists", map.isEmpty())
    }

    @Test
    fun movieOnlyAddonWithTmdbKeyKeepsAnimeTypeUntilLanguageChosen() {
        val movieOnly = addon(
            id = "m1",
            name = "MoviesOnly",
            catalogs = listOf(CatalogDefinition("movie", "top", "Top Movies"))
        )
        val map = DiscoverPolicy.buildCatalogsByType(listOf(movieOnly), tmdbAvailable = true)
        assertTrue(DiscoverPolicy.TYPE_MOVIES in map)
        assertTrue(DiscoverPolicy.TYPE_SERIES in map)
        assertTrue("Anime pill stays available when TMDB can fill it", DiscoverPolicy.TYPE_ANIME in map)

        val animeAllLang = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_ANIME, selectedLanguage = null)
        assertTrue(
            "No active catalogs for Anime when Language is All and addons have no Anime catalogs",
            DiscoverPolicy.activeCatalogsForSelection(map, animeAllLang).isEmpty()
        )
        assertTrue(
            "Empty card must prompt to choose a language",
            DiscoverPolicy.needsLanguageToLoad(map, animeAllLang)
        )

        val animeJapanese = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_ANIME, selectedLanguage = "ja")
        val activeJa = DiscoverPolicy.activeCatalogsForSelection(map, animeJapanese)
        assertEquals(2, activeJa.size)
        assertTrue("Both TMDB movie and series entries become active for Anime + ja", activeJa.all { it.isTmdb })
        assertEquals(setOf(DiscoverPolicy.TYPE_MOVIES, DiscoverPolicy.TYPE_SERIES), activeJa.map { it.rawType }.toSet())
        assertFalse(DiscoverPolicy.needsLanguageToLoad(map, animeJapanese))
    }
}
