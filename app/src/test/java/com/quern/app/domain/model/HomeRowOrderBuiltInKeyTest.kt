package com.quern.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRowOrderBuiltInKeyTest {

    @Test
    fun builtInTmdbKeyDoesNotAddTmdbRowsToDefaultHomeRowDescriptors() {
        val builtInOnly = TmdbConfig(
            apiKey = "built-in-key",
            isUsingBuiltInKey = true
        )
        val rows = buildDefaultHomeRowDescriptors(
            addons = emptyList(),
            mediaServers = emptyList(),
            tmdbConfig = builtInOnly,
            hiddenCatalogKeys = emptySet()
        )
        assertTrue(rows.none { it.key.startsWith("tmdb_") })
    }

    @Test
    fun userTmdbKeyAddsAllThreeTmdbRowsToDefaultHomeRowDescriptors() {
        val userKey = TmdbConfig(
            apiKey = "user-personal-key",
            isUsingBuiltInKey = false
        )
        val rows = buildDefaultHomeRowDescriptors(
            addons = emptyList(),
            mediaServers = emptyList(),
            tmdbConfig = userKey,
            hiddenCatalogKeys = emptySet()
        )
        assertEquals(3, rows.count { it.key.startsWith("tmdb_") })
    }
}
