package com.quern.app.data

import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.delay

/** When Play may start before every addon has answered. */
internal object PlayStartPolicy {
    const val GRACE_MS = 2_000L

    /** Longer wait for slower addons while the best source so far is not the preferred quality. */
    const val LOWER_QUALITY_GRACE_MS = 4_000L
    private const val POLL_MS = 100L

    fun alternatives(
        ranked: List<StreamSource>, chosenId: String, playingUrl: String?, failedIds: Set<String> = emptySet()
    ): List<StreamSource> = ranked.filter {
        it.id != chosenId && it.id !in failedIds && (it.url == null || it.url != playingUrl)
    }

    /**
     * The series' preferred addon while it has not answered yet, else null. Once it has, a better
     * quality from another addon may start early.
     */
    fun pendingAddon(preferredAddonId: String?, streams: List<StreamSource>): String? =
        preferredAddonId?.takeIf { id -> streams.none { it.addonId == id } }

    /**
     * Only a source that needs no debrid resolution (hash sources are cache-checked once every
     * addon is in), looks like a real file, and comes from the series' preferred addon if it has one.
     * With a source order set, [requiredSourceKey] is its first entry for this title and replaces
     * the series' addon.
     */
    fun canStartEarly(best: StreamSource?, preferredAddonId: String?, requiredSourceKey: String? = null): Boolean =
        best != null &&
            best.isDirectlyPlayable &&
            (best.sizeBytes != null || best.qualityBadges.isNotEmpty() || best.origin in HonestSourceInfo.serverOrigins) &&
            if (requiredSourceKey != null) {
                SourceOrder.keyOf(best) == requiredSourceKey
            } else {
                preferredAddonId == null || best.addonId == preferredAddonId
            }

    /** Returns once loading finished, or once an early start stayed possible for the grace period. */
    suspend fun await(
        finished: () -> Boolean,
        readyEarly: () -> Boolean,
        graceMs: Long = GRACE_MS,
        atPreferredQuality: () -> Boolean = { true },
        lowerQualityGraceMs: Long = LOWER_QUALITY_GRACE_MS,
        now: () -> Long = { System.nanoTime() / 1_000_000 }
    ) {
        var readySince: Long? = null
        while (!finished()) {
            if (readyEarly()) {
                val since = readySince ?: now().also { readySince = it }
                val grace = if (atPreferredQuality()) graceMs else lowerQualityGraceMs
                if (now() - since >= grace) return
            } else {
                readySince = null
            }
            delay(POLL_MS)
        }
    }
}
