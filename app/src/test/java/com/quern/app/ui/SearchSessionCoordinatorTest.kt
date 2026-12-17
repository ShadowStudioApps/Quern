package com.quern.app.ui

import com.quern.app.data.addons.CatalogFetchResult
import com.quern.app.data.addons.searchAddonCatalogsStreaming
import com.quern.app.data.servers.searchMediaServersStreaming
import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.CatalogDefinition
import com.quern.app.domain.model.CatalogExtra
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import com.quern.app.domain.model.MediaType
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchSessionCoordinatorTest {

    private val movieA = MediaItem(
        id = "movie_a_1",
        title = "Crimson Midnight",
        type = MediaType.MOVIE,
        ageRating = "R",
        genres = listOf("Thriller", "Crime")
    )

    private val seriesB = MediaItem(
        id = "series_b_2",
        title = "After Hours Club",
        type = MediaType.SERIES,
        ageRating = "TV-MA",
        genres = listOf("Comedy")
    )

    private val movieC = MediaItem(
        id = "movie_c_3",
        title = "Cloud Kingdom",
        type = MediaType.MOVIE,
        ageRating = "PG",
        genres = listOf("Animation", "Family")
    )

    @Test
    fun switchProfile_clearsDisplayedResultsAndRejectsInFlightRegularSearch(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(initialProfileId = "profile_a")

            coordinator.updateQuery("crimson")
            coordinator.performRegularSearch(
                scope = scope,
                isResetPending = false,
                fetchRemote = { listOf(movieA) },
                fetchLocalArabicMatches = { emptyList() }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.searchResults.value.isNotEmpty() }
            assertEquals(listOf("movie_a_1"), coordinator.searchResults.value.map { it.id })

            // Switch profile while results are displayed -> cleared immediately.
            assertTrue(coordinator.onProfileChanged(profileId = "profile_b"))
            assertTrue("Displayed results must be cleared on profile switch", coordinator.searchResults.value.isEmpty())
            assertEquals("", coordinator.searchQuery.value)
            assertNull(coordinator.personSearchTitle.value)
            assertFalse(coordinator.isSearching.value)

            // Switch back, start an in-flight search, and switch profile BEFORE it finishes.
            assertTrue(coordinator.onProfileChanged(profileId = "profile_a"))
            val started = CountDownLatch(1)
            val cancelledObserved = AtomicBoolean(false)
            val allowLateFinish = CompletableDeferred<Unit>()

            coordinator.updateQuery("after hours")
            coordinator.performRegularSearch(
                scope = scope,
                isResetPending = false,
                fetchRemote = {
                    started.countDown()
                    try {
                        delay(5_000L)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        cancelledObserved.set(true)
                        withContext(NonCancellable) {
                            allowLateFinish.await()
                        }
                    }
                    listOf(seriesB)
                },
                fetchLocalArabicMatches = { emptyList() }
            )

            assertTrue("In-flight search should start", started.await(2, TimeUnit.SECONDS))
            assertTrue(coordinator.isSearching.value)

            assertTrue(coordinator.onProfileChanged(profileId = "profile_b"))
            assertTrue(coordinator.searchResults.value.isEmpty())
            assertFalse(coordinator.isSearching.value)

            allowLateFinish.complete(Unit)
            delay(100L)
            assertTrue("In-flight search coroutine must be cancelled on profile switch", cancelledObserved.get())
            assertTrue("Late results from previous profile must never appear", coordinator.searchResults.value.isEmpty())
            assertNull(coordinator.personSearchTitle.value)
            assertFalse(coordinator.isSearching.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun switchProfile_clearsDisplayedActorResultsHeadingAndRejectsInFlightActorSearch(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")

            coordinator.openActorSearch(
                scope = scope,
                name = "Jordan Blake",
                personId = 42,
                isResetPending = false,
                fetchPerson = { _, _ -> "Jordan Blake" to listOf(movieA, seriesB, movieC) },
                fetchAddonFallback = { emptyList() }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.searchResults.value.isNotEmpty() }
            assertEquals("Jordan Blake", coordinator.personSearchTitle.value)
            assertEquals(listOf("movie_a_1", "series_b_2", "movie_c_3"), coordinator.searchResults.value.map { it.id })

            assertTrue(coordinator.onProfileChanged(profileId = "other"))
            assertNull("Actor heading must be cleared on profile switch", coordinator.personSearchTitle.value)
            assertEquals("", coordinator.searchQuery.value)
            assertTrue("Actor results must be cleared on profile switch", coordinator.searchResults.value.isEmpty())
            assertFalse(coordinator.isSearching.value)

            assertTrue(coordinator.onProfileChanged(profileId = "main"))
            val actorStarted = CountDownLatch(1)
            val actorCancelled = AtomicBoolean(false)
            val releaseLateActor = CompletableDeferred<Unit>()

            coordinator.openActorSearch(
                scope = scope,
                name = "Jordan Blake",
                personId = 42,
                isResetPending = false,
                fetchPerson = { _, _ ->
                    actorStarted.countDown()
                    try {
                        delay(5_000L)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        actorCancelled.set(true)
                        withContext(NonCancellable) {
                            releaseLateActor.await()
                        }
                    }
                    "Jordan Blake (Resolved)" to listOf(movieA, seriesB)
                },
                fetchAddonFallback = { emptyList() }
            )

            assertTrue("In-flight actor search should start", actorStarted.await(2, TimeUnit.SECONDS))
            assertEquals("Jordan Blake", coordinator.personSearchTitle.value)

            assertTrue(coordinator.onProfileChanged(profileId = "other"))
            assertNull("Actor heading must be cleared immediately on profile switch", coordinator.personSearchTitle.value)
            assertTrue(coordinator.searchResults.value.isEmpty())
            assertFalse(coordinator.isSearching.value)

            releaseLateActor.complete(Unit)
            delay(100L)
            assertTrue("In-flight actor search must be cancelled", actorCancelled.get())
            assertNull("Late actor heading must be rejected", coordinator.personSearchTitle.value)
            assertTrue("Late actor results must never appear after profile switch", coordinator.searchResults.value.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun instantSearch_singleCharSparesAddonsWhenServersOrTmdbExist_andCancelsPreviousQuery(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")
            var addonCalls = 0
            var tmdbCalls = mutableListOf<String>()

            // 1 char with servers/TMDB available -> addons NOT queried.
            coordinator.updateQuery("d")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "d",
                isResetPending = false,
                immediate = false,
                debounceMs = 20L,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = { q ->
                    tmdbCalls.add(q)
                    SearchSourceResult.Success(listOf(movieA))
                },
                fetchAddons = {
                    addonCalls++
                    SearchSourceResult.Success(listOf(seriesB))
                }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.completedQuery.value == "d" }
            assertEquals(0, addonCalls)
            assertEquals(listOf("d"), tmdbCalls)
            assertEquals(listOf("movie_a_1"), coordinator.searchResults.value.map { it.id })

            // 2 chars -> addons ARE queried; previous results stay visible until new ones arrive.
            val gate = CompletableDeferred<Unit>()
            coordinator.updateQuery("du")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "du",
                isResetPending = false,
                immediate = false,
                debounceMs = 20L,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = {
                    gate.await()
                    SearchSourceResult.Success(listOf(movieC))
                },
                fetchAddons = {
                    addonCalls++
                    gate.await()
                    SearchSourceResult.Success(listOf(seriesB))
                }
            )
            // While in flight, old results stay visible and completedQuery is still "d" (never "No results" for "du").
            assertEquals(listOf("movie_a_1"), coordinator.searchResults.value.map { it.id })
            assertEquals("d", coordinator.completedQuery.value)

            // Superseded by "dun" before "du" finishes -> "du" is cancelled, never overwrites "dun".
            coordinator.updateQuery("dun")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "dun",
                isResetPending = false,
                immediate = false,
                debounceMs = 20L,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = { SearchSourceResult.Success(listOf(movieC)) },
                fetchAddons = {
                    addonCalls++
                    SearchSourceResult.Success(emptyList())
                }
            )
            gate.complete(Unit)
            awaitCondition { !coordinator.isSearching.value && coordinator.completedQuery.value == "dun" }
            assertEquals(listOf("movie_c_3"), coordinator.searchResults.value.map { it.id })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun instantSearch_singleCharQueriesAddonsWhenNoServersAndNoTmdb() {
        assertFalse(SearchSessionCoordinator.shouldQueryAddons("d", hasServersOrTmdb = true))
        assertTrue(SearchSessionCoordinator.shouldQueryAddons("du", hasServersOrTmdb = true))
        assertTrue(SearchSessionCoordinator.shouldQueryAddons("d", hasServersOrTmdb = false))
        assertFalse(SearchSessionCoordinator.shouldQueryAddons("", hasServersOrTmdb = false))
    }

    @Test
    fun queryCache_servesDeletedLetterImmediatelyAndClearsOnChange(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")
            var remoteCalls = 0

            coordinator.updateQuery("du")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "du",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = {
                    remoteCalls++
                    SearchSourceResult.Success(listOf(movieA))
                },
                fetchAddons = { SearchSourceResult.Skipped }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.completedQuery.value == "du" }
            assertEquals(1, remoteCalls)

            // Move to "dun"
            coordinator.updateQuery("dun")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "dun",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = {
                    remoteCalls++
                    SearchSourceResult.Success(listOf(movieC))
                },
                fetchAddons = { SearchSourceResult.Skipped }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.completedQuery.value == "dun" }
            assertEquals(2, remoteCalls)

            // Delete back to "du" -> served immediately from cache with 0 remote calls!
            coordinator.updateQuery("du")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "du",
                isResetPending = false,
                immediate = false,
                debounceMs = 250L,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = {
                    remoteCalls++
                    SearchSourceResult.Success(listOf(seriesB))
                },
                fetchAddons = { SearchSourceResult.Skipped }
            )
            assertFalse("Cache hit must finish synchronously", coordinator.isSearching.value)
            assertEquals("du", coordinator.completedQuery.value)
            assertEquals(listOf("movie_a_1"), coordinator.searchResults.value.map { it.id })
            assertEquals(2, remoteCalls)

            // Clearing cache forces a fresh remote call.
            coordinator.clearCache()
            coordinator.performStreamingSearch(
                scope = scope,
                query = "du",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = {
                    remoteCalls++
                    SearchSourceResult.Success(listOf(seriesB))
                },
                fetchAddons = { SearchSourceResult.Skipped }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.searchResults.value.firstOrNull()?.id == "series_b_2" }
            assertEquals(3, remoteCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun ranking_prefixThenWordPrefixThenRest_andAppendOnlyWhenGridFocused() {
        val rest = MediaItem(id = "1", title = "Shadow of the Undune", type = MediaType.MOVIE)
        val wordPrefix = MediaItem(id = "2", title = "Beyond Dune", type = MediaType.MOVIE)
        val prefix = MediaItem(id = "3", title = "Dune: Part Two", type = MediaType.MOVIE)

        val ranked = SearchSessionCoordinator.rankAndMerge(
            existing = emptyList(),
            incoming = listOf(rest, wordPrefix, prefix),
            query = "dune",
            appendOnly = false
        )
        assertEquals(listOf("3", "2", "1"), ranked.map { it.id })

        // Once focus is in the grid, appendOnly preserves existing card order and appends new ones.
        val afterAppend = SearchSessionCoordinator.rankAndMerge(
            existing = listOf(rest, wordPrefix),
            incoming = listOf(prefix, wordPrefix),
            query = "dune",
            appendOnly = true
        )
        assertEquals(listOf("1", "2", "3"), afterAppend.map { it.id })
    }

    @Test
    fun noResultsNotShownBeforeSearchCompletes_andFastSourceStreamsWhileSlowBlocked(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")
            val slowGate = CompletableDeferred<Unit>()

            coordinator.updateQuery("dune")
            // Before search completes, completedQuery is null -> UI must not show "No results".
            assertNull(coordinator.completedQuery.value)

            coordinator.performStreamingSearch(
                scope = scope,
                query = "dune",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = {
                    slowGate.await()
                    SearchSourceResult.Failure
                },
                fetchAddons = {
                    SearchSourceResult.Success(listOf(movieA))
                }
            )
            // Fast addon results appear while TMDB is still blocked!
            awaitCondition { coordinator.searchResults.value.map { it.id } == listOf("movie_a_1") }
            assertTrue("Still searching while slow source is pending", coordinator.isSearching.value)

            slowGate.complete(Unit)
            awaitCondition { !coordinator.isSearching.value }
            assertEquals("dune", coordinator.completedQuery.value)
            assertFalse("One source succeeded -> not a connection error", coordinator.searchError.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun connectionError_onlyWhenAllRunningSourcesFail(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")

            // All sources fail -> searchError = true.
            coordinator.updateQuery("dune")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "dune",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = { SearchSourceResult.Failure },
                fetchAddons = { SearchSourceResult.Failure }
            )
            awaitCondition { !coordinator.isSearching.value }
            assertTrue("All sources failed -> connection error", coordinator.searchError.value)
            assertTrue(coordinator.searchResults.value.isEmpty())

            // One source succeeds with empty list while another fails -> "No results", NOT connection error.
            coordinator.performStreamingSearch(
                scope = scope,
                query = "dune",
                isResetPending = false,
                immediate = true,
                forceRefresh = true,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = { SearchSourceResult.Failure },
                fetchAddons = { SearchSourceResult.Success(emptyList()) }
            )
            awaitCondition { !coordinator.isSearching.value }
            assertFalse("One source answered empty -> No results, not connection error", coordinator.searchError.value)
            assertEquals("dune", coordinator.completedQuery.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun streamingAddons_fastAddonShowsBeforeSlowAddonFinishes(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val fastAddon = InstalledAddon(
                manifestUrl = "https://example.com/fast/manifest.json",
                baseUrl = "https://example.com/fast",
                manifest = AddonManifest(
                    id = "fast_addon",
                    version = "1.0.0",
                    name = "Fast Addon",
                    catalogs = listOf(
                        CatalogDefinition(
                            type = "movie",
                            id = "fast_cat",
                            name = "Fast Movies",
                            extra = listOf(CatalogExtra(name = "search"))
                        )
                    )
                )
            )
            val slowAddon = InstalledAddon(
                manifestUrl = "https://example.com/slow/manifest.json",
                baseUrl = "https://example.com/slow",
                manifest = AddonManifest(
                    id = "slow_addon",
                    version = "1.0.0",
                    name = "Slow Addon",
                    catalogs = listOf(
                        CatalogDefinition(
                            type = "movie",
                            id = "slow_cat",
                            name = "Slow Movies",
                            extra = listOf(CatalogExtra(name = "search"))
                        )
                    )
                )
            )
            val slowGate = CompletableDeferred<Unit>()
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")
            coordinator.updateQuery("crimson")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "crimson",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = false,
                fetchAddonsStreaming = { q, onPartial ->
                    searchAddonCatalogsStreaming(
                        enabledAddons = listOf(fastAddon, slowAddon),
                        query = q,
                        timeoutMs = 5_000L,
                        fetchCatalog = { addon, _, _ ->
                            if (addon.manifest.id == "fast_addon") {
                                CatalogFetchResult.Success(listOf(movieA), rawCount = 1)
                            } else {
                                slowGate.await()
                                CatalogFetchResult.Success(listOf(movieC), rawCount = 1)
                            }
                        },
                        onCatalogItems = onPartial
                    )
                }
            )
            // Fast addon appears while slow addon is still blocked!
            awaitCondition { coordinator.searchResults.value.map { it.id } == listOf("movie_a_1") }
            assertTrue("Search must stay in-progress until slow addon finishes", coordinator.isSearching.value)

            slowGate.complete(Unit)
            awaitCondition { !coordinator.isSearching.value }
            assertEquals(setOf("movie_a_1", "movie_c_3"), coordinator.searchResults.value.map { it.id }.toSet())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun streamingMediaServers_fastServerShowsBeforeSlowServerFinishes(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val fastSrv = MediaServerConfig(
                id = "srv_fast",
                name = "Fast Server",
                type = MediaServerType.JELLYFIN,
                baseUrl = "https://example.com/srv1",
                enabled = true
            )
            val slowSrv = MediaServerConfig(
                id = "srv_slow",
                name = "Slow Server",
                type = MediaServerType.PLEX,
                baseUrl = "https://example.com/srv2",
                enabled = true
            )
            val slowGate = CompletableDeferred<Unit>()
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")
            coordinator.updateQuery("crimson")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "crimson",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = true,
                fetchServersStreaming = { q, onPartial ->
                    searchMediaServersStreaming(
                        enabledServers = listOf(fastSrv, slowSrv),
                        query = q,
                        timeoutMs = 5_000L,
                        searchServer = { srv, _ ->
                            if (srv.id == "srv_fast") {
                                listOf(movieA)
                            } else {
                                slowGate.await()
                                listOf(seriesB)
                            }
                        },
                        onServerItems = onPartial
                    )
                },
                fetchTmdb = { SearchSourceResult.Skipped },
                fetchAddons = { SearchSourceResult.Skipped }
            )
            awaitCondition { coordinator.searchResults.value.map { it.id } == listOf("movie_a_1") }
            assertTrue("Search stays in-progress while slow server is pending", coordinator.isSearching.value)

            slowGate.complete(Unit)
            awaitCondition { !coordinator.isSearching.value }
            assertEquals(setOf("movie_a_1", "series_b_2"), coordinator.searchResults.value.map { it.id }.toSet())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun streamingArabicQuery_primaryShowsWithoutWaitingForSlowFallback(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val addon = InstalledAddon(
                manifestUrl = "https://example.com/ar/manifest.json",
                baseUrl = "https://example.com/ar",
                manifest = AddonManifest(
                    id = "ar_addon",
                    version = "1.0.0",
                    name = "Arabic Addon",
                    catalogs = listOf(
                        CatalogDefinition(
                            type = "movie",
                            id = "ar_cat",
                            name = "Arabic Movies",
                            extra = listOf(CatalogExtra(name = "search"))
                        )
                    )
                )
            )
            val primaryItem = MediaItem(id = "ar_1", title = "أحمد", type = MediaType.MOVIE)
            val fallbackItem = MediaItem(id = "ar_2", title = "احمد", type = MediaType.MOVIE)
            val fallbackGate = CompletableDeferred<Unit>()
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")
            // "أحمد" has a distinct normalized fallback "احمد".
            coordinator.updateQuery("أحمد")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "أحمد",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = false,
                fetchAddonsStreaming = { q, onPartial ->
                    searchAddonCatalogsStreaming(
                        enabledAddons = listOf(addon),
                        query = q,
                        timeoutMs = 5_000L,
                        fetchCatalog = { _, _, search ->
                            if (search == "أحمد") {
                                CatalogFetchResult.Success(listOf(primaryItem), rawCount = 1)
                            } else {
                                fallbackGate.await()
                                CatalogFetchResult.Success(listOf(fallbackItem), rawCount = 1)
                            }
                        },
                        onCatalogItems = onPartial
                    )
                }
            )
            // Primary arrives immediately while fallback is still waiting!
            awaitCondition { coordinator.searchResults.value.map { it.id } == listOf("ar_1") }
            assertTrue("Still searching while Arabic fallback is pending", coordinator.isSearching.value)

            fallbackGate.complete(Unit)
            awaitCondition { !coordinator.isSearching.value }
            assertEquals(setOf("ar_1", "ar_2"), coordinator.searchResults.value.map { it.id }.toSet())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cache_doesNotRememberPartlyFailedSearch_andRemembersFullySuccessfulSearch(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")
            var tmdbBlocked = true
            var tmdbCalls = 0
            var addonCalls = 0

            // 1. TMDB fails while addon succeeds -> incomplete, MUST NOT be cached.
            coordinator.updateQuery("avatar")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "avatar",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = {
                    tmdbCalls++
                    if (tmdbBlocked) SearchSourceResult.Failure else SearchSourceResult.Success(listOf(movieC))
                },
                fetchAddons = {
                    addonCalls++
                    SearchSourceResult.Success(listOf(movieA))
                }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.completedQuery.value == "avatar" }
            assertEquals(listOf("movie_a_1"), coordinator.searchResults.value.map { it.id })
            assertEquals(1, tmdbCalls)
            assertEquals(1, addonCalls)

            // 2. Restore network and press Search (forceRefresh = false) -> must run a fresh search!
            tmdbBlocked = false
            coordinator.performStreamingSearch(
                scope = scope,
                query = "avatar",
                isResetPending = false,
                immediate = true,
                forceRefresh = false,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = {
                    tmdbCalls++
                    SearchSourceResult.Success(listOf(movieC))
                },
                fetchAddons = {
                    addonCalls++
                    SearchSourceResult.Success(listOf(movieA))
                }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.searchResults.value.size == 2 }
            assertEquals(setOf("movie_a_1", "movie_c_3"), coordinator.searchResults.value.map { it.id }.toSet())
            assertEquals(2, tmdbCalls)
            assertEquals(2, addonCalls)

            // 3. Now all running sources succeeded (Skipped server does NOT count as failed) -> cached!
            coordinator.performStreamingSearch(
                scope = scope,
                query = "avatar",
                isResetPending = false,
                immediate = true,
                forceRefresh = false,
                hasServersOrTmdb = true,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = {
                    tmdbCalls++
                    SearchSourceResult.Success(listOf(seriesB))
                },
                fetchAddons = {
                    addonCalls++
                    SearchSourceResult.Success(listOf(seriesB))
                }
            )
            assertFalse("Fully successful query must be served synchronously from cache", coordinator.isSearching.value)
            assertEquals(2, tmdbCalls)
            assertEquals(2, addonCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cache_doesNotRememberPartialAddonFailure(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(initialProfileId = "main")
            var calls = 0

            // One addon succeeded, another failed -> Success(hadFailure = true) -> must NOT cache.
            coordinator.updateQuery("dune")
            coordinator.performStreamingSearch(
                scope = scope,
                query = "dune",
                isResetPending = false,
                immediate = true,
                hasServersOrTmdb = false,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = { SearchSourceResult.Skipped },
                fetchAddons = {
                    calls++
                    SearchSourceResult.Success(listOf(movieA), hadFailure = calls == 1)
                }
            )
            awaitCondition { !coordinator.isSearching.value }
            assertEquals(1, calls)

            // Pressing Search again must re-run because first run had hadFailure = true.
            coordinator.performStreamingSearch(
                scope = scope,
                query = "dune",
                isResetPending = false,
                immediate = true,
                forceRefresh = false,
                hasServersOrTmdb = false,
                fetchServers = { SearchSourceResult.Skipped },
                fetchTmdb = { SearchSourceResult.Skipped },
                fetchAddons = {
                    calls++
                    SearchSourceResult.Success(listOf(movieA, movieC), hadFailure = false)
                }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.searchResults.value.size == 2 }
            assertEquals(2, calls)
        } finally {
            scope.cancel()
        }
    }

    private suspend fun awaitCondition(timeoutMs: Long = 2_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(15L)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }
}
