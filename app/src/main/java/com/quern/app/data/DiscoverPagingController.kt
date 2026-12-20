package com.quern.app.data

import com.quern.app.data.addons.CatalogFetchResult
import com.quern.app.domain.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import java.util.concurrent.atomic.AtomicLong

data class DiscoverPageState(
    val items: List<MediaItem> = emptyList(),
    val isLoadingFirstPage: Boolean = false,
    val isLoadingNextPage: Boolean = false,
    val firstPageError: Boolean = false,
    val nextPageError: Boolean = false,
    val endReached: Boolean = false,
    val canLoadMore: Boolean = false
)

typealias DiscoverPageFetcher = suspend (
    entry: DiscoverCatalogEntry,
    selection: DiscoverSelection,
    skip: Int?
) -> CatalogFetchResult

/**
 * Pure coroutine multi-catalog paging controller for Discover.
 * - Combines multiple catalogs in addon-priority then manifest order, taking titles from them in
 *   turn so one large catalog never monopolizes the first screens.
 * - Fetches in small batches (at most [batchSize] catalogs per wave, at most [maxConcurrentRequests]
 *   in flight at once) and loads more only as the user scrolls.
 * - Publishes titles as soon as the first catalogs respond (append-only, never moves existing items).
 * - Tracks raw `skip`, end state, and failure state independently per catalog.
 * - Deduplicates across catalogs and addons by `(rawType/type, id)`, keeping the first occurrence.
 * - Partial failures stay silent while other catalogs provide titles; Retry re-requests only failed catalogs.
 * - Caps at [DiscoverPolicy.MAX_ITEMS_PER_CHOICE] (600) items and drops stale answers on filter change.
 */
