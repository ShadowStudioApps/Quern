package com.quern.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeroSlidePolicyTest {
    @Test
    fun forwardAdvancesAndWraps() {
        assertEquals(1, HeroSlidePolicy.targetIndex(0, forward = true, slideCount = 8))
        assertEquals(0, HeroSlidePolicy.targetIndex(7, forward = true, slideCount = 8))
    }

    @Test
    fun backStopsAtTheFirstSlideSoTheSidebarStaysReachable() {
        assertEquals(2, HeroSlidePolicy.targetIndex(3, forward = false, slideCount = 8))
        assertNull(HeroSlidePolicy.targetIndex(0, forward = false, slideCount = 8))
    }

    @Test
    fun titleOutsideTheSlidesEntersAtTheFirstSlideOrLeaves() {
        assertEquals(0, HeroSlidePolicy.targetIndex(-1, forward = true, slideCount = 8))
        assertNull(HeroSlidePolicy.targetIndex(-1, forward = false, slideCount = 8))
    }

    @Test
    fun nothingToSwitchToLeavesTheKeyAlone() {
        assertNull(HeroSlidePolicy.targetIndex(0, forward = true, slideCount = 1))
        assertNull(HeroSlidePolicy.targetIndex(-1, forward = true, slideCount = 0))
    }
}
