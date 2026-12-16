package com.quern.app.ui

import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.data.PosterArtworkResolver
import com.quern.app.data.runSuspendCatching
import com.quern.app.domain.model.MediaItem
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed class SearchSourceResult {
    data class Success(
        val items: List<MediaItem>,
        val hadFailure: Boolean = false
    ) : SearchSourceResult()
    data object Failure : SearchSourceResult()
    data object Skipped : SearchSourceResult()
}

/**
 * Coordinates regular (instant + submitted) and actor search state across profile switches.
 * Guarantees:
 * - Instant search debounces typing (~250 ms), cancels superseded queries, and never lets an older
 *   result overwrite a newer query.
 * - Keeps previous results on screen until the first titles for the new query arrive (never blanks
 *   the grid between letters); clearing the field clears results immediately.
 * - Streams each source (media servers, TMDB, addons) as soon as it answers so a blocked source
 *   never holds back fast ones.
 * - Caches the last 20 finished queries in memory so deleting a letter shows results immediately;
 *   cache clears on profile, addon, server, or account changes.
 * - While focus is in the search field, ranks prefix matches -> word-prefix matches -> rest.
 *   Once focus is in the grid, only appends new items so cards never shift under focus.
 * - Tracks `completedQuery` and `searchError` so "No results" never appears before a search for
 *   that exact text finishes, and all-source failures show a connection error + Retry.
 */
