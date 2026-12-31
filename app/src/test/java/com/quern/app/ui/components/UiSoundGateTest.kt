package com.quern.app.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiSoundGateTest {
    private val gate = UiSoundGate()

    @Test fun initialAndRestoredFocusAreSilent() {
        assertFalse(gate.focus(100))
        gate.direction(200)
        assertFalse(gate.focus(500))
        gate.direction(600)
        gate.cancel()
        assertFalse(gate.focus(620))
    }

    @Test fun oneMoveProducesOneCueEvenWithIntermediateFocus() {
        gate.direction(100)
        assertTrue(gate.focus(115))
        assertFalse(gate.focus(225))
        gate.direction(260)
        assertTrue(gate.focus(265))
    }

    @Test fun confirmationCancelsPendingMovementAndDoesNotDoublePlay() {
        gate.direction(100)
        assertTrue(gate.select(115))
        assertFalse(gate.select(120))
        assertFalse(gate.focus(240))
        assertTrue(gate.select(300))
    }

    @Test fun rapidRepeatsAreLimitedButCanStillBeConfirmedImmediately() {
        gate.direction(100)
        assertTrue(gate.focus(101))
        gate.direction(134)
        assertFalse(gate.focus(135))
        gate.direction(205)
        assertTrue(gate.focus(210))
        assertTrue(gate.select(218))
    }
}
