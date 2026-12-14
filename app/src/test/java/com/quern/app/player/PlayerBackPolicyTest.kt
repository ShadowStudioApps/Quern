package com.quern.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerBackPolicyTest {

    @Test
    fun `closes active dialog or panel before hiding controls`() {
        assertEquals(
            PlayerBackAction.CLOSE_SUBTITLE_SYNC_BAR,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showSubtitleSyncBar = true, controlsVisible = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.CLOSE_WATCH_TOGETHER_DIALOG,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showWatchTogetherDialog = true, controlsVisible = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.CLOSE_SWITCH_SOURCE_DIALOG,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showSwitchSourceDialog = true, hasErrorOverlay = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.CLOSE_ENGINE_DIALOG,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showEngineDialog = true, controlsVisible = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.CLOSE_AUDIO_DIALOG,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showAudioDialog = true, controlsVisible = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.CLOSE_SUBTITLE_DIALOG,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showSubtitleDialog = true, controlsVisible = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.CLOSE_SPEED_DIALOG,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showSpeedDialog = true, controlsVisible = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.CLOSE_PLAYBACK_INFO,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showPlaybackInfo = true, controlsVisible = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
    }

    @Test
    fun `hides control bar when no dialog is open`() {
        assertEquals(
            PlayerBackAction.HIDE_CONTROLS,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(controlsVisible = true),
                lastExitPromptAtMs = 900L,
                nowMs = 1_000L
            )
        )
    }

    @Test
    fun `seek preview mode is the first BACK layer before hiding controls`() {
        assertEquals(
            PlayerBackAction.CANCEL_SEEK_PREVIEW,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(isSeekPreviewActive = true, controlsVisible = true),
                lastExitPromptAtMs = 900L,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.HIDE_CONTROLS,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(isSeekPreviewActive = false, controlsVisible = true),
                lastExitPromptAtMs = 900L,
                nowMs = 1_000L
            )
        )
    }

    @Test
    fun `error overlay, still watching, and end of season card exit immediately`() {
        assertEquals(
            PlayerBackAction.EXIT_PLAYER,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(hasErrorOverlay = true, controlsVisible = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.EXIT_FROM_STILL_WATCHING,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showStillWatchingDialog = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
        assertEquals(
            PlayerBackAction.EXIT_PLAYER,
            PlayerBackPolicy.resolveBackAction(
                PlayerBackState(showEndOfSeasonCard = true),
                lastExitPromptAtMs = null,
                nowMs = 1_000L
            )
        )
    }

    @Test
    fun `bare playback requires second BACK within 2_5 seconds`() {
        val bare = PlayerBackState()
        assertEquals(
            PlayerBackAction.SHOW_EXIT_CONFIRM_PROMPT,
            PlayerBackPolicy.resolveBackAction(bare, lastExitPromptAtMs = null, nowMs = 10_000L)
        )
        assertEquals(
            PlayerBackAction.EXIT_PLAYER,
            PlayerBackPolicy.resolveBackAction(bare, lastExitPromptAtMs = 10_000L, nowMs = 12_500L)
        )
        assertEquals(
            PlayerBackAction.SHOW_EXIT_CONFIRM_PROMPT,
            PlayerBackPolicy.resolveBackAction(bare, lastExitPromptAtMs = 10_000L, nowMs = 12_501L)
        )
    }

    @Test
    fun `exit confirm window rejects null, expired, and negative deltas`() {
        assertFalse(PlayerBackPolicy.isWithinExitConfirmWindow(null, 1_000L))
        assertTrue(PlayerBackPolicy.isWithinExitConfirmWindow(1_000L, 1_000L))
        assertTrue(PlayerBackPolicy.isWithinExitConfirmWindow(1_000L, 3_500L))
        assertFalse(PlayerBackPolicy.isWithinExitConfirmWindow(1_000L, 3_501L))
        assertFalse(PlayerBackPolicy.isWithinExitConfirmWindow(5_000L, 4_000L))
    }

    @Test
    fun `UP on top row hides controls only when no skip element is visible`() {
        assertTrue(
            PlayerBackPolicy.shouldHideControlsOnTopRowUp(
                hasVisibleSkipRecap = false,
                hasVisibleSkipIntro = false,
                hasVisibleNextEpisodeCard = false
            )
        )
        assertFalse(
            PlayerBackPolicy.shouldHideControlsOnTopRowUp(
                hasVisibleSkipRecap = true,
                hasVisibleSkipIntro = false,
                hasVisibleNextEpisodeCard = false
            )
        )
        assertFalse(
            PlayerBackPolicy.shouldHideControlsOnTopRowUp(
                hasVisibleSkipRecap = false,
                hasVisibleSkipIntro = true,
                hasVisibleNextEpisodeCard = false
            )
        )
        assertFalse(
            PlayerBackPolicy.shouldHideControlsOnTopRowUp(
                hasVisibleSkipRecap = false,
                hasVisibleSkipIntro = false,
                hasVisibleNextEpisodeCard = true
            )
        )
    }

    @Test
    fun `skip overlay extra lift clears measured control bar plus gap`() {
        // Hidden controls -> 0 lift (stays at base 32 dp)
        assertEquals(
            0,
            PlayerBackPolicy.computeSkipOverlayExtraLiftPx(
                controlsVisible = false,
                controlBarHeightPx = 340,
                baseBottomPx = 64,
                gapPx = 24
            )
        )
        // Unmeasured bar (0 px) -> 0 lift
        assertEquals(
            0,
            PlayerBackPolicy.computeSkipOverlayExtraLiftPx(
                controlsVisible = true,
                controlBarHeightPx = 0,
                baseBottomPx = 64,
                gapPx = 24
            )
        )
        // Visible bar -> baseBottom + lift == controlBarHeight + gap
        val lift = PlayerBackPolicy.computeSkipOverlayExtraLiftPx(
            controlsVisible = true,
            controlBarHeightPx = 340,
            baseBottomPx = 64,
            gapPx = 24
        )
        assertEquals(300, lift)
        assertEquals(340 + 24, 64 + lift)
    }

    @Test
    fun `shorter control bar produces smaller skip lift`() {
        val tallBarLift = PlayerBackPolicy.computeSkipOverlayExtraLiftPx(
            controlsVisible = true,
            controlBarHeightPx = 420,
            baseBottomPx = 64,
            gapPx = 24
        )
        val shortBarLift = PlayerBackPolicy.computeSkipOverlayExtraLiftPx(
            controlsVisible = true,
            controlBarHeightPx = 252,
            baseBottomPx = 64,
            gapPx = 24
        )
        assertTrue(shortBarLift < tallBarLift)
        assertEquals(212, shortBarLift)
        assertEquals(252 + 24, 64 + shortBarLift)
    }

    @Test
    fun `subtitle bottom padding raises when skip overlay sits above visible control bar`() {
        assertEquals(0.08f, PlayerBackPolicy.subtitleBottomPaddingFraction(false, false, 0.08f), 0.0001f)
        assertEquals(0.08f, PlayerBackPolicy.subtitleBottomPaddingFraction(false, true, 0.08f), 0.0001f)
        assertEquals(0.25f, PlayerBackPolicy.subtitleBottomPaddingFraction(true, false, 0.08f), 0.0001f)
        assertEquals(0.35f, PlayerBackPolicy.subtitleBottomPaddingFraction(true, true, 0.08f), 0.0001f)
    }
}
