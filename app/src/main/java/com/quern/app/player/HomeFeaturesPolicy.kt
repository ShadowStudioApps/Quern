package com.quern.app.player

/**
 * Pure policy helpers for Step 8 home features:
 * - Watch Together: syncs watch progress across multiple household profiles simultaneously.
 * - Finish Episode & Stop: suppresses auto-play next and exits cleanly at the end of the episode.
 */
object HomeFeaturesPolicy {

    /**
     * Returns the ordered, deduplicated list of profile IDs that should receive watch progress
     * updates: always starts with [activeProfileId], followed by any valid companion profiles
     * present in [allProfileIds].
     */
    fun resolveWatchTogetherProfileIds(
        activeProfileId: String,
        companionProfileIds: Set<String>,
        allProfileIds: Set<String>
    ): List<String> {
        val active = activeProfileId.trim()
        val result = LinkedHashSet<String>()
        if (active.isNotEmpty()) result += active
        companionProfileIds.forEach { id ->
            val clean = id.trim()
            if (clean.isNotEmpty() && clean != active && clean in allProfileIds) {
                result += clean
            }
        }
        return result.toList()
    }

    /**
     * Toggles [targetProfileId] in [currentCompanions], ignoring [activeProfileId]
     * (the active profile is always included).
     */
    fun toggleCompanionProfile(
        activeProfileId: String,
        currentCompanions: Set<String>,
        targetProfileId: String
    ): Set<String> {
        val clean = targetProfileId.trim()
        if (clean.isEmpty() || clean == activeProfileId.trim()) return currentCompanions
        return if (clean in currentCompanions) currentCompanions - clean else currentCompanions + clean
    }

    /**
     * Decides whether the player should auto-play the next episode when the current episode ends
     * or reaches its outro countdown.
     */
    fun shouldAutoPlayNextEpisode(
        autoPlaySettingEnabled: Boolean,
        hasNextEpisode: Boolean,
        nextEpisodeCancelled: Boolean,
        finishEpisodeAndStop: Boolean
    ): Boolean {
        if (finishEpisodeAndStop) return false
        return autoPlaySettingEnabled && hasNextEpisode && !nextEpisodeCancelled
    }
}
