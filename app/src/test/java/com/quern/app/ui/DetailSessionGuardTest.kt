package com.quern.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailSessionGuardTest {

    @Test
    fun sessionAndEpisodeGuardsRejectStaleSessionsAndSwitchedEpisodes() {
        assertTrue(DetailSessionGuard.isSessionCurrent(currentSessionId = 5L, expectedSessionId = 5L))
        assertFalse(DetailSessionGuard.isSessionCurrent(currentSessionId = 6L, expectedSessionId = 5L))

        assertTrue(
            DetailSessionGuard.isEpisodeTargetCurrent(
                currentSessionId = 5L,
                expectedSessionId = 5L,
                currentEpisodeId = "tt1:1:2",
                expectedEpisodeId = "tt1:1:2"
            )
        )
        assertFalse(
            DetailSessionGuard.isEpisodeTargetCurrent(
                currentSessionId = 5L,
                expectedSessionId = 5L,
                currentEpisodeId = "tt1:1:3",
                expectedEpisodeId = "tt1:1:2"
            )
        )
        assertFalse(
            DetailSessionGuard.isEpisodeTargetCurrent(
                currentSessionId = 6L,
                expectedSessionId = 5L,
                currentEpisodeId = "tt1:1:2",
                expectedEpisodeId = "tt1:1:2"
            )
        )
    }

    @Test
    fun publishSequenceGuardRejectsOutOfOrderOlderPass() {
        assertTrue(DetailSessionGuard.shouldApplyPublishSequence(candidateSeq = 1L, lastAppliedSeq = 0L))
        assertTrue(DetailSessionGuard.shouldApplyPublishSequence(candidateSeq = 3L, lastAppliedSeq = 1L))
        assertFalse(DetailSessionGuard.shouldApplyPublishSequence(candidateSeq = 2L, lastAppliedSeq = 3L))
        assertFalse(DetailSessionGuard.shouldApplyPublishSequence(candidateSeq = 3L, lastAppliedSeq = 3L))
    }

    @Test
    fun detailItemGuardRejectsMismatchedOrClearedTitle() {
        assertTrue(DetailSessionGuard.isDetailItemCurrent(currentItemId = "tt123", expectedItemId = "tt123"))
        assertFalse(DetailSessionGuard.isDetailItemCurrent(currentItemId = "tt456", expectedItemId = "tt123"))
        assertFalse(DetailSessionGuard.isDetailItemCurrent(currentItemId = null, expectedItemId = "tt123"))
    }
}
