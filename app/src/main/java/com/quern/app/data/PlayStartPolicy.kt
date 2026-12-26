package com.quern.app.data

import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.delay

/** When Play may start before every addon has answered. */
internal object PlayStartPolicy {
    const val GRACE_MS = 2_000L
    private const val POLL_MS = 100L

    private val serverOrigins = setOf(
        SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV
    )

    /**
     * Only a source that needs no debrid resolution (hash sources are cache-checked once every
     * addon is in), looks like a real file, and comes from the series' preferred addon if it has one.
     */
    fun canStartEarly(best: StreamSource?, preferredAddonId: String?): Boolean =
        best != null &&
            best.isDirectlyPlayable &&
            (best.sizeBytes != null || best.qualityBadges.isNotEmpty() || best.origin in serverOrigins) &&
            (preferredAddonId == null || best.addonId == preferredAddonId)

    /** Returns once loading finished, or once an early start stayed possible for the grace period. */
    suspend fun await(
        finished: () -> Boolean,
        readyEarly: () -> Boolean,
        graceMs: Long = GRACE_MS,
        now: () -> Long = { System.nanoTime() / 1_000_000 }
    ) {
        var readySince: Long? = null
        while (!finished()) {
            if (readyEarly()) {
                val since = readySince ?: now().also { readySince = it }
                if (now() - since >= graceMs) return
            } else {
                readySince = null
            }
            delay(POLL_MS)
        }
    }
}
