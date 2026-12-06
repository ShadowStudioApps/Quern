package com.quern.app.ui

import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.data.runSuspendCatching
import com.quern.app.domain.model.MediaItem
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates regular and actor search state across profile switches.
 * Guarantees:
 * - Switching active profile immediately cancels any in-flight regular or actor search,
 *   clears previous results, query, and actor heading, and advances the epoch.
 * - Any late result from a superseded profile or search ticket is rejected.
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

    private val _personSearchTitle = MutableStateFlow<String?>(null)
    val personSearchTitle: StateFlow<String?> = _personSearchTitle.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<MediaItem>>(emptyList())
    val searchResults: StateFlow<List<MediaItem>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    /**
     * Called when the active profile may have changed.
     * Returns `true` if `profileId` actually changed (cancelling any active search and clearing
     * stale results and actor heading), or `false` when unchanged.
     */
    @Synchronized
    fun onProfileChanged(profileId: String): Boolean {
        val next = SearchProfileContext(
            profileId = profileId.ifBlank { "default" }
        )
        if (next == currentContext) return false
        currentContext = next
        generation.incrementAndGet()
        searchJob?.cancel()
        searchJob = null
        _personSearchTitle.value = null
        _searchQuery.value = ""
        _searchResults.value = emptyList()
        _isSearching.value = false
        return true
    }

    @Synchronized
    fun resetAll() {
        generation.incrementAndGet()
        searchJob?.cancel()
        searchJob = null
        _personSearchTitle.value = null
        _searchQuery.value = ""
        _searchResults.value = emptyList()
        _isSearching.value = false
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
        }
    }

    fun performRegularSearch(
        scope: CoroutineScope,
        isResetPending: Boolean,
        fetchRemote: suspend (query: String) -> List<MediaItem>,
        fetchLocalArabicMatches: (query: String) -> List<MediaItem>
    ) {
        if (isResetPending) return
        val trimmed = _searchQuery.value.trim()
        if (trimmed.isEmpty()) {
            updateQuery("")
            return
        }

        val (q, ticket, snapshot) = synchronized(this) {
            searchJob?.cancel()
            searchJob = null
            val nextTicket = generation.incrementAndGet()
            _personSearchTitle.value = null
            _searchQuery.value = trimmed
            _searchResults.value = emptyList()
            _isSearching.value = true
            Triple(trimmed, nextTicket, currentContext)
        }

        val launched = scope.launch {
            try {
                val remote = runSuspendCatching { fetchRemote(q) }
                    .getOrDefault(emptyList())
                if (!isTicketValid(ticket, snapshot) || !isActive) return@launch
                val localMatches = if (DiscoveryAndLanguageHelper.containsArabic(q)) {
                    fetchLocalArabicMatches(q)
                } else {
                    emptyList()
                }
                val resolved = DiscoveryAndLanguageHelper.resolveRegularSearchResults(
                    remoteResults = remote,
                    localMatches = localMatches
                )
                synchronized(this@SearchSessionCoordinator) {
                    if (isTicketValid(ticket, snapshot) && isActive) {
                        _searchResults.value = resolved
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
}
