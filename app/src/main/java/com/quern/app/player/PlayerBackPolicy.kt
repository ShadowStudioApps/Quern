package com.quern.app.player

enum class PlayerBackAction {
    CLOSE_EPISODES,
    CANCEL_SEEK_PREVIEW,
    EXIT_FROM_STILL_WATCHING,
    CLOSE_SUBTITLE_SYNC_BAR,
    CLOSE_LINE_SYNC,
    CLOSE_WATCH_TOGETHER_DIALOG,
    CLOSE_SWITCH_SOURCE_DIALOG,
    CLOSE_ENGINE_DIALOG,
    CLOSE_AUDIO_DIALOG,
    CLOSE_SUBTITLE_DIALOG,
    CLOSE_SPEED_DIALOG,
    CLOSE_PLAYBACK_INFO,
    HIDE_CONTROLS,
    SHOW_EXIT_CONFIRM_PROMPT,
    EXIT_PLAYER
}

data class PlayerBackState(
    val showEpisodes: Boolean = false,
    val isSeekPreviewActive: Boolean = false,
    val hasErrorOverlay: Boolean = false,
    val showStillWatchingDialog: Boolean = false,
    val showEndOfSeasonCard: Boolean = false,
    val showSubtitleSyncBar: Boolean = false,
    val showLineSync: Boolean = false,
    val showWatchTogetherDialog: Boolean = false,
    val showSwitchSourceDialog: Boolean = false,
    val showEngineDialog: Boolean = false,
    val showAudioDialog: Boolean = false,
    val showSubtitleDialog: Boolean = false,
    val showSpeedDialog: Boolean = false,
    val showPlaybackInfo: Boolean = false,
    val controlsVisible: Boolean = false
)

object PlayerBackPolicy {
    const val EXIT_CONFIRM_WINDOW_MS = 2_500L

    fun resolveBackAction(
        state: PlayerBackState,
        lastExitPromptAtMs: Long?,
        nowMs: Long
    ): PlayerBackAction = when {
        state.showEpisodes -> PlayerBackAction.CLOSE_EPISODES
        state.isSeekPreviewActive -> PlayerBackAction.CANCEL_SEEK_PREVIEW
        state.showStillWatchingDialog -> PlayerBackAction.EXIT_FROM_STILL_WATCHING
        state.showSubtitleSyncBar -> PlayerBackAction.CLOSE_SUBTITLE_SYNC_BAR
        state.showLineSync -> PlayerBackAction.CLOSE_LINE_SYNC
        state.showWatchTogetherDialog -> PlayerBackAction.CLOSE_WATCH_TOGETHER_DIALOG
        state.showSwitchSourceDialog -> PlayerBackAction.CLOSE_SWITCH_SOURCE_DIALOG
        state.showEngineDialog -> PlayerBackAction.CLOSE_ENGINE_DIALOG
        state.showAudioDialog -> PlayerBackAction.CLOSE_AUDIO_DIALOG
        state.showSubtitleDialog -> PlayerBackAction.CLOSE_SUBTITLE_DIALOG
        state.showSpeedDialog -> PlayerBackAction.CLOSE_SPEED_DIALOG
        state.hasErrorOverlay || state.showEndOfSeasonCard -> PlayerBackAction.EXIT_PLAYER
        state.showPlaybackInfo -> PlayerBackAction.CLOSE_PLAYBACK_INFO
        state.controlsVisible -> PlayerBackAction.HIDE_CONTROLS
        isWithinExitConfirmWindow(lastExitPromptAtMs, nowMs) -> PlayerBackAction.EXIT_PLAYER
        else -> PlayerBackAction.SHOW_EXIT_CONFIRM_PROMPT
    }

    fun isWithinExitConfirmWindow(lastExitPromptAtMs: Long?, nowMs: Long): Boolean {
        if (lastExitPromptAtMs == null) return false
        val elapsed = nowMs - lastExitPromptAtMs
        return elapsed in 0L..EXIT_CONFIRM_WINDOW_MS
    }

    /**
     * UP on the top-most HUD row hides the control bar only when no skip button or
     * next-episode card is visible above it; otherwise DPAD_UP must reach that element.
     */
    fun shouldHideControlsOnTopRowUp(
        hasVisibleSkipRecap: Boolean,
        hasVisibleSkipIntro: Boolean,
        hasVisibleNextEpisodeCard: Boolean
    ): Boolean = !hasVisibleSkipRecap && !hasVisibleSkipIntro && !hasVisibleNextEpisodeCard

    /**
     * Computes the extra upward lift (in px) applied on top of [baseBottomPx] so skip buttons
     * and the next-episode card sit [gapPx] above the measured [controlBarHeightPx] while the
     * control bar is visible, and return to [baseBottomPx] when hidden.
     */
    fun computeSkipOverlayExtraLiftPx(
        controlsVisible: Boolean,
        controlBarHeightPx: Int,
        baseBottomPx: Int,
        gapPx: Int
    ): Int {
        if (!controlsVisible || controlBarHeightPx <= 0) return 0
        return (controlBarHeightPx + gapPx - baseBottomPx).coerceAtLeast(0)
    }

    /**
     * SubtitleView bottom padding fraction: keeps subtitles above the shorter control bar,
     * and raises them further when a skip pill/card is stacked just above it.
     */
    fun subtitleBottomPaddingFraction(
        controlsVisible: Boolean,
        hasVisibleSkipOverlay: Boolean,
        defaultFraction: Float,
        timingBarVisible: Boolean = false
    ): Float = when {
        // The line being timed must stay readable above the timing bar.
        timingBarVisible -> 0.35f
        !controlsVisible -> defaultFraction
        hasVisibleSkipOverlay -> 0.35f
        else -> 0.25f
    }
}
