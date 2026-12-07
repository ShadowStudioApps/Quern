package com.quern.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileSwitchNavigationPolicyTest {

    @Test
    fun `switching to a different profile resets navigation to Home`() {
        assertTrue(
            ProfileSwitchNavigationPolicy.shouldResetNavigationOnProfileChosen(
                chosenProfileId = "profile_b",
                activeProfileId = "profile_a"
            )
        )
    }

    @Test
    fun `choosing the same profile keeps current tab and Details for crash recovery`() {
        assertFalse(
            ProfileSwitchNavigationPolicy.shouldResetNavigationOnProfileChosen(
                chosenProfileId = "profile_a",
                activeProfileId = "profile_a"
            )
        )
    }

    @Test
    fun `creating a new profile resets navigation to Home`() {
        assertTrue(ProfileSwitchNavigationPolicy.shouldResetNavigationOnProfileCreated())
    }
}
