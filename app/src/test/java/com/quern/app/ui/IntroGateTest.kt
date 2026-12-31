package com.quern.app.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroGateTest {
    private val ok = KeyEvent.KEYCODE_DPAD_CENTER
    private val down = KeyEvent.ACTION_DOWN
    private val up = KeyEvent.ACTION_UP

    @Test fun skipsOnReleaseAndKeepsTheWholePress() {
        val gate = IntroGate(show = true)
        assertTrue(gate.key(ok, down))
        assertTrue(gate.visible)
        assertTrue(gate.key(ok, up))
        assertFalse(gate.visible)
        assertFalse(gate.key(ok, down))
        assertFalse(gate.key(ok, up))
    }

    @Test fun aPressHeldPastTheEndOfTheVideoStaysWithTheIntro() {
        val gate = IntroGate(show = true)
        gate.key(ok, down)
        gate.finish()
        assertTrue(gate.key(ok, down))
        assertTrue(gate.key(ok, up))
        assertFalse(gate.key(ok, down))
    }

    @Test fun theReleaseOfTheKeyThatOpenedTheAppDoesNotSkip() {
        val gate = IntroGate(show = true)
        assertTrue(gate.key(ok, up))
        assertTrue(gate.visible)
    }

    @Test fun volumeKeysPassThrough() {
        val gate = IntroGate(show = true)
        assertFalse(gate.key(KeyEvent.KEYCODE_VOLUME_UP, down))
        assertFalse(gate.key(KeyEvent.KEYCODE_VOLUME_UP, up))
        assertTrue(gate.visible)
    }

    @Test fun playsOnlyOnAPlainFreshStart() {
        assertTrue(shouldPlayIntro(freshStart = true, hasLink = false, safeMode = false, recovering = false))
        assertFalse(shouldPlayIntro(freshStart = false, hasLink = false, safeMode = false, recovering = false))
        assertFalse(shouldPlayIntro(freshStart = true, hasLink = true, safeMode = false, recovering = false))
        assertFalse(shouldPlayIntro(freshStart = true, hasLink = false, safeMode = true, recovering = false))
        assertFalse(shouldPlayIntro(freshStart = true, hasLink = false, safeMode = false, recovering = true))
    }

    @Test fun onlyASkipCutsTheSound() {
        var cuts = 0
        val played = IntroGate(show = true) { cuts++ }
        played.handoff()
        played.finish()
        played.skip()
        assertEquals(0, cuts)

        val skipped = IntroGate(show = true) { cuts++ }
        skipped.key(ok, down)
        skipped.key(ok, up)
        assertEquals(1, cuts)
    }

    @Test fun aKeyDuringTheHandOffStillBelongsToTheIntro() {
        val gate = IntroGate(show = true)
        gate.handoff()
        assertEquals(IntroStage.HANDOFF, gate.stage)
        assertTrue(gate.key(ok, down))
        assertTrue(gate.key(ok, up))
        assertEquals(IntroStage.DONE, gate.stage)
    }

    @Test fun theTimelineStartsOnTheVideosPictureAndEndsOnThePickers() {
        assertEquals(0f, IntroTimeline.mark(0f), 0f)
        assertEquals(0f, IntroTimeline.title(0f), 0f)
        assertEquals(1f, IntroTimeline.plate(0f), 0f)
        assertEquals(1f, IntroTimeline.wordmark(0f), 0f)
        val end = IntroTimeline.END_MS
        assertEquals(1f, IntroTimeline.mark(end), 0.001f)
        assertEquals(1f, IntroTimeline.title(end), 0.001f)
        assertEquals(0f, IntroTimeline.plate(end), 0.001f)
        assertEquals(0f, IntroTimeline.wordmark(end), 0.001f)
        // Even the last of many profiles has arrived.
        assertEquals(1f, IntroTimeline.item(end, 12), 0.001f)
    }
}
