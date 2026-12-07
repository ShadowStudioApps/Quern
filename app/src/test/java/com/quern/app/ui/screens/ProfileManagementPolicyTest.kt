package com.quern.app.ui.screens

import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileManagementPolicyTest {

    private val mainProfile = UserProfile(id = "p_main", name = "Shadow", avatarColorHex = 0xFF6366F1)
    private val secondProfile = UserProfile(id = "p_second", name = "MJ", avatarColorHex = 0xFF10B981)
    private val thirdProfile = UserProfile(id = "p_third", name = "Guest", avatarColorHex = 0xFFF59E0B)

    @Test
    fun firstProfileIsMainAndCannotBeDeleted() {
        val settings = AppSettings(
            profiles = listOf(mainProfile, secondProfile),
            activeProfileId = mainProfile.id
        )

        assertTrue(ProfileManagementPolicy.isMainProfile(settings.profiles, mainProfile.id))
        assertFalse(ProfileManagementPolicy.isMainProfile(settings.profiles, secondProfile.id))
        assertFalse(ProfileManagementPolicy.canDeleteProfile(settings.profiles, mainProfile.id))
        assertTrue(ProfileManagementPolicy.canDeleteProfile(settings.profiles, secondProfile.id))

        val afterAttempt = ProfileManagementPolicy.deleteProfileSafely(settings, mainProfile.id)
        assertEquals(settings.profiles, afterAttempt.profiles)
        assertEquals(mainProfile.id, afterAttempt.activeProfileId)
    }

    @Test
    fun deletingNonMainProfileKeepsMainProfileFirstAndUpdatesActiveId() {
        val settings = AppSettings(
            profiles = listOf(mainProfile, secondProfile, thirdProfile),
            activeProfileId = secondProfile.id
        )

        val afterDeletingActive = ProfileManagementPolicy.deleteProfileSafely(settings, secondProfile.id)
        assertEquals(listOf(mainProfile, thirdProfile), afterDeletingActive.profiles)
        assertEquals(mainProfile.id, afterDeletingActive.profiles.first().id)
        assertEquals(mainProfile.id, afterDeletingActive.activeProfileId)

        val afterDeletingInactive = ProfileManagementPolicy.deleteProfileSafely(afterDeletingActive, thirdProfile.id)
        assertEquals(listOf(mainProfile), afterDeletingInactive.profiles)
        assertEquals(mainProfile.id, afterDeletingInactive.activeProfileId)
        assertFalse(ProfileManagementPolicy.canDeleteProfile(afterDeletingInactive.profiles, mainProfile.id))
    }

    @Test
    fun paneEntryActionNeverResolvesToDestructiveOrLockAction() {
        assertNull(ProfileManagementPolicy.paneEntryAction(emptyList()))

        val entry = ProfileManagementPolicy.paneEntryAction(listOf(mainProfile, secondProfile))
        assertEquals(ProfileRowAction.EDIT_NAME, entry)
        assertFalse(ProfileManagementPolicy.isDestructiveAction(entry!!))
        assertFalse(entry == ProfileRowAction.LOCK_TOGGLE)
        assertFalse(entry == ProfileRowAction.DELETE)
    }

    @Test
    fun rowButtonTierChoosesLabeledWhenMeasuredColumnsFitAndIconOnlyWhenNarrow() {
        // Representative measured widths for English at 100% scale with theme serif style + 4dp slack:
        // Edit name (110), Picture (93), Lock/Unlock (92), Delete (89)
        val englishCols = listOf(110f, 93f, 92f, 89f)
        val required = ProfileManagementPolicy.requiredLabeledRowWidthDp(englishCols)
        // 48 (avatar) + 12 + 72 (nameMin) + 10 + 24 (padding) + 384 (cols) + 24 (3*8 gaps) = 574f
        assertEquals(574f, required, 0.01f)

        // TV with collapsed sidebar (~576 dp available row width) -> LABELED
        assertEquals(
            ProfileRowButtonTier.LABELED,
            ProfileManagementPolicy.chooseRowButtonTier(availableWidthDp = 576f, columnWidthsDp = englishCols)
        )
        // Exact boundary -> LABELED
        assertEquals(
            ProfileRowButtonTier.LABELED,
            ProfileManagementPolicy.chooseRowButtonTier(availableWidthDp = 574f, columnWidthsDp = englishCols)
        )
        // 1 dp narrower than full unclipped labels -> ICON_ONLY (never truncated labels)
        assertEquals(
            ProfileRowButtonTier.ICON_ONLY,
            ProfileManagementPolicy.chooseRowButtonTier(availableWidthDp = 573f, columnWidthsDp = englishCols)
        )
        // TV with expanded sidebar (~498 dp available row width) -> ICON_ONLY
        assertEquals(
            ProfileRowButtonTier.ICON_ONLY,
            ProfileManagementPolicy.chooseRowButtonTier(availableWidthDp = 498f, columnWidthsDp = englishCols)
        )
    }
}
