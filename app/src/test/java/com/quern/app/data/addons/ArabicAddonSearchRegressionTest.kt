package com.quern.app.data.addons

import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.CatalogDefinition
import com.quern.app.domain.model.CatalogExtra
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.ui.SearchSessionCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList

class ArabicAddonSearchRegressionTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val syntheticBaseUrl = "https://synthetic-addon.invalid"

    private val addon = InstalledAddon(
        manifestUrl = "$syntheticBaseUrl/manifest.json",
        baseUrl = syntheticBaseUrl,
        manifest = AddonManifest(
            id = "org.example.synthetic.arabic",
            name = "Synthetic Arabic Catalog",
            version = "1.0.0",
            catalogs = listOf(
                CatalogDefinition(
                    type = "movie",
                    id = "arabic_movies",
                    name = "Arabic Movies",
                    extra = listOf(CatalogExtra(name = "search"))
                )
            )
        ),
        enabled = true
    )

    private fun decodeSearchParam(encodedPath: String): String {
        val raw = encodedPath.substringAfter("search=", "").substringBefore(".json").substringBefore("&")
        return URLDecoder.decode(raw, "UTF-8")
    }

    private fun buildClient(handler: (decodedQuery: String) -> String): StremioAddonClient {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val q = decodeSearchParam(req.url.encodedPath)
                val body = handler(q).toResponseBody("application/json".toMediaType())
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            })
            .build()
        return StremioAddonClient(okHttp, json)
    }

    @Test
    fun arabicQuerySendsOriginalFirstAndRecoversAddonOnlyTitleViaNormalizedFallback() = runBlocking {
        val receivedQueries = CopyOnWriteArrayList<String>()
        val client = buildClient { q ->
            receivedQueries.add(q)
            when (q) {
                "ألف" -> """{"metas":[]}"""
                "الف" -> """{"metas":[{"id":"syn_ar_1","type":"movie","name":"الف مبروك","releaseInfo":"2020"}]}"""
                else -> """{"metas":[]}"""
            }
        }

        val results = AddonRepository.searchAddonCatalogs(
            enabledAddons = listOf(addon),
            query = "ألف",
            client = client
        )

        // Original query sent first, normalized fallback second
        assertEquals(listOf("ألف", "الف"), receivedQueries)
        assertEquals(listOf("syn_ar_1"), results.map { it.id })
        assertEquals(listOf("الف مبروك"), results.map { it.title })
    }

    @Test
    fun otherSourceResultsDoNotSuppressAddonNormalizedFallback() = runBlocking {
        val receivedQueries = CopyOnWriteArrayList<String>()
        val client = buildClient { q ->
            receivedQueries.add(q)
            when (q) {
                "ألف" -> """{"metas":[]}"""
                "الف" -> """{"metas":[{"id":"addon_only_1","type":"movie","name":"الف ليلة","releaseInfo":"2021"}]}"""
                else -> """{"metas":[]}"""
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val coordinator = SearchSessionCoordinator(initialProfileId = "adult", initialIsKids = false)
            coordinator.updateQuery("ألف")
            coordinator.performRegularSearch(
                scope = scope,
                isResetPending = false,
                fetchRemote = { q, _ ->
                    val tmdbResults = listOf(
                        MediaItem(
                            id = "tmdb_100",
                            title = "ألف شمس",
                            type = MediaType.MOVIE,
                            origin = SourceOrigin.TMDB
                        )
                    )
                    val addonResults = AddonRepository.searchAddonCatalogs(
                        enabledAddons = listOf(addon),
                        query = q,
                        client = client
                    )
                    (tmdbResults + addonResults).distinctBy { "${it.origin}_${it.type}_${it.id}" }
                },
                fetchLocalArabicMatches = { emptyList() }
            )
            coordinator.isSearching.first { !it }

            assertEquals(listOf("ألف", "الف"), receivedQueries)
            assertEquals(listOf("tmdb_100", "addon_only_1"), coordinator.searchResults.value.map { it.id })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun deduplicatesResultsWhilePreservingExactMatchOrdering() = runBlocking {
        val client = buildClient { q ->
            when (q) {
                "ألف" -> """
                    {"metas":[
                      {"id":"exact_1","type":"movie","name":"ألف ليلة"},
                      {"id":"exact_2","type":"movie","name":"ألف حكاية"}
                    ]}
                """.trimIndent()
                "الف" -> """
                    {"metas":[
                      {"id":"exact_2","type":"movie","name":"ألف حكاية"},
                      {"id":"fallback_only","type":"movie","name":"الف مبروك"},
                      {"id":"exact_1","type":"movie","name":"ألف ليلة"}
                    ]}
                """.trimIndent()
                else -> """{"metas":[]}"""
            }
        }

        val results = AddonRepository.searchAddonCatalogs(
            enabledAddons = listOf(addon),
            query = "ألف",
            client = client
        )

        assertEquals(listOf("exact_1", "exact_2", "fallback_only"), results.map { it.id })
    }

    @Test
    fun englishAndAlreadyNormalizedArabicQueriesAvoidExtraRequests() = runBlocking {
        val receivedQueries = CopyOnWriteArrayList<String>()
        val client = buildClient { q ->
            receivedQueries.add(q)
            """{"metas":[{"id":"m1","type":"movie","name":"Matrix"}]}"""
        }

        assertNull(DiscoveryAndLanguageHelper.normalizedArabicFallbackQuery("Matrix"))
        assertNull(DiscoveryAndLanguageHelper.normalizedArabicFallbackQuery("الف"))

        AddonRepository.searchAddonCatalogs(listOf(addon), "Matrix", client)
        assertEquals(listOf("Matrix"), receivedQueries)

        receivedQueries.clear()
        AddonRepository.searchAddonCatalogs(listOf(addon), "الف", client)
        assertEquals(listOf("الف"), receivedQueries)
    }

    @Test
    fun kidsFilteringStillAppliesToNormalizedFallbackResults() = runBlocking {
        val client = buildClient { q ->
            when (q) {
                "ألف" -> """{"metas":[]}"""
                "الف" -> """
                    {"metas":[
                      {"id":"kids_safe_fb","type":"movie","name":"الف مغامرة","certification":"G","genres":["Family"]},
                      {"id":"adult_fb","type":"movie","name":"الف جريمة","certification":"R","genres":["Crime"]},
                      {"id":"unrated_fb","type":"movie","name":"الف سر","genres":["Drama"]}
                    ]}
                """.trimIndent()
                else -> """{"metas":[]}"""
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val kidsCoordinator = SearchSessionCoordinator(initialProfileId = "kids", initialIsKids = true)
            kidsCoordinator.updateQuery("ألف")
            kidsCoordinator.performRegularSearch(
                scope = scope,
                isResetPending = false,
                fetchRemote = { q, _ -> AddonRepository.searchAddonCatalogs(listOf(addon), q, client) },
                fetchLocalArabicMatches = { emptyList() }
            )
            kidsCoordinator.isSearching.first { !it }
            assertEquals(listOf("kids_safe_fb"), kidsCoordinator.searchResults.value.map { it.id })

            val standardCoordinator = SearchSessionCoordinator(initialProfileId = "standard", initialIsKids = false)
            standardCoordinator.updateQuery("ألف")
            standardCoordinator.performRegularSearch(
                scope = scope,
                isResetPending = false,
                fetchRemote = { q, _ -> AddonRepository.searchAddonCatalogs(listOf(addon), q, client) },
                fetchLocalArabicMatches = { emptyList() }
            )
            standardCoordinator.isSearching.first { !it }
            assertEquals(
                listOf("kids_safe_fb", "adult_fb", "unrated_fb"),
                standardCoordinator.searchResults.value.map { it.id }
            )
        } finally {
            scope.cancel()
        }
    }
}
