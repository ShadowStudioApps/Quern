package com.quern.app.ui

sealed class DetailPlayerReturnTarget {
    data object PlayCta : DetailPlayerReturnTarget()
    data class Episode(val episodeId: String) : DetailPlayerReturnTarget()
}

enum class HiddenTabEnterAction {
    ALLOW_DEFAULT,
    REDIRECT_TO_DETAIL,
    CANCEL
}

enum class PlayerCloseRestoreTarget {
    DETAIL,
    TAB_CONTENT
}

/**
 * Pure policies for Details focus restoration after returning from playback and for blocking
 * focus on underlying screens (Home / Search / Library) while an overlay screen is shown.
 */
object DetailPlayerReturnPolicy {

    /**
     * Picks the Details control that should receive focus when the player closes:
     * - If playback started from an episode card and that episode is still present in the current
     *   season's episode list, focus that episode card.
     * - Otherwise focus the primary Play / Resume button.
     */
    fun resolveFocusTarget(
        playbackOriginEpisodeId: String?,
        visibleEpisodeIds: Collection<String>
    ): DetailPlayerReturnTarget {
        val epId = playbackOriginEpisodeId?.takeIf { it.isNotBlank() }
        return if (epId != null && epId in visibleEpisodeIds) {
            DetailPlayerReturnTarget.Episode(epId)
        } else {
            DetailPlayerReturnTarget.PlayCta
        }
    }

    /**
     * Underlying tab content (Home, Search, Library) may accept focus only when no overlay screen
     * (Details or Player) is covering it.
     */
    fun isUnderlyingTabFocusable(
        showingDetail: Boolean,
        showingPlayer: Boolean
    ): Boolean = !showingDetail && !showingPlayer

    /**
     * Determines what the underlying tab container's `focusProperties { enter = ... }` should
     * return. Returning [HiddenTabEnterAction.CANCEL] while Details is open can cancel the
     * framework's initial focus search for the entire window if nothing is focused yet, so we
     * redirect directly to Details' entry control whenever it is attached.
     */
    fun resolveHiddenTabEnterAction(
        tabFocusable: Boolean,
        showingDetail: Boolean,
        detailEntryAttached: Boolean
    ): HiddenTabEnterAction = when {
        tabFocusable -> HiddenTabEnterAction.ALLOW_DEFAULT
        showingDetail && detailEntryAttached -> HiddenTabEnterAction.REDIRECT_TO_DETAIL
        else -> HiddenTabEnterAction.CANCEL
    }

    /**
     * Determines which screen should restore focus when playback ends.
     */
    fun resolvePlayerCloseRestoreTarget(showingDetail: Boolean): PlayerCloseRestoreTarget =
        if (showingDetail) PlayerCloseRestoreTarget.DETAIL else PlayerCloseRestoreTarget.TAB_CONTENT

    /**
     * Home focus restore must wait until Home is actually visible and focusable so a pending
     * restore is never consumed and cleared while Details or Player covers Home.
     */
    fun shouldRunHomeRestore(
        isTv: Boolean,
        tabFocusable: Boolean,
        hasPendingRestore: Boolean
    ): Boolean = isTv && tabFocusable && hasPendingRestore

    /**
     * Safety net on Details: if a TV DPAD directional/action key arrives while nothing inside
     * Details holds focus, claim focus on the primary Play / Resume button.
     */
    fun shouldSafetyNetClaimDetailFocus(
        isTv: Boolean,
        detailHasFocus: Boolean,
        isDpadActionKey: Boolean
    ): Boolean = isTv && !detailHasFocus && isDpadActionKey
}
