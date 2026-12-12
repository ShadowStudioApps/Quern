package com.quern.app.data.servers

import androidx.room.withTransaction
import com.quern.app.data.local.QuernDatabase

internal suspend fun QuernDatabase.cleanStoredServerUrls() = withTransaction {
    // Let a failed server read abort the transaction and leave the migration pending.
    val servers = mediaServerDao()
    val configured = servers.getAll()
    val origins = configured.serverOrigins()
    val history = watchHistoryDao()
    for (row in history.getAllRows()) {
        val clean = row.copy(
            posterUrl = row.posterUrl.cleanServerUrl(row.contentId, origins),
            backdropUrl = row.backdropUrl.cleanServerUrl(row.contentId, origins),
            lastStreamUrl = row.lastStreamUrl.cleanServerUrl(row.contentId, origins)
        )
        if (row != clean) history.upsert(clean)
    }
    val favorites = favoriteDao()
    for (row in favorites.getAllRows()) {
        val clean = row.copy(
            posterUrl = row.posterUrl.cleanServerUrl(row.contentId, origins),
            backdropUrl = row.backdropUrl.cleanServerUrl(row.contentId, origins)
        )
        if (row != clean) favorites.upsert(clean)
    }
    for (row in configured) {
        val clean = ServerUrlSanitizer.strip(row.baseUrl)
        if (clean != row.baseUrl) servers.upsert(row.copy(baseUrl = clean))
    }
}
