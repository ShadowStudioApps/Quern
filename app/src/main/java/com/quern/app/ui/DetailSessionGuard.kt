package com.quern.app.ui

/**
 * Pure session and sequence guards for async Details/ViewModel updates so
 * stale results from cancelled or slower overlapping loads never overwrite newer state.
 */
internal object DetailSessionGuard {

    fun isSessionCurrent(currentSessionId: Long, expectedSessionId: Long): Boolean =
        currentSessionId == expectedSessionId

    fun isEpisodeTargetCurrent(
        currentSessionId: Long,
        expectedSessionId: Long,
        currentEpisodeId: String?,
        expectedEpisodeId: String?
    ): Boolean = currentSessionId == expectedSessionId && currentEpisodeId == expectedEpisodeId

    fun shouldApplyPublishSequence(candidateSeq: Long, lastAppliedSeq: Long): Boolean =
        candidateSeq > lastAppliedSeq

    fun isDetailItemCurrent(currentItemId: String?, expectedItemId: String): Boolean =
        currentItemId == expectedItemId
}
