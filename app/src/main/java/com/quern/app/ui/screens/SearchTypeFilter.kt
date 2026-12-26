package com.quern.app.ui.screens

import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType

/** Search results can be narrowed to movies or series on the device; the search itself is unchanged. */
internal enum class SearchTypeFilter(val type: MediaType?) {
    ALL(null), MOVIES(MediaType.MOVIE), SERIES(MediaType.SERIES);

    /**
     * A custom-type title (e.g. anime) does not say whether it is a movie or a series until its
     * details load, so it is listed under both rather than hidden.
     */
    fun apply(results: List<MediaItem>): List<MediaItem> =
        if (type == null) results else results.filter { it.type == type || it.rawType != null }
}