class SearchSessionCoordinator(
    initialProfileId: String
) {
    data class SearchProfileContext(
        val profileId: String
    )

    @Volatile
    private var currentContext = SearchProfileContext(
        profileId = initialProfileId.ifBlank { "default" }
    )
    private val generation = AtomicLong(0L)
    private var searchJob: Job? = null
    private val gridHasFocus = AtomicBoolean(false)

    // LRU cache of the last 20 finished queries (key = normalized lowercase trimmed query).
    private val queryCache = object : LinkedHashMap<String, List<MediaItem>>(MAX_CACHED_QUERIES + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MediaItem>>?): Boolean =
            size > MAX_CACHED_QUERIES
    }

    private val _personSearchTitle = MutableStateFlow<String?>(null)
    val personSearchTitle: StateFlow<String?> = _personSearchTitle.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<MediaItem>>(emptyList())
    val searchResults: StateFlow<List<MediaItem>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _completedQuery = MutableStateFlow<String?>(null)
    val completedQuery: StateFlow<String?> = _completedQuery.asStateFlow()

    private val _searchError = MutableStateFlow(false)
    val searchError: StateFlow<Boolean> = _searchError.asStateFlow()

    fun setGridHasFocus(focused: Boolean) {
        gridHasFocus.set(focused)
    }

    @Synchronized
    fun clearCache() {
        queryCache.clear()
    }

    @Synchronized
    fun onProfileChanged(profileId: String): Boolean {
        val next = SearchProfileContext(
            profileId = profileId.ifBlank { "default" }
        )
        if (next == currentContext) return false
        currentContext = next
        queryCache.clear()
        generation.incrementAndGet()
        searchJob?.cancel()
        searchJob = null
        _personSearchTitle.value = null
        _searchQuery.value = ""
        _searchResults.value = emptyList()
        _isSearching.value = false
        _completedQuery.value = null
        _searchError.value = false
        return true
    }

    @Synchronized
    fun resetAll() {
        queryCache.clear()
        generation.incrementAndGet()
        searchJob?.cancel()
        searchJob = null
        _personSearchTitle.value = null
        _searchQuery.value = ""
        _searchResults.value = emptyList()
        _isSearching.value = false
        _completedQuery.value = null
        _searchError.value = false
    }

    @Synchronized
    fun updateQuery(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            generation.incrementAndGet()
            searchJob?.cancel()
            searchJob = null
            _personSearchTitle.value = null
            _searchResults.value = emptyList()
            _isSearching.value = false
            _completedQuery.value = null
            _searchError.value = false
        } else {
            _searchError.value = false
        }
    }

    /**
     * Runs an instant (debounced) or immediate (submitted) streaming multi-source search.
     * Each source delivers its results as soon as it answers; fast sources never wait on slow ones.
     */
    fun performStreamingSearch(
        scope: CoroutineScope,
        query: String = _searchQuery.value,
        isResetPending: Boolean,
        immediate: Boolean,
        forceRefresh: Boolean = false,
        debounceMs: Long = INSTANT_DEBOUNCE_MS,
        hasServersOrTmdb: Boolean = true,
        fetchServers: suspend (query: String) -> SearchSourceResult = { SearchSourceResult.Skipped },
        fetchTmdb: suspend (query: String) -> SearchSourceResult = { SearchSourceResult.Skipped },
        fetchAddons: suspend (query: String) -> SearchSourceResult = { SearchSourceResult.Skipped },
        fetchServersStreaming: (suspend (query: String, onPartial: (List<MediaItem>) -> Unit) -> SearchSourceResult)? = null,
        fetchAddonsStreaming: (suspend (query: String, onPartial: (List<MediaItem>) -> Unit) -> SearchSourceResult)? = null,
        fetchLocalArabicMatches: (query: String) -> List<MediaItem> = { emptyList() }
    ) {
        if (isResetPending) return
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            updateQuery("")
            return
        }

        val cacheKey = trimmed.lowercase()
        val cachedHit = synchronized(this) {
            searchJob?.cancel()
            searchJob = null
            val nextTicket = generation.incrementAndGet()
            _personSearchTitle.value = null
            if (!forceRefresh) {
                val cached = queryCache[cacheKey]
                if (cached != null) {
                    _searchResults.value = if (gridHasFocus.get()) {
                        cached
                    } else {
                        rankAndMerge(emptyList(), cached, trimmed, appendOnly = false)
                    }
                    _completedQuery.value = trimmed
                    _searchError.value = false
                    _isSearching.value = false
                    return@synchronized Triple(nextTicket, currentContext, true)
                }
            }
            _searchError.value = false
            // Keep existing results on screen until the first titles for this query arrive!
            _isSearching.value = true
            Triple(nextTicket, currentContext, false)
        }
        if (cachedHit.third) return

        val ticket = cachedHit.first
        val snapshot = cachedHit.second
        val includeAddons = shouldQueryAddons(trimmed, hasServersOrTmdb)

        val launched = scope.launch {
            try {
                if (!immediate && debounceMs > 0L) {
                    delay(debounceMs)
                }
                if (!isTicketValid(ticket, snapshot) || !isActive) return@launch

                val mergeLock = Any()
                var accumulated = emptyList<MediaItem>()
                var anySourceSucceeded = false
                var anySourceFailed = false
                var hasPublishedForQuery = false

                fun mergeAndPublish(items: List<MediaItem>) {
                    if (items.isEmpty()) return
                    val appendOnly = hasPublishedForQuery && gridHasFocus.get()
                    val enriched = PosterArtworkResolver.enrichMediaItems(items)
                    accumulated = rankAndMerge(
                        existing = accumulated,
                        incoming = enriched,
                        query = trimmed,
                        appendOnly = appendOnly
                    )
                    hasPublishedForQuery = true
                    synchronized(this@SearchSessionCoordinator) {
                        if (isTicketValid(ticket, snapshot) && isActive) {
                            _searchResults.value = accumulated
                            _searchError.value = false
                        }
                    }
                }

                fun deliverPartial(items: List<MediaItem>) {
                    if (!isTicketValid(ticket, snapshot) || !isActive) return
                    synchronized(mergeLock) {
                        if (!isTicketValid(ticket, snapshot) || !isActive) return
                        anySourceSucceeded = true
                        mergeAndPublish(items)
                    }
                }

                fun deliverSource(result: SearchSourceResult, isLocal: Boolean = false) {
                    if (!isTicketValid(ticket, snapshot) || !isActive) return
                    synchronized(mergeLock) {
                        if (!isTicketValid(ticket, snapshot) || !isActive) return
                        when (result) {
                            is SearchSourceResult.Skipped -> return
                            is SearchSourceResult.Failure -> {
                                if (!isLocal) anySourceFailed = true
                                return
                            }
                            is SearchSourceResult.Success -> {
                                if (!isLocal) {
                                    anySourceSucceeded = true
                                    if (result.hadFailure) anySourceFailed = true
                                }
                                mergeAndPublish(result.items)
                            }
                        }
                    }
                }

                // Local Arabic matches arrive immediately (never count as a remote network success alone
                // if all remote sources fail, unless local items were found).
                val localMatches = if (DiscoveryAndLanguageHelper.containsArabic(trimmed)) {
                    runCatching { fetchLocalArabicMatches(trimmed) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                if (localMatches.isNotEmpty()) {
                    deliverSource(SearchSourceResult.Success(localMatches), isLocal = true)
                }

                // Run enabled sources concurrently; each streams its results immediately upon arrival.
                coroutineScope {
                    launch {
                        val res = runSuspendCatching {
                            if (fetchServersStreaming != null) {
                                fetchServersStreaming(trimmed) { partial -> deliverPartial(partial) }
                            } else {
                                fetchServers(trimmed)
                            }
                        }.getOrDefault(SearchSourceResult.Failure)
                        deliverSource(res)
                    }
                    launch {
                        val res = runSuspendCatching { fetchTmdb(trimmed) }
                            .getOrDefault(SearchSourceResult.Failure)
                        deliverSource(res)
                    }
                    if (includeAddons) {
                        launch {
                            val res = runSuspendCatching {
                                if (fetchAddonsStreaming != null) {
                                    fetchAddonsStreaming(trimmed) { partial -> deliverPartial(partial) }
                                } else {
                                    fetchAddons(trimmed)
                                }
                            }.getOrDefault(SearchSourceResult.Failure)
                            deliverSource(res)
                        }
                    }
                }

                if (!isTicketValid(ticket, snapshot) || !isActive) return@launch

                synchronized(this@SearchSessionCoordinator) {
                    if (!isTicketValid(ticket, snapshot) || !isActive) return@synchronized
                    val finalItems = synchronized(mergeLock) { accumulated }
                    val succeeded = synchronized(mergeLock) { anySourceSucceeded }
                    val failed = synchronized(mergeLock) { anySourceFailed }
                    _completedQuery.value = trimmed
                    _isSearching.value = false
                    if (succeeded || finalItems.isNotEmpty()) {
                        _searchResults.value = finalItems
                        _searchError.value = false
                        // Only cache when EVERY running source succeeded (never remember incomplete results).
                        if (!failed) {
                            queryCache[cacheKey] = finalItems
                        }
                    } else {
                        // Every remote source that ran failed or timed out, and nothing loaded.
                        _searchResults.value = emptyList()
                        _searchError.value = true
                    }
                }
            } finally {
                synchronized(this@SearchSessionCoordinator) {
                    if (generation.get() == ticket) {
                        _isSearching.value = false
                    }
                }
            }
        }

        synchronized(this) {
            if (generation.get() == ticket) {
                searchJob = launched
            } else {
                launched.cancel()
            }
        }
    }

    /**
     * Legacy single-callback entry point kept for existing callers and unit tests.
     */
    fun performRegularSearch(
        scope: CoroutineScope,
        isResetPending: Boolean,
        fetchRemote: suspend (query: String) -> List<MediaItem>,
        fetchLocalArabicMatches: (query: String) -> List<MediaItem>
    ) {
        val trimmed = _searchQuery.value.trim()
        if (trimmed.isEmpty()) {
            updateQuery("")
            return
        }
        _searchQuery.value = trimmed
        performStreamingSearch(
            scope = scope,
            query = trimmed,
            isResetPending = isResetPending,
            immediate = true,
            forceRefresh = true,
            hasServersOrTmdb = false,
            fetchServers = { SearchSourceResult.Skipped },
            fetchTmdb = { SearchSourceResult.Skipped },
            fetchAddons = { q ->
                val remote = runSuspendCatching { fetchRemote(q) }.getOrDefault(emptyList())
                val local = if (DiscoveryAndLanguageHelper.containsArabic(q)) fetchLocalArabicMatches(q) else emptyList()
                SearchSourceResult.Success(
                    DiscoveryAndLanguageHelper.resolveRegularSearchResults(
                        remoteResults = remote,
                        localMatches = local
                    )
                )
            },
            fetchLocalArabicMatches = { emptyList() }
        )
    }

    fun openActorSearch(
        scope: CoroutineScope,
        name: String,
        personId: Int?,
        isResetPending: Boolean,
        fetchPerson: suspend (name: String, personId: Int?) -> Pair<String, List<MediaItem>>?,
        fetchAddonFallback: suspend (name: String) -> List<MediaItem>
    ) {
        if (isResetPending) return
        val (ticket, snapshot) = synchronized(this) {
            searchJob?.cancel()
            searchJob = null
            val nextTicket = generation.incrementAndGet()
            _searchQuery.value = name
            _personSearchTitle.value = name
            _searchResults.value = emptyList()
            _completedQuery.value = null
            _searchError.value = false
            _isSearching.value = true
            nextTicket to currentContext
        }

        val launched = scope.launch {
            try {
                val person = runSuspendCatching { fetchPerson(name, personId) }.getOrNull()
                if (!isTicketValid(ticket, snapshot) || !isActive) return@launch
                val fallback = if (person == null) {
                    runSuspendCatching { fetchAddonFallback(name) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                if (!isTicketValid(ticket, snapshot) || !isActive) return@launch
                val resolved = DiscoveryAndLanguageHelper.resolveActorSearchResults(
                    personTitles = person?.second,
                    addonFallbackTitles = fallback
                )
                synchronized(this@SearchSessionCoordinator) {
                    if (isTicketValid(ticket, snapshot) && isActive) {
                        if (person != null) {
                            _personSearchTitle.value = person.first
                        }
                        _searchResults.value = resolved
                        _completedQuery.value = name.trim()
                        _searchError.value = false
                        _isSearching.value = false
                    }
                }
            } finally {
                synchronized(this@SearchSessionCoordinator) {
                    if (generation.get() == ticket) {
                        _isSearching.value = false
                    }
                }
            }
        }
        synchronized(this) {
            if (generation.get() == ticket) {
                searchJob = launched
            } else {
                launched.cancel()
            }
        }
    }

    private fun isTicketValid(ticket: Long, snapshot: SearchProfileContext): Boolean =
        generation.get() == ticket && currentContext == snapshot

    companion object {
        const val INSTANT_DEBOUNCE_MS = 250L
        const val SEARCH_SOURCE_TIMEOUT_MS = 10_000L
        const val MAX_CACHED_QUERIES = 20

        private val WORD_SPLIT_REGEX = Regex("""[\s:;\-–—/|.,!?()\[\]]+""")

        /**
         * With 1 character, query media servers and TMDB only to spare addons.
         * From 2 characters, query addons too. If no media server or TMDB key exists,
         * query addons from 1 character.
         */
        fun shouldQueryAddons(query: String, hasServersOrTmdb: Boolean): Boolean {
            val len = query.trim().length
            return len >= 2 || (len == 1 && !hasServersOrTmdb)
        }

        fun itemKey(item: MediaItem): String = "${item.origin}_${item.type}_${item.id}"

        /**
         * Merges [incoming] into [existing] without duplicates.
         * - When [appendOnly] is true (focus is in the grid): keeps [existing] untouched and
         *   only appends unseen items from [incoming].
         * - When [appendOnly] is false (focus is in the search field): orders titles starting
         *   with [query] first, then titles with a word starting with [query], then the rest.
         */
        fun rankAndMerge(
            existing: List<MediaItem>,
            incoming: List<MediaItem>,
            query: String,
            appendOnly: Boolean
        ): List<MediaItem> {
            val combined = ArrayList<MediaItem>(existing.size + incoming.size)
            val seen = HashSet<String>(existing.size + incoming.size)
            for (item in existing) {
                if (seen.add(itemKey(item))) combined += item
            }
            for (item in incoming) {
                if (seen.add(itemKey(item))) combined += item
            }
            if (appendOnly || query.isBlank()) return combined

            val normQuery = DiscoveryAndLanguageHelper.normalizeArabic(query)
            if (normQuery.isEmpty()) return combined

            val startsWith = ArrayList<MediaItem>()
            val wordStartsWith = ArrayList<MediaItem>()
            val rest = ArrayList<MediaItem>()
            for (item in combined) {
                val normTitle = DiscoveryAndLanguageHelper.normalizeArabic(item.title)
                when {
                    normTitle.startsWith(normQuery) -> startsWith += item
                    normTitle.split(WORD_SPLIT_REGEX).any { it.isNotEmpty() && it.startsWith(normQuery) } ->
                        wordStartsWith += item
                    else -> rest += item
                }
            }
            val ranked = ArrayList<MediaItem>(combined.size)
            ranked.addAll(startsWith)
            ranked.addAll(wordStartsWith)
            ranked.addAll(rest)
            return ranked
        }
    }
}