class DiscoverPagingController(
    private val scope: CoroutineScope,
    private val fetcher: DiscoverPageFetcher,
    private val maxConcurrentRequests: Int = DiscoverPolicy.MAX_CONCURRENT_REQUESTS,
    private val batchSize: Int = DiscoverPolicy.BATCH_CATALOG_COUNT,
    private val turnChunkSize: Int = DiscoverPolicy.TURN_CHUNK_SIZE,
    private val pageDisplayTarget: Int = DiscoverPolicy.PAGE_DISPLAY_TARGET,
    private val perRequestTimeoutMs: Long = DiscoverPolicy.PER_REQUEST_TIMEOUT_MS,
    private val fastFillGraceMs: Long = 150L,
    private val dateProvider: () -> Pair<Int, Int> = { defaultTodayYmdAndYear() }
) {
    private class CatalogSlot(
        val entry: DiscoverCatalogEntry
    ) {
        var rawSkip: Int = 0
        var fetchedOnce: Boolean = false
        var ended: Boolean = false
        var failed: Boolean = false
        var consecutiveEmptyPages = 0
        val pendingBuffer: ArrayDeque<MediaItem> = ArrayDeque()

        fun canFetchNext(): Boolean = !ended && !failed && (!fetchedOnce || entry.supportsSkip)
    }

    private val _state = MutableStateFlow(DiscoverPageState())
    val state: StateFlow<DiscoverPageState> = _state.asStateFlow()

    private val requestSeq = AtomicLong(0L)
    private val stateMutex = Mutex()
    private val requestSemaphore = Semaphore(maxConcurrentRequests.coerceAtLeast(1))

    private var activeJob: Job? = null
    private var nextPagePending = false
    private var slots: List<CatalogSlot> = emptyList()
    private var activeSelection: DiscoverSelection? = null
    private var activeHideUnreleased: Boolean = false
    private val seenKeys = LinkedHashSet<String>()
    private var nextTurnSlotIndex: Int = 0
    private var nextSkipBatchCursor: Int = 0

    fun cancelAndClear() {
        requestSeq.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        nextPagePending = false
        slots = emptyList()
        activeSelection = null
        seenKeys.clear()
        nextTurnSlotIndex = 0
        nextSkipBatchCursor = 0
        _state.value = DiscoverPageState()
    }

    /**
     * Starts loading the combined grid for [entries] + [selection], cancelling any previous load.
     */
    fun loadChoice(
        entries: List<DiscoverCatalogEntry>,
        selection: DiscoverSelection,
        hideUnreleased: Boolean
    ) {
        val seq = requestSeq.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        nextPagePending = false
        slots = entries.map { CatalogSlot(it) }
        activeSelection = selection
        activeHideUnreleased = hideUnreleased
        seenKeys.clear()
        nextTurnSlotIndex = 0
        nextSkipBatchCursor = 0

        if (entries.isEmpty()) {
            _state.value = DiscoverPageState(endReached = true, canLoadMore = false)
            return
        }

        _state.value = DiscoverPageState(
            items = emptyList(),
            isLoadingFirstPage = true,
            isLoadingNextPage = false,
            firstPageError = false,
            nextPageError = false,
            endReached = false,
            canLoadMore = true
        )

        startWaves(seq, isFirstWave = true, retryFailedOnly = false)
    }

    /**
     * Appends more titles from buffered catalogs and/or fetches the next batch of up to [batchSize]
     * catalogs when the user scrolls near the end. Allows one active wave at a time.
     */
    fun loadNextPage() {
        val cur = _state.value
        if (slots.isEmpty() || cur.endReached) return
        if (cur.items.size >= DiscoverPolicy.MAX_ITEMS_PER_CHOICE) return
        if (activeJob != null) {
            nextPagePending = true
            return
        }

        val seq = requestSeq.get()
        _state.value = cur.copy(isLoadingNextPage = true, nextPageError = false)
        startWaves(seq, isFirstWave = false, retryFailedOnly = false)
    }

    /**
     * Retries ONLY the catalogs that failed in the current choice.
     */
    fun retry() {
        val cur = _state.value
        if (slots.isEmpty() || activeJob?.isActive == true) return
        val hasFailed = slots.any { it.failed }
        if (!hasFailed) return

        val seq = requestSeq.get()
        val isFirst = cur.items.isEmpty()
        _state.value = cur.copy(
            isLoadingFirstPage = isFirst,
            isLoadingNextPage = !isFirst,
            firstPageError = false,
            nextPageError = false
        )
        startWaves(seq, isFirstWave = isFirst, retryFailedOnly = true)
    }

    // Register the job before a fast response can publish items on Main.immediate.
    private fun startWaves(seq: Long, isFirstWave: Boolean, retryFailedOnly: Boolean) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (isFirstWave && !retryFailedOnly && activeSelection?.selectedLanguage != null) delay(300)
                runWave(seq, isFirstWave, retryFailedOnly)
                while (seq == requestSeq.get() && nextPagePending) {
                    nextPagePending = false
                    val current = _state.value
                    if (!current.canLoadMore || current.endReached) break
                    _state.value = current.copy(isLoadingNextPage = true, nextPageError = false)
                    runWave(seq, isFirstWave = false, retryFailedOnly = false)
                }
            } finally {
                if (seq == requestSeq.get()) activeJob = null
            }
        }
        activeJob = job
        job.start()
    }

    private suspend fun runWave(seq: Long, isFirstWave: Boolean, retryFailedOnly: Boolean) {
        val selection = activeSelection ?: return
        var appendedInWave = 0

        // 1. On scroll waves, drain already-buffered items in round-robin turn order first.
        if (!isFirstWave && !retryFailedOnly) {
            stateMutex.withLock {
                if (requestSeq.get() != seq) return
                val drained = drainTurnOrderLocked(maxItems = pageDisplayTarget)
                if (drained.isNotEmpty()) {
                    appendedInWave += drained.size
                    publishStateLocked(
                        appended = drained,
                        stillLoadingFirst = false,
                        stillLoadingNext = true,
                        firstError = false,
                        nextError = false
                    )
                }
            }
            if (appendedInWave >= pageDisplayTarget || _state.value.items.size >= DiscoverPolicy.MAX_ITEMS_PER_CHOICE) {
                stateMutex.withLock {
                    if (requestSeq.get() != seq) return
                    finishWaveLocked(isFirstWave = false, appendedInWave = appendedInWave, anyBatchFailed = false)
                }
                return
            }
        }

        // 2. Fetch batches of up to `batchSize` catalogs. On the first screen, if a whole batch
        //    fails or returns empty while unread catalogs remain, keep fetching the next batch
        //    (preserving the loading state and the max-4 concurrency limit) until titles arrive or
        //    every catalog has been tried.
        var anyBatchFailed = false
        while (true) {
            val waveSlots = stateMutex.withLock {
                if (requestSeq.get() != seq) return
                selectBatchSlotsLocked(retryFailedOnly = retryFailedOnly)
            }

            if (waveSlots.isEmpty()) {
                break
            }

            var fastFillJob: Job? = null
            var remainingInWave = waveSlots.size
            coroutineScope {
                val waveScope = this
                for (slot in waveSlots) {
                    launch {
                        val slotFailed = fetchSlotIntoBuffer(slot = slot, selection = selection, seq = seq)
                        if (requestSeq.get() != seq) return@launch
                        stateMutex.withLock {
                            if (requestSeq.get() != seq) return@withLock
                            remainingInWave--
                            if (slotFailed) {
                                anyBatchFailed = true
                            } else if (slot.pendingBuffer.isNotEmpty() &&
                                _state.value.items.size < DiscoverPolicy.MAX_ITEMS_PER_CHOICE
                            ) {
                                val remainingCap = DiscoverPolicy.MAX_ITEMS_PER_CHOICE - _state.value.items.size
                                val immediateCount = minOf(turnChunkSize, remainingCap)
                                val chunk = takeFromSlotLocked(slot, immediateCount)
                                if (chunk.isNotEmpty()) {
                                    appendedInWave += chunk.size
                                    publishStateLocked(
                                        appended = chunk,
                                        stillLoadingFirst = false,
                                        stillLoadingNext = !isFirstWave,
                                        firstError = false,
                                        nextError = false
                                    )
                                }
                            }
                            if (remainingInWave <= 0) {
                                fastFillJob?.cancel()
                                fastFillJob = null
                            } else if (fastFillJob == null &&
                                appendedInWave < pageDisplayTarget &&
                                slots.any { it.pendingBuffer.isNotEmpty() }
                            ) {
                                // A fast catalog answered while slower catalogs are still in flight:
                                // after a brief grace window, let answered catalogs fill the first
                                // screen (append-only) without waiting up to 8 s for the slow ones.
                                fastFillJob = waveScope.launch {
                                    if (fastFillGraceMs > 0L) delay(fastFillGraceMs)
                                    if (requestSeq.get() != seq) return@launch
                                    stateMutex.withLock {
                                        if (requestSeq.get() != seq) return@withLock
                                        val budgetLeft = (pageDisplayTarget - appendedInWave).coerceAtLeast(0)
                                        if (budgetLeft > 0) {
                                            val extra = drainTurnOrderLocked(maxItems = budgetLeft)
                                            if (extra.isNotEmpty()) {
                                                appendedInWave += extra.size
                                                publishStateLocked(
                                                    appended = extra,
                                                    stillLoadingFirst = false,
                                                    stillLoadingNext = !isFirstWave,
                                                    firstError = false,
                                                    nextError = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            fastFillJob?.cancel()

            if (requestSeq.get() != seq) return

            // Continue to the next batch ONLY when nothing has been shown yet (first screen / retry
            // with 0 items) and more catalogs remain to try.
            val shouldContinueForZeroItems = stateMutex.withLock {
                if (requestSeq.get() != seq) return
                _state.value.items.isEmpty() && !retryFailedOnly && slots.any { it.canFetchNext() }
            }
            if (!shouldContinueForZeroItems) break
        }

        if (requestSeq.get() != seq) return

        // 4. After the wave completes, drain remaining buffers in turn order up to `pageDisplayTarget`.
        stateMutex.withLock {
            if (requestSeq.get() != seq) return
            val budgetLeft = (pageDisplayTarget - appendedInWave).coerceAtLeast(0)
            if (budgetLeft > 0) {
                val extra = drainTurnOrderLocked(maxItems = budgetLeft)
                if (extra.isNotEmpty()) {
                    appendedInWave += extra.size
                    publishStateLocked(
                        appended = extra,
                        stillLoadingFirst = false,
                        stillLoadingNext = false,
                        firstError = false,
                        nextError = false
                    )
                }
            }
            finishWaveLocked(
                isFirstWave = isFirstWave,
                appendedInWave = appendedInWave,
                anyBatchFailed = anyBatchFailed
            )
        }
    }

    private fun selectBatchSlotsLocked(retryFailedOnly: Boolean): List<CatalogSlot> {
        if (retryFailedOnly) {
            return slots.filter { it.failed }.take(batchSize).also { list ->
                list.forEach { it.failed = false }
            }
        }
        val chosen = ArrayList<CatalogSlot>(batchSize)
        // Prefer never-fetched catalogs first (in priority then manifest order)
        for (slot in slots) {
            if (chosen.size >= batchSize) break
            if (!slot.fetchedOnce && !slot.ended && !slot.failed) {
                chosen += slot
            }
        }
        // Fill any remaining batch capacity with skip-capable catalogs in round-robin order
        if (chosen.size < batchSize && slots.isNotEmpty()) {
            val total = slots.size
            for (offset in 0 until total) {
                if (chosen.size >= batchSize) break
                val idx = (nextSkipBatchCursor + offset) % total
                val slot = slots[idx]
                if (slot !in chosen && slot.canFetchNext()) {
                    chosen += slot
                    nextSkipBatchCursor = (idx + 1) % total
                }
            }
        }
        return chosen
    }

    /**
     * Fetches until a visible title arrives or three consecutive pages add nothing
     * for [slot], guarded by [requestSemaphore] and [perRequestTimeoutMs].
     * Returns `true` if the catalog failed on this attempt.
     */
    private suspend fun fetchSlotIntoBuffer(
        slot: CatalogSlot,
        selection: DiscoverSelection,
        seq: Long
    ): Boolean {
        while (true) {
            if (requestSeq.get() != seq) return false
            val skipArg = stateMutex.withLock {
                if (slot.entry.isTmdb) slot.rawSkip + 1 else slot.rawSkip.takeIf { it > 0 }
            }
            val result: CatalogFetchResult = requestSemaphore.withPermit {
                if (requestSeq.get() != seq) return@withPermit CatalogFetchResult.Success(emptyList(), 0)
                try {
                    withTimeoutOrNull(perRequestTimeoutMs) {
                        fetcher(slot.entry, selection, skipArg)
                    } ?: CatalogFetchResult.Failure("timeout")
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    CatalogFetchResult.Failure(t.message ?: t.javaClass.simpleName)
                }
            }

            if (requestSeq.get() != seq) return false

            var advancePage = false
            var failed = false
            stateMutex.withLock {
                if (requestSeq.get() != seq) return@withLock
                when (result) {
                    is CatalogFetchResult.Failure -> {
                        slot.failed = true
                        failed = true
                    }
                    is CatalogFetchResult.Success -> {
                        slot.fetchedOnce = true
                        slot.failed = false
                        slot.rawSkip += if (slot.entry.isTmdb) 1 else result.rawCount

                        if (result.rawCount == 0) {
                            slot.ended = true
                            return@withLock
                        }

                        if (!slot.entry.supportsSkip || result.lastPage) slot.ended = true
                        val freshDeduped = result.items.filter {
                            if (selection.selectedLanguage == null) seenKeys.add(DiscoverPolicy.itemDedupKey(it))
                            else DiscoverIdentity.add(it, seenKeys)
                        }
                        val (todayYmd, currentYear) = dateProvider()
                        val filtered = DiscoverPolicy.filterUnreleased(
                            items = freshDeduped,
                            hideUnreleased = activeHideUnreleased,
                            todayYmd = todayYmd,
                            currentYear = currentYear
                        ).filter { DiscoverYear.matches(it, selection.selectedYear) }

                        if (filtered.isNotEmpty()) {
                            slot.consecutiveEmptyPages = 0
                            filtered.forEach { slot.pendingBuffer.addLast(it) }
                        } else if (!slot.ended) {
                            slot.consecutiveEmptyPages++
                            // A year filter on addon catalogs skips more titles, so allow a few more empty pages.
                            val emptyLimit = if (selection.selectedYear != null && !slot.entry.isTmdb) {
                                DiscoverPolicy.MAX_CONSECUTIVE_EMPTY_YEAR_PAGES
                            } else {
                                DiscoverPolicy.MAX_CONSECUTIVE_EMPTY_FILTERED_PAGES
                            }
                            slot.ended = slot.consecutiveEmptyPages >= emptyLimit
                            advancePage = !slot.ended
                        }
                    }
                }
            }

            if (failed) return true
            if (!advancePage) return false
        }
    }

    private fun drainTurnOrderLocked(maxItems: Int): List<MediaItem> {
        if (maxItems <= 0 || slots.isEmpty()) return emptyList()
        val remainingCap = (DiscoverPolicy.MAX_ITEMS_PER_CHOICE - _state.value.items.size).coerceAtLeast(0)
        val limit = minOf(maxItems, remainingCap)
        if (limit <= 0) return emptyList()

        val out = ArrayList<MediaItem>(limit)
        while (out.size < limit) {
            var progressed = false
            val count = slots.size
            for (step in 0 until count) {
                if (out.size >= limit) break
                val idx = (nextTurnSlotIndex + step) % count
                val slot = slots[idx]
                if (slot.pendingBuffer.isNotEmpty()) {
                    val takeCount = minOf(turnChunkSize, limit - out.size)
                    val chunk = takeFromSlotLocked(slot, takeCount)
                    if (chunk.isNotEmpty()) {
                        out.addAll(chunk)
                        progressed = true
                        nextTurnSlotIndex = (idx + 1) % count
                    }
                }
            }
            if (!progressed) break
        }
        return out
    }

    private fun takeFromSlotLocked(slot: CatalogSlot, maxCount: Int): List<MediaItem> {
        if (maxCount <= 0 || slot.pendingBuffer.isEmpty()) return emptyList()
        val out = ArrayList<MediaItem>(minOf(maxCount, slot.pendingBuffer.size))
        while (out.size < maxCount && slot.pendingBuffer.isNotEmpty()) {
            out += slot.pendingBuffer.removeFirst()
        }
        return out
    }

    private fun publishStateLocked(
        appended: List<MediaItem>,
        stillLoadingFirst: Boolean,
        stillLoadingNext: Boolean,
        firstError: Boolean,
        nextError: Boolean
    ) {
        val cur = _state.value
        val combined = if (appended.isEmpty()) cur.items else cur.items + appended
        val reachedCap = combined.size >= DiscoverPolicy.MAX_ITEMS_PER_CHOICE
        val hasMoreWork = !reachedCap && (slots.any { it.pendingBuffer.isNotEmpty() || it.canFetchNext() })
        _state.value = cur.copy(
            items = combined,
            isLoadingFirstPage = stillLoadingFirst,
            isLoadingNextPage = stillLoadingNext,
            firstPageError = firstError,
            nextPageError = nextError,
            endReached = reachedCap || (!stillLoadingFirst && !stillLoadingNext && !hasMoreWork && slots.none { it.failed }),
            canLoadMore = hasMoreWork
        )
    }

    private fun finishWaveLocked(isFirstWave: Boolean, appendedInWave: Int, anyBatchFailed: Boolean) {
        val cur = _state.value
        val reachedCap = cur.items.size >= DiscoverPolicy.MAX_ITEMS_PER_CHOICE
        val hasBuffered = slots.any { it.pendingBuffer.isNotEmpty() }
        val hasFetchable = slots.any { it.canFetchNext() }
        val hasFailed = slots.any { it.failed }
        val canLoadMore = !reachedCap && (hasBuffered || hasFetchable)

        // Show first-page error ONLY when nothing could be loaded and at least one catalog failed.
        val firstErr = cur.items.isEmpty() && hasFailed && !canLoadMore
        // Show next-page error ONLY when nothing new loaded on a scroll/retry wave and nothing else can load.
        val nextErr = activeSelection?.selectedLanguage == null && !isFirstWave && cur.items.isNotEmpty() && appendedInWave == 0 && anyBatchFailed && !canLoadMore
        val endReached = reachedCap || (!canLoadMore && (!hasFailed || (activeSelection?.selectedLanguage != null && cur.items.isNotEmpty())))

        _state.value = cur.copy(
            isLoadingFirstPage = false,
            isLoadingNextPage = false,
            firstPageError = firstErr,
            nextPageError = nextErr,
            endReached = endReached,
            canLoadMore = canLoadMore
        )
    }

    companion object {
        fun defaultTodayYmdAndYear(): Pair<Int, Int> {
            val cal = Calendar.getInstance()
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1
            val d = cal.get(Calendar.DAY_OF_MONTH)
            return (y * 10_000 + m * 100 + d) to y
        }
    }
}
