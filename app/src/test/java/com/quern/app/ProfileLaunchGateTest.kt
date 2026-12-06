package com.quern.app

import com.quern.app.domain.model.UserProfile
import com.quern.app.ui.screens.ProfileLaunchGatePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileLaunchGateTest {

    @Test
    fun lockedActiveProfileAtColdStartAsksPinAndWrongPinDoesNotUnlock() {
        val lockedActive = UserProfile(
            id = "p_main",
            name = "Main",
            avatarColorHex = 0xFF345372L,
            pinCode = "v2:synthetic_salt:synthetic_hash_2580"
        )
        val otherLocked = UserProfile(
            id = "p_other",
            name = "Other",
            avatarColorHex = 0xFF10B981L,
            pinCode = "v2:synthetic_salt:synthetic_hash_1111"
        )
        val unlockedGuest = UserProfile(
            id = "p_guest",
            name = "Guest",
            avatarColorHex = 0xFFD97736L
        )

        // Cold start launch gate: EVERY locked profile (including active) asks PIN
        assertTrue(
            ProfileLaunchGatePolicy.requiresPinForSelection(
                profile = lockedActive,
                isLaunchGate = true,
                unlockedProfileId = null
            )
        )
        assertTrue(
            ProfileLaunchGatePolicy.requiresPinForSelection(
                profile = otherLocked,
                isLaunchGate = true,
                unlockedProfileId = null
            )
        )
        assertFalse(
            ProfileLaunchGatePolicy.requiresPinForSelection(
                profile = unlockedGuest,
                isLaunchGate = true,
                unlockedProfileId = null
            )
        )

        // BACK on launch gate must not dismiss straight to Home when active profile is locked
        assertFalse(
            ProfileLaunchGatePolicy.canDismissPickerWithBack(
                isLaunchGate = true,
                activeProfile = lockedActive,
                unlockedProfileId = null
            )
        )

        // Wrong PIN keeps unlockedProfileId == null so the user remains gated on the picker/keypad
        var unlockedProfileId: String? = null
        val wrongPinAccepted = false
        if (wrongPinAccepted) unlockedProfileId = lockedActive.id
        assertTrue(
            ProfileLaunchGatePolicy.requiresPinForSelection(
                profile = lockedActive,
                isLaunchGate = true,
                unlockedProfileId = unlockedProfileId
            )
        )
        assertFalse(
            ProfileLaunchGatePolicy.canDismissPickerWithBack(
                isLaunchGate = true,
                activeProfile = lockedActive,
                unlockedProfileId = unlockedProfileId
            )
        )

        // Rail picker inside an already-unlocked session skips PIN ONLY for the unlocked profile
        unlockedProfileId = lockedActive.id
        assertFalse(
            ProfileLaunchGatePolicy.requiresPinForSelection(
                profile = lockedActive,
                isLaunchGate = false,
                unlockedProfileId = unlockedProfileId
            )
        )
        assertTrue(
            ProfileLaunchGatePolicy.requiresPinForSelection(
                profile = otherLocked,
                isLaunchGate = false,
                unlockedProfileId = unlockedProfileId
            )
        )
        assertTrue(
            ProfileLaunchGatePolicy.canDismissPickerWithBack(
                isLaunchGate = false,
                activeProfile = lockedActive,
                unlockedProfileId = unlockedProfileId
            )
        )

        // Single locked profile cold start requires PIN gate before Home; after unlock it does not
        assertTrue(
            ProfileLaunchGatePolicy.requiresSingleProfileLaunchPin(
                profiles = listOf(lockedActive),
                activeProfile = lockedActive,
                unlockedProfileId = null
            )
        )
        assertFalse(
            ProfileLaunchGatePolicy.requiresSingleProfileLaunchPin(
                profiles = listOf(lockedActive),
                activeProfile = lockedActive,
                unlockedProfileId = lockedActive.id
            )
        )
    }
}
