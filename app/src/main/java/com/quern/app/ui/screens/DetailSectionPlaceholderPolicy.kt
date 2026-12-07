package com.quern.app.ui.screens

import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType

/**
 * Pure policy deciding when Details sections should reserve layout height with skeleton
 * placeholders so late-arriving Cast or "More like this" rows never jump the page,
 * and when a Series should show an empty/error Retry state instead of vanishing.
 */
object DetailSectionPlaceholderPolicy {

    /**
     * Reserve Cast row height while metadata is still loading and no cast names are present yet.
     * Once loading finishes, an empty cast collapses cleanly (focus sits on Play CTA above it).
     */
    fun shouldShowCastPlaceholder(isLoading: Boolean, cast: List<String>): Boolean =
        isLoading && cast.isEmpty()

    /**
     * Reserve "More like this" row height until the TMDB recommendations/similar request settles
     * (cached hits settle almost immediately; empty results collapse once loaded).
     */
    fun shouldShowMoreLikeThisPlaceholder(
        recommendationsLoaded: Boolean,
        recommendations: List<MediaItem>
    ): Boolean = !recommendationsLoaded && recommendations.isEmpty()

    /**
     * A series whose detail fetch finished with zero episodes must show a clear Retry state
     * instead of silently omitting the Episodes section.
     */
    fun shouldShowEpisodesEmptyRetry(
        type: MediaType,
        isLoading: Boolean,
        episodes: List<Episode>
    ): Boolean = type == MediaType.SERIES && !isLoading && episodes.isEmpty()
}
