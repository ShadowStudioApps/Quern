package com.quern.app.player

import com.quern.app.data.local.SubtitleDelayPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleLineSyncTest {

    private val lines = listOf(
        SubtitleLine(10_000L, "early"),
        SubtitleLine(60_000L, "first"),
        SubtitleLine(63_000L, "second"),
        SubtitleLine(200_000L, "late")
    )

    @Test
    fun `only lines near the heard moment are offered`() {
        val near = SubtitleLineSyncPolicy.candidates(lines, 62_000L)
        assertEquals(listOf("first", "second"), near.map { it.text })
    }

    @Test
    fun `every offered line can be applied without clamping`() {
        val spread = (0L..200_000L step 5_000L).map { SubtitleLine(it, "$it") }
        SubtitleLineSyncPolicy.candidates(spread, 100_000L).forEach { line ->
            assertEquals(100_000L - line.startMs, SubtitleLineSyncPolicy.offsetFor(100_000L, line.startMs))
        }
    }

    @Test
    fun `focus starts on the line shown closest with the current offset`() {
        val near = SubtitleLineSyncPolicy.candidates(lines, 62_000L)
        assertEquals(1, SubtitleLineSyncPolicy.focusIndex(near, 62_000L, 0L))
        assertEquals(0, SubtitleLineSyncPolicy.focusIndex(near, 62_000L, 2_500L))
    }

    @Test
    fun `offset places the picked line at the heard moment`() {
        assertEquals(2_300L, SubtitleLineSyncPolicy.offsetFor(62_340L, 60_000L))
        assertEquals(-1_500L, SubtitleLineSyncPolicy.offsetFor(58_500L, 60_000L))
        assertEquals(30_000L, SubtitleLineSyncPolicy.offsetFor(200_000L, 60_000L))
    }

    @Test
    fun `lines are sorted and repeats dropped`() {
        val tidy = SubtitleLineSyncPolicy.tidy(
            listOf(SubtitleLine(5L, "b"), SubtitleLine(1L, "a"), SubtitleLine(6L, "b"), SubtitleLine(7L, " "))
        )
        assertEquals(listOf("a", "b"), tidy.map { it.text })
    }

    @Test
    fun `clock shows hours only when needed`() {
        assertEquals("02:05", SubtitleLineSyncPolicy.clock(125_000L))
        assertEquals("1:00:05", SubtitleLineSyncPolicy.clock(3_605_000L))
    }

    @Test
    fun `saved delays drop the oldest entry and forget cleared ones`() {
        var delays = emptyMap<String, Long>()
        repeat(SubtitleDelayPolicy.MAX_ENTRIES + 1) { i ->
            delays = SubtitleDelayPolicy.update(delays, "p::$i", 100L)
        }
        assertEquals(SubtitleDelayPolicy.MAX_ENTRIES, delays.size)
        assertEquals("p::1", delays.keys.first())
        assertEquals(null, SubtitleDelayPolicy.update(delays, "p::1", null)["p::1"])
    }

    @Test
    fun `subtitles move above the timing bar`() {
        val fraction = PlayerBackPolicy.subtitleBottomPaddingFraction(false, false, 0.08f, timingBarVisible = true)
        assertEquals(0.35f, fraction, 0.0001f)
    }

    @Test
    fun `back closes line sync before the controls`() {
        val action = PlayerBackPolicy.resolveBackAction(
            PlayerBackState(showLineSync = true, controlsVisible = true), null, 0L
        )
        assertEquals(PlayerBackAction.CLOSE_LINE_SYNC, action)
    }
}
