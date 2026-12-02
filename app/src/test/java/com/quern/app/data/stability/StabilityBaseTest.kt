package com.quern.app.data.stability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StabilityBaseTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    private class InMemoryKvStore : StabilityKeyValueStore {
        private val map = mutableMapOf<String, Any?>()
        override fun getInt(key: String, default: Int): Int = (map[key] as? Int) ?: default
        override fun getBoolean(key: String, default: Boolean): Boolean = (map[key] as? Boolean) ?: default
        override fun getString(key: String): String? = map[key] as? String
        override fun putSync(block: MutableMap<String, Any?>.() -> Unit) {
            val updates = linkedMapOf<String, Any?>()
            updates.block()
            for ((k, v) in updates) {
                if (v == null) map.remove(k) else map[k] = v
            }
        }
    }

    @Test
    fun crashStoreKeepsOnlyLastFiveAndSanitizes() {
        val file = File(tempDir.root, "stability/crashes.json")
        var now = 1_000L
        val store = CrashStore(file, clockMs = { now })

        repeat(7) { idx ->
            now += 1_000L
            store.recordCrash(
                thread = Thread.currentThread(),
                throwable = RuntimeException("Crash #$idx at https://secret.example.com/path/$idx"),
                appVersionName = "1.11.0",
                appVersionCode = 20,
                inDetails = idx % 2 == 0
            )
        }

        val reloaded = CrashStore(file).readCrashes()
        assertEquals(5, reloaded.size)
        assertTrue(reloaded.first().message.contains("Crash #2"))
        assertTrue(reloaded.last().message.contains("Crash #6"))
        reloaded.forEach { rec ->
            assertFalse(rec.message.contains("secret.example.com"))
            assertFalse(rec.stackTrace.contains("secret.example.com"))
        }
    }

    @Test
    fun safeModeTriggersAfterTwoEarlyCrashesWithin60sAndClearsAfterCleanSession() {
        val kv = InMemoryKvStore()
        var elapsed = 10_000L

        // Launch 1: crashes at +5s (before Home 10s stability)
        val c1 = SafeModeController(kv) { elapsed }
        assertFalse(c1.isSafeMode)
        elapsed += 5_000L
        c1.onUncaughtCrash()
        assertEquals(1, c1.earlyCrashCount())

        // Launch 2: still not Safe Mode; crashes at +12s (still before Home 10s stability)
        val c2 = SafeModeController(kv) { elapsed }
        assertFalse(c2.isSafeMode)
        elapsed += 12_000L
        c2.onUncaughtCrash()
        assertEquals(2, c2.earlyCrashCount())

        // Launch 3: Safe Mode is ACTIVE!
        val c3 = SafeModeController(kv) { elapsed }
        assertTrue(c3.isSafeMode)
        // Home stays visible for 10s -> clean session clears Safe Mode for next launch
        c3.markHomeStable()
        assertEquals(0, c3.earlyCrashCount())

        // Launch 4: back to normal mode
        val c4 = SafeModeController(kv) { elapsed }
        assertFalse(c4.isSafeMode)
    }

    @Test
    fun crashAfterHomeStableOrAfter60sDoesNotTriggerSafeMode() {
        val kv = InMemoryKvStore()
        var elapsed = 1_000L

        // Launch 1: Home shown for 10s, then crashes at +15s -> NOT an early launch crash
        val c1 = SafeModeController(kv) { elapsed }
        c1.markHomeStable()
        elapsed += 15_000L
        c1.onUncaughtCrash()
        assertEquals(0, c1.earlyCrashCount())

        // Launch 2: Never reaches Home stable, but crashes at +65s (> 60s window) -> NOT counted
        val c2 = SafeModeController(kv) { elapsed }
        elapsed += 65_000L
        c2.onUncaughtCrash()
        assertEquals(0, c2.earlyCrashCount())

        val c3 = SafeModeController(kv) { elapsed }
        assertFalse(c3.isSafeMode)
    }

    @Test
    fun crashRecoveryReopensTabAndDetailsUnlessCrashHappenedInDetails() {
        val kv = InMemoryKvStore()
        var elapsed = 1_000L

        // Case A: Crash on LIBRARY tab (not in Details)
        val c1 = SafeModeController(kv) { elapsed }
        c1.markHomeStable() // avoid incrementing safe mode count
        c1.updateCurrentTab("LIBRARY")
        c1.updateOpenDetail(null, null)
        c1.onUncaughtCrash()

        val c2 = SafeModeController(kv) { elapsed }
        val snap1 = c2.consumeRecoverySnapshot()
        assertNotNull(snap1)
        assertEquals("LIBRARY", snap1!!.tabName)
        assertFalse(snap1.shouldReopenDetails)
        // Consumed once
        assertNull(c2.consumeRecoverySnapshot())

        // Case B: Crash INSIDE Details on SEARCH tab -> reopens SEARCH, NOT Details
        c2.markHomeStable()
        c2.updateCurrentTab("SEARCH")
        c2.updateOpenDetail("tt0133093", "MOVIE", inDetailsScreen = true)
        c2.onUncaughtCrash()

        val c3 = SafeModeController(kv) { elapsed }
        val snap2 = c3.consumeRecoverySnapshot()
        assertNotNull(snap2)
        assertEquals("SEARCH", snap2!!.tabName)
        assertTrue(snap2.crashedInDetails)
        assertFalse(snap2.shouldReopenDetails)

        // Case C: Crash OUTSIDE Details (e.g. in Player) while Details item was open -> reopens tab + Details
        c3.markHomeStable()
        c3.updateCurrentTab("HOME")
        c3.updateOpenDetail("tt0133093", "MOVIE", inDetailsScreen = false)
        c3.onUncaughtCrash()

        val c4 = SafeModeController(kv) { elapsed }
        val snap3 = c4.consumeRecoverySnapshot()
        assertNotNull(snap3)
        assertEquals("HOME", snap3!!.tabName)
        assertFalse(snap3.crashedInDetails)
        assertTrue(snap3.shouldReopenDetails)
        assertEquals("tt0133093", snap3.detailId)
        assertEquals("MOVIE", snap3.detailType)
    }

    @Test
    fun localMetricsTracksRingBufferOf50AndFailureRate() {
        val file = File(tempDir.root, "stability/metrics.json")
        var wall = 10_000L
        var elapsed = 1_000L
        val tracker = LocalMetricsTracker(
            file = file,
            wallClockMs = { wall },
            elapsedClockMs = { elapsed }
        )
        tracker.markAppLaunch(elapsed)
        elapsed += 350L
        wall += 350L
        tracker.recordHomeFirstRowLoaded()
        // Second call in same launch is ignored
        elapsed += 500L
        tracker.recordHomeFirstRowLoaded()

        // 4 playback starts, 1 failure, 2 source switches
        repeat(4) { i ->
            val sid = (i + 1).toLong()
            tracker.recordPlaybackStart(sid)
            elapsed += 800L
            wall += 800L
            if (i == 0) {
                tracker.recordPlaybackFailure("ERROR_CODE_IO_BAD_HTTP_STATUS")
            } else {
                tracker.recordFirstFrameRendered(sid)
            }
        }
        tracker.recordSourceSwitch(isAutoFailover = true)
        tracker.recordSourceSwitch(isAutoFailover = false)

        val snap = tracker.snapshot()
        assertEquals(4, snap.playbackStarts)
        assertEquals(1, snap.playbackFailures)
        assertEquals(2, snap.sourceSwitches)
        assertEquals(0.25, snap.failureRate!!, 0.0001)
        assertEquals(1, snap.events.count { it.type == MetricEventType.HOME_FIRST_ROW })
        assertEquals(350L, snap.events.first { it.type == MetricEventType.HOME_FIRST_ROW }.durationMs)

        // Overflow ring buffer past 50 events
        repeat(60) {
            wall += 10L
            tracker.recordSourceSwitch(isAutoFailover = false)
        }
        val capped = LocalMetricsTracker(file = file).snapshot()
        assertEquals(LocalMetricsTracker.MAX_EVENTS, capped.events.size)
    }
}
