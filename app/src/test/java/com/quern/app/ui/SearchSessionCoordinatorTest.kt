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

    private suspend fun awaitCondition(timeoutMs: Long = 2_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(15L)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }
}
