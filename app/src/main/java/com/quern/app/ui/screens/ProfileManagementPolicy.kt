package com.quern.app.ui.screens

import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.UserProfile

internal enum class ProfileRowAction {
    EDIT_NAME,
    PICTURE,
    LOCK_TOGGLE,
    DELETE
}

internal enum class ProfileRowButtonTier {
    LABELED,
    ICON_ONLY
}

internal object ProfileManagementPolicy {

    const val PROFILE_AVATAR_DP = 48f
    const val PROFILE_NAME_MIN_DP = 72f
    const val PROFILE_ROW_HORIZONTAL_PADDING_DP = 24f
    const val PROFILE_AVATAR_TO_NAME_GAP_DP = 12f
    const val PROFILE_NAME_TO_BUTTONS_GAP_DP = 10f
    const val PROFILE_BUTTON_GAP_DP = 8f

    /**
     * Computes the total horizontal width required to render a labelled profile row
     * with [columnWidthsDp] aligned across all rows and at least [nameMinWidthDp] for the name.
     */
    fun requiredLabeledRowWidthDp(
        columnWidthsDp: List<Float>,
        avatarWidthDp: Float = PROFILE_AVATAR_DP,
        nameMinWidthDp: Float = PROFILE_NAME_MIN_DP,
        rowHorizontalPaddingDp: Float = PROFILE_ROW_HORIZONTAL_PADDING_DP,
        avatarToNameGapDp: Float = PROFILE_AVATAR_TO_NAME_GAP_DP,
        nameToButtonsGapDp: Float = PROFILE_NAME_TO_BUTTONS_GAP_DP,
        buttonGapDp: Float = PROFILE_BUTTON_GAP_DP
    ): Float {
        val gaps = buttonGapDp * (columnWidthsDp.size - 1).coerceAtLeast(0)
        return avatarWidthDp +
            avatarToNameGapDp +
            nameMinWidthDp +
            nameToButtonsGapDp +
            rowHorizontalPaddingDp +
            columnWidthsDp.sum() +
            gaps
    }

    /**
     * Chooses [ProfileRowButtonTier.LABELED] when the measured column widths plus avatar,
     * minimum name width, padding and gaps fit inside [availableWidthDp]; otherwise falls back
     * to [ProfileRowButtonTier.ICON_ONLY] so profile names never collapse.
     */
    fun chooseRowButtonTier(
        availableWidthDp: Float,
        columnWidthsDp: List<Float>,
        avatarWidthDp: Float = PROFILE_AVATAR_DP,
        nameMinWidthDp: Float = PROFILE_NAME_MIN_DP,
        rowHorizontalPaddingDp: Float = PROFILE_ROW_HORIZONTAL_PADDING_DP,
        avatarToNameGapDp: Float = PROFILE_AVATAR_TO_NAME_GAP_DP,
        nameToButtonsGapDp: Float = PROFILE_NAME_TO_BUTTONS_GAP_DP,
        buttonGapDp: Float = PROFILE_BUTTON_GAP_DP
    ): ProfileRowButtonTier {
        val needed = requiredLabeledRowWidthDp(
            columnWidthsDp = columnWidthsDp,
            avatarWidthDp = avatarWidthDp,
            nameMinWidthDp = nameMinWidthDp,
            rowHorizontalPaddingDp = rowHorizontalPaddingDp,
            avatarToNameGapDp = avatarToNameGapDp,
            nameToButtonsGapDp = nameToButtonsGapDp,
            buttonGapDp = buttonGapDp
        )
        return if (needed <= availableWidthDp) ProfileRowButtonTier.LABELED else ProfileRowButtonTier.ICON_ONLY
    }

    /**
     * The first profile in [profiles] is the account's main profile.
     * No extra persisted field or sync change is needed.
     */
    fun isMainProfile(profiles: List<UserProfile>, profileId: String): Boolean =
        profiles.firstOrNull()?.id == profileId

    /**
     * Main profile can never be deleted, nor can the last remaining profile.
     */
    fun canDeleteProfile(profiles: List<UserProfile>, profileId: String): Boolean =
        profiles.size > 1 && !isMainProfile(profiles, profileId)

    /**
     * Deletes [profileId] only when [canDeleteProfile] allows it.
     * Preserves the main profile at index 0 and falls back [AppSettings.activeProfileId]
     * to the main profile if the deleted profile was active.
     */
    fun deleteProfileSafely(settings: AppSettings, profileId: String): AppSettings {
        if (!canDeleteProfile(settings.profiles, profileId)) return settings
        val remaining = settings.profiles.filterNot { it.id == profileId }
        if (remaining.isEmpty()) return settings
        val nextActive = if (settings.activeProfileId == profileId) {
            remaining.first().id
        } else {
            settings.activeProfileId
        }
        return settings.copy(profiles = remaining, activeProfileId = nextActive)
    }

    /**
     * Pane entry action for the Profile section when moving RIGHT from the group rail:
     * always lands on a safe action (Edit name), never Lock/Unlock or Delete.
     */
    fun paneEntryAction(profiles: List<UserProfile>): ProfileRowAction? =
        if (profiles.isEmpty()) null else ProfileRowAction.EDIT_NAME

    fun isDestructiveAction(action: ProfileRowAction): Boolean =
        action == ProfileRowAction.DELETE
}
