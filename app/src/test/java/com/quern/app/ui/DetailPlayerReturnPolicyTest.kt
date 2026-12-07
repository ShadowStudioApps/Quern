package com.quern.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailPlayerReturnPolicyTest {

    @Test
    fun `returns PlayCta when playback started from Play or Resume button`() {
        val target = DetailPlayerReturnPolicy.resolveFocusTarget(
            playbackOriginEpisodeId = null,
            visibleEpisodeIds = listOf("ep1", "ep2", "ep3")
        )
        assertEquals(DetailPlayerReturnTarget.PlayCta, target)
    }

    @Test
    fun `returns Episode when playback started from a visible episode card`() {
        val target = DetailPlayerReturnPolicy.resolveFocusTarget(
            playbackOriginEpisodeId = "ep2",
            visibleEpisodeIds = listOf("ep1", "ep2", "ep3")
        )
        assertEquals(DetailPlayerReturnTarget.Episode("ep2"), target)
    }

    @Test
    fun `falls back to PlayCta when origin episode is no longer in the visible list`() {
        val target = DetailPlayerReturnPolicy.resolveFocusTarget(
            playbackOriginEpisodeId = "ep_removed",
            visibleEpisodeIds = listOf("ep1", "ep2")
        )
        assertEquals(DetailPlayerReturnTarget.PlayCta, target)
    }

    @Test
    fun `underlying Home or tab is not focusable while Details or Player is shown`() {
        assertTrue(DetailPlayerReturnPolicy.isUnderlyingTabFocusable(showingDetail = false, showingPlayer = false))
        assertFalse(DetailPlayerReturnPolicy.isUnderlyingTabFocusable(showingDetail = true, showingPlayer = false))
        assertFalse(DetailPlayerReturnPolicy.isUnderlyingTabFocusable(showingDetail = false, showingPlayer = true))
        assertFalse(DetailPlayerReturnPolicy.isUnderlyingTabFocusable(showingDetail = true, showingPlayer = true))
    }

    @Test
    fun `hidden tab enter redirects to Details entry when Details is open and attached`() {
        assertEquals(
            HiddenTabEnterAction.ALLOW_DEFAULT,
            DetailPlayerReturnPolicy.resolveHiddenTabEnterAction(
                tabFocusable = true,
                showingDetail = false,
                detailEntryAttached = false
            )
        )
        assertEquals(
            HiddenTabEnterAction.REDIRECT_TO_DETAIL,
            DetailPlayerReturnPolicy.resolveHiddenTabEnterAction(
                tabFocusable = false,
                showingDetail = true,
                detailEntryAttached = true
            )
        )
        assertEquals(
            HiddenTabEnterAction.CANCEL,
            DetailPlayerReturnPolicy.resolveHiddenTabEnterAction(
                tabFocusable = false,
                showingDetail = true,
                detailEntryAttached = false
            )
        )
    }

    @Test
    fun `player close restores Detail when opened from Detail and tab content when opened from Home`() {
        assertEquals(
            PlayerCloseRestoreTarget.DETAIL,
            DetailPlayerReturnPolicy.resolvePlayerCloseRestoreTarget(showingDetail = true)
        )
        assertEquals(
            PlayerCloseRestoreTarget.TAB_CONTENT,
            DetailPlayerReturnPolicy.resolvePlayerCloseRestoreTarget(showingDetail = false)
        )
    }

    @Test
    fun `home restore only runs on TV when Home is visible and has a pending restore`() {
        assertTrue(
            DetailPlayerReturnPolicy.shouldRunHomeRestore(
                isTv = true,
                tabFocusable = true,
                hasPendingRestore = true
            )
        )
        assertFalse(
            DetailPlayerReturnPolicy.shouldRunHomeRestore(
                isTv = true,
                tabFocusable = false,
                hasPendingRestore = true
            )
        )
        assertFalse(
            DetailPlayerReturnPolicy.shouldRunHomeRestore(
                isTv = false,
                tabFocusable = true,
                hasPendingRestore = true
            )
        )
        assertFalse(
            DetailPlayerReturnPolicy.shouldRunHomeRestore(
                isTv = true,
                tabFocusable = true,
                hasPendingRestore = false
            )
        )
    }

    @Test
    fun `Detail safety net claims focus only on TV DPAD keys when Detail has no focus`() {
        assertTrue(
            DetailPlayerReturnPolicy.shouldSafetyNetClaimDetailFocus(
                isTv = true,
                detailHasFocus = false,
                isDpadActionKey = true
            )
        )
        assertFalse(
            DetailPlayerReturnPolicy.shouldSafetyNetClaimDetailFocus(
                isTv = true,
                detailHasFocus = true,
                isDpadActionKey = true
            )
        )
        assertFalse(
            DetailPlayerReturnPolicy.shouldSafetyNetClaimDetailFocus(
                isTv = true,
                detailHasFocus = false,
                isDpadActionKey = false
            )
        )
        assertFalse(
            DetailPlayerReturnPolicy.shouldSafetyNetClaimDetailFocus(
                isTv = false,
                detailHasFocus = false,
                isDpadActionKey = true
            )
        )
    }
}
