package com.quern.app.ui

/**
 * Pure policy for deciding whether choosing or creating a profile should reset app navigation
 * (close Details, clear Details back stack, return to Home).
 *
 * Crash-recovery rule (CLAUDE.md): selecting the already-active profile in the launch picker
 * must keep the restored tab and Details state untouched.
 */
object ProfileSwitchNavigationPolicy {
    fun shouldResetNavigationOnProfileChosen(
        chosenProfileId: String,
        activeProfileId: String
    ): Boolean = chosenProfileId != activeProfileId

    fun shouldResetNavigationOnProfileCreated(): Boolean = true
}
