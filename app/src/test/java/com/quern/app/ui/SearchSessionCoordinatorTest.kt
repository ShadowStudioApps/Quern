package com.quern.app.ui

import com.quern.app.domain.model.MediaItem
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

    private val adultRMovie = MediaItem(
        id = "adult_r_1",
        title = "Crimson Midnight",
        type = MediaType.MOVIE,
        ageRating = "R",
        genres = listOf("Thriller", "Crime")
    )

    private val adultTvMa = MediaItem(
        id = "adult_tvma_2",
        title = "After Hours Club",
        type = MediaType.SERIES,
        ageRating = "TV-MA",
        genres = listOf("Comedy")
    )

    private val kidsPgMovie = MediaItem(
        id = "kids_pg_1",
        title = "Cloud Kingdom",
        type = MediaType.MOVIE,
        ageRating = "PG",
        genres = listOf("Animation", "Family")
    )

    @Test
    fun switchStandardToKids_clearsDisplayedAdultResultsAndRejectsInFlightRegularSearch(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(
                initialProfileId = "standard_profile",
                initialIsKids = false
            )

            // 1. Standard profile runs a search and displays adult R/TV-MA results.
            coordinator.updateQuery("crimson")
            coordinator.performRegularSearch(
                scope = scope,
                isResetPending = false,
                fetchRemote = { _, _ -> listOf(adultRMovie) },
                fetchLocalArabicMatches = { emptyList() }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.searchResults.value.isNotEmpty() }
            assertEquals(listOf("adult_r_1"), coordinator.searchResults.value.map { it.id })

            // Switch directly to Kids profile while adult results are displayed -> cleared immediately.
            assertTrue(coordinator.onProfileOrModeChanged(profileId = "kids_profile", isKids = true))
            assertTrue("Displayed adult results must be cleared on Kids profile switch", coordinator.searchResults.value.isEmpty())
            assertEquals("", coordinator.searchQuery.value)
            assertNull(coordinator.personSearchTitle.value)
            assertFalse(coordinator.isSearching.value)

            // 2. Switch back to Standard profile, start an in-flight search that returns adult results,
            //    and switch to Kids profile BEFORE it finishes (both cooperative cancellation AND late non-cancellable return).
            assertTrue(coordinator.onProfileOrModeChanged(profileId = "standard_profile", isKids = false))
            val started = CountDownLatch(1)
            val cancelledObserved = AtomicBoolean(false)
            val allowLateFinish = CompletableDeferred<Unit>()

            coordinator.updateQuery("after hours")
            coordinator.performRegularSearch(
                scope = scope,
                isResetPending = false,
                fetchRemote = { _, _ ->
                    started.countDown()
                    try {
                        delay(5_000L)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        cancelledObserved.set(true)
                        // Simulate a late result completing right across the cancellation boundary
                        withContext(NonCancellable) {
                            allowLateFinish.await()
                        }
                    }
                    listOf(adultTvMa)
                },
                fetchLocalArabicMatches = { emptyList() }
            )

            assertTrue("In-flight search should start", started.await(2, TimeUnit.SECONDS))
            assertTrue(coordinator.isSearching.value)

            // Switch to Kids profile while search is still in flight
            assertTrue(coordinator.onProfileOrModeChanged(profileId = "kids_profile", isKids = true))
            assertTrue(coordinator.searchResults.value.isEmpty())
            assertFalse(coordinator.isSearching.value)

            // Let the late response finish and verify it is rejected
            allowLateFinish.complete(Unit)
            delay(100L)
            assertTrue("In-flight search coroutine must be cancelled on profile switch", cancelledObserved.get())
            assertTrue("Late adult results from standard profile must never appear in Kids Search", coordinator.searchResults.value.isEmpty())
            assertNull(coordinator.personSearchTitle.value)
            assertFalse(coordinator.isSearching.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun switchStandardToKidsAndToggleKidsMode_clearsDisplayedActorResultsHeadingAndRejectsInFlightActorSearch(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SearchSessionCoordinator(
                initialProfileId = "main",
                initialIsKids = false
            )

            // 1. Standard profile displays adult actor-search results and actor heading.
            coordinator.openActorSearch(
                scope = scope,
                name = "Jordan Blake",
                personId = 42,
                isResetPending = false,
                fetchPerson = { _, _, _ -> "Jordan Blake" to listOf(adultRMovie, adultTvMa, kidsPgMovie) },
                fetchAddonFallback = { emptyList() }
            )
            awaitCondition { !coordinator.isSearching.value && coordinator.searchResults.value.isNotEmpty() }
            assertEquals("Jordan Blake", coordinator.personSearchTitle.value)
            assertEquals(listOf("adult_r_1", "adult_tvma_2", "kids_pg_1"), coordinator.searchResults.value.map { it.id })

            // Toggle Kids Mode ON on the SAME profile -> clears adult results AND actor heading immediately.
            assertTrue(coordinator.onProfileOrModeChanged(profileId = "main", isKids = true))
            assertNull("Actor heading must be cleared on Kids Mode toggle", coordinator.personSearchTitle.value)
            assertEquals("", coordinator.searchQuery.value)
            assertTrue("Adult actor results must be cleared on Kids Mode toggle", coordinator.searchResults.value.isEmpty())
            assertFalse(coordinator.isSearching.value)

            // 2. Toggle Kids Mode OFF, launch an in-flight actor search, then switch to a Kids profile mid-flight.
            assertTrue(coordinator.onProfileOrModeChanged(profileId = "main", isKids = false))
            val actorStarted = CountDownLatch(1)
            val actorCancelled = AtomicBoolean(false)
            val releaseLateActor = CompletableDeferred<Unit>()

            coordinator.openActorSearch(
                scope = scope,
                name = "Jordan Blake",
                personId = 42,
                isResetPending = false,
                fetchPerson = { _, _, _ ->
                    actorStarted.countDown()
                    try {
                        delay(5_000L)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        actorCancelled.set(true)
                        withContext(NonCancellable) {
                            releaseLateActor.await()
                        }
                    }
                    "Jordan Blake (Resolved)" to listOf(adultRMovie, adultTvMa)
                },
                fetchAddonFallback = { emptyList() }
            )

            assertTrue("In-flight actor search should start", actorStarted.await(2, TimeUnit.SECONDS))
            assertEquals("Jordan Blake", coordinator.personSearchTitle.value)

            // Switch to Kids profile while actor search is in flight
            assertTrue(coordinator.onProfileOrModeChanged(profileId = "kids", isKids = true))
            assertNull("Actor heading must be cleared immediately on profile switch", coordinator.personSearchTitle.value)
            assertTrue(coordinator.searchResults.value.isEmpty())
            assertFalse(coordinator.isSearching.value)

            // Allow late actor search result to return -> must be rejected (neither heading nor results appear)
            releaseLateActor.complete(Unit)
            delay(100L)
            assertTrue("In-flight actor search must be cancelled", actorCancelled.get())
            assertNull("Late actor heading must be rejected", coordinator.personSearchTitle.value)
            assertTrue("Late adult actor results must never appear in Kids Search", coordinator.searchResults.value.isEmpty())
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
