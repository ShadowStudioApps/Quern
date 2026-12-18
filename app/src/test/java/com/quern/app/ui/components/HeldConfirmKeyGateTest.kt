package com.quern.app.ui.components

import com.quern.app.ui.components.HeldConfirmKeyGate.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class HeldConfirmKeyGateTest {

    @Test
    fun heldOkFromTheCardIsSwallowedUntilReleased() {
        // Repeats of the long press that opened the menu, then its KeyUp.
        assertEquals(Decision.SWALLOW, HeldConfirmKeyGate.decide(isConfirmKey = true, isKeyDown = true, repeatCount = 7))
        assertEquals(Decision.SWALLOW, HeldConfirmKeyGate.decide(isConfirmKey = true, isKeyDown = false, repeatCount = 0))
    }

    @Test
    fun freshOkPressArmsTheDialog() {
        assertEquals(Decision.ARM, HeldConfirmKeyGate.decide(isConfirmKey = true, isKeyDown = true, repeatCount = 0))
    }

    @Test
    fun otherKeysAlwaysPass() {
        assertEquals(Decision.PASS, HeldConfirmKeyGate.decide(isConfirmKey = false, isKeyDown = true, repeatCount = 3))
        assertEquals(Decision.PASS, HeldConfirmKeyGate.decide(isConfirmKey = false, isKeyDown = false, repeatCount = 0))
    }
}
