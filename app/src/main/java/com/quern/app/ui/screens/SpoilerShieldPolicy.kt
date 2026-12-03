package com.quern.app.ui.screens

/**
 * Pure policy for episode Spoiler Shield:
 * When enabled, unwatched episodes mask their thumbnail and title/overview so plot twists
 * are never spoiled before the user watches the episode.
 */
object SpoilerShieldPolicy {

    fun shouldMaskEpisode(
        hideSpoilers: Boolean,
        episodeId: String,
        watchedEpisodeIds: Set<String>
    ): Boolean {
        if (!hideSpoilers) return false
        val clean = episodeId.trim()
        if (clean.isEmpty()) return true
        return clean !in watchedEpisodeIds
    }

    fun safeEpisodeTitle(
        hideSpoilers: Boolean,
        episodeId: String,
        episodeNumber: Int,
        originalTitle: String,
        watchedEpisodeIds: Set<String>,
        isArabic: Boolean
    ): String {
        if (!shouldMaskEpisode(hideSpoilers, episodeId, watchedEpisodeIds)) {
            return originalTitle
        }
        return if (isArabic) "الحلقة $episodeNumber" else "Episode $episodeNumber"
    }
}
