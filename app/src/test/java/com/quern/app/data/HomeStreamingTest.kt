package com.quern.app.data

import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeStreamingTest {

    private fun row(id: String) = CatalogRow(
        id = id,
        title = id,
        origin = SourceOrigin.ADDON,
        items = listOf(MediaItem(id = "m_$id", title = "Title $id", type = MediaType.MOVIE))
    )

    @Test
    fun fastCatalogEmitsImmediatelyWhileSlowCatalogPending_andPreservesSavedOrder(): Unit = runBlocking(Dispatchers.Default) {
        val slowGate = CompletableDeferred<Unit>()
        val snapshots = mutableListOf<Pair<List<String>, Boolean>>()
        val fastEmitted = CompletableDeferred<Unit>()

        val job = async {
            streamHomeTasksProgressive(
                orderedTasks = listOf("slow_first", "fast_second", "fast_third"),
                initialBatchSize = 8,
                backgroundBatchSize = 6,
                skipBackgroundBatches = false,
                fetchTask = { key ->
                    if (key == "slow_first") {
                        slowGate.await()
                    }
                    listOf(row(key))
                },
                onRowsUpdated = { rows, isComplete ->
                    synchronized(snapshots) {
                        snapshots += rows.map { it.id } to isComplete
                        if (rows.any { it.id == "fast_second" } && !fastEmitted.isCompleted) {
                            fastEmitted.complete(Unit)
                        }
                    }
                }
            )
        }

        // Fast rows must emit BEFORE slow_first finishes!
        fastEmitted.await()
        val beforeSlow = synchronized(snapshots) { snapshots.last() }
        assertTrue("Fast row must appear before slow catalog", beforeSlow.first.contains("fast_second"))
        assertTrue("Not complete while slow catalog is pending", !beforeSlow.second)

        // Release slow_first -> it slots into index 0 (saved order!), and isComplete becomes true.
        slowGate.complete(Unit)
        job.await()

        val finalSnap = synchronized(snapshots) { snapshots.last() }
        assertEquals(listOf("slow_first", "fast_second", "fast_third"), finalSnap.first)
        assertTrue(finalSnap.second)
    }

    @Test
    fun safeMode_skipsBackgroundBatchesAfterInitial8(): Unit = runBlocking(Dispatchers.Default) {
        val tasks = (1..12).map { "row_$it" }
        val fetched = mutableListOf<String>()
        var finalRows = emptyList<String>()

        streamHomeTasksProgressive(
            orderedTasks = tasks,
            initialBatchSize = 8,
            backgroundBatchSize = 6,
            skipBackgroundBatches = true,
            fetchTask = { key ->
                synchronized(fetched) { fetched += key }
                listOf(row(key))
            },
            onRowsUpdated = { rows, isComplete ->
                if (isComplete) finalRows = rows.map { it.id }
            }
        )

        assertEquals(8, fetched.size)
        assertEquals((1..8).map { "row_$it" }, finalRows)
    }
}
