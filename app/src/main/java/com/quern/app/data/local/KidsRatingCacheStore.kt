package com.quern.app.data.local

import android.content.Context
import com.quern.app.domain.model.MediaType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class CachedTmdbRef(
    val type: MediaType,
    val tmdbId: Int
)

sealed class CacheLookup<out T> {
    data object Miss : CacheLookup<Nothing>()
    data class Hit<T>(val value: T?) : CacheLookup<T>()
}

@Serializable
data class CachedRatingEntry(
    val value: String = "",
    val checkedAtMs: Long = 0L
)

/**
 * Local-only cache for Kids age-rating lookups (IMDb -> TMDB ID mapping and TMDB ID -> certification,
 * including negative "checked, no rating / not found" entries with a 14-day TTL).
 * Never synced; cleared on sign-out/delete account.
 */
interface KidsRatingCache {
    suspend fun ensureLoaded() {}
    fun lookupImdbToTmdb(imdbId: String): CacheLookup<CachedTmdbRef>
    fun putImdbToTmdb(imdbId: String, ref: CachedTmdbRef?)
    fun lookupRating(type: MediaType, tmdbId: Int): CacheLookup<String>
    fun putRating(type: MediaType, tmdbId: Int, rating: String?)
    suspend fun flush() {}
    fun clearAll()
}

open class InMemoryKidsRatingCache(
    private val maxEntries: Int = MAX_ENTRIES,
    private val negativeTtlMs: Long = NEGATIVE_TTL_MS,
    private val clock: () -> Long = System::currentTimeMillis
) : KidsRatingCache {
    protected val lock = Any()
    protected val imdbToTmdb = LinkedHashMap<String, CachedRatingEntry>(64, 0.75f, true)
    protected val ratings = LinkedHashMap<String, CachedRatingEntry>(64, 0.75f, true)

    override fun lookupImdbToTmdb(imdbId: String): CacheLookup<CachedTmdbRef> {
        val key = imdbId.trim().lowercase()
        if (key.isEmpty()) return CacheLookup.Miss
        val entry = synchronized(lock) { imdbToTmdb[key] } ?: return CacheLookup.Miss
        if (entry.value.isEmpty()) {
            return if (isNegativeFresh(entry.checkedAtMs)) CacheLookup.Hit(null) else CacheLookup.Miss
        }
        return CacheLookup.Hit(decodeRef(entry.value))
    }

    override fun putImdbToTmdb(imdbId: String, ref: CachedTmdbRef?) {
        val key = imdbId.trim().lowercase()
        if (key.isEmpty()) return
        val encoded = encodeRef(ref)
        val entry = CachedRatingEntry(value = encoded, checkedAtMs = clock())
        synchronized(lock) {
            imdbToTmdb[key] = entry
            trimLru(imdbToTmdb)
        }
        onMutated()
    }

    override fun lookupRating(type: MediaType, tmdbId: Int): CacheLookup<String> {
        if (tmdbId <= 0) return CacheLookup.Miss
        val key = ratingKey(type, tmdbId)
        val entry = synchronized(lock) { ratings[key] } ?: return CacheLookup.Miss
        if (entry.value.isEmpty()) {
            return if (isNegativeFresh(entry.checkedAtMs)) CacheLookup.Hit(null) else CacheLookup.Miss
        }
        return CacheLookup.Hit(entry.value)
    }

    override fun putRating(type: MediaType, tmdbId: Int, rating: String?) {
        if (tmdbId <= 0) return
        val key = ratingKey(type, tmdbId)
        val clean = rating?.trim().orEmpty()
        val entry = CachedRatingEntry(value = clean, checkedAtMs = clock())
        synchronized(lock) {
            ratings[key] = entry
            trimLru(ratings)
        }
        onMutated()
    }

    override fun clearAll() {
        synchronized(lock) {
            imdbToTmdb.clear()
            ratings.clear()
        }
        onCleared()
    }

    protected open fun onMutated() = Unit
    protected open fun onCleared() = Unit

    internal fun snapshotCopy(): KidsRatingCacheFileSnapshot = synchronized(lock) {
        KidsRatingCacheFileSnapshot(
            imdbToTmdb = LinkedHashMap(imdbToTmdb),
            ratings = LinkedHashMap(ratings)
        )
    }

    internal fun mergeLoadedSnapshot(snapshot: KidsRatingCacheFileSnapshot) {
        synchronized(lock) {
            for ((k, v) in snapshot.imdbToTmdb) {
                if (k !in imdbToTmdb) imdbToTmdb[k] = v
            }
            for ((k, v) in snapshot.ratings) {
                if (k !in ratings) ratings[k] = v
            }
            trimLru(imdbToTmdb)
            trimLru(ratings)
        }
    }

    private fun isNegativeFresh(checkedAtMs: Long): Boolean {
        if (checkedAtMs <= 0L) return false
        val age = clock() - checkedAtMs
        return age in 0 until negativeTtlMs
    }

    private fun trimLru(map: LinkedHashMap<String, CachedRatingEntry>) {
        val it = map.entries.iterator()
        while (map.size > maxEntries && it.hasNext()) {
            it.next()
            it.remove()
        }
    }

    companion object {
        const val MAX_ENTRIES = 3_000
        const val NEGATIVE_TTL_MS = 14L * 24L * 60L * 60L * 1_000L

        internal fun ratingKey(type: MediaType, tmdbId: Int): String = "${type.stremioValue}:$tmdbId"

        internal fun encodeRef(ref: CachedTmdbRef?): String =
            if (ref == null || ref.tmdbId <= 0) "" else "${ref.type.stremioValue}:${ref.tmdbId}"

        internal fun decodeRef(raw: String): CachedTmdbRef? {
            if (raw.isBlank()) return null
            val parts = raw.split(":")
            if (parts.size != 2) return null
            val id = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
            val type = MediaType.fromStremio(parts[0])
            return CachedTmdbRef(type = type, tmdbId = id)
        }
    }
}

@Serializable
internal data class KidsRatingCacheFileSnapshot(
    val version: Int = KidsRatingCacheStore.CURRENT_SNAPSHOT_VERSION,
    val imdbToTmdb: Map<String, CachedRatingEntry> = emptyMap(),
    val ratings: Map<String, CachedRatingEntry> = emptyMap()
)

@Serializable
private data class LegacyKidsRatingCacheSnapshot(
    val imdbToTmdb: Map<String, String> = emptyMap(),
    val ratings: Map<String, String> = emptyMap()
)

/**
 * File-backed Kids rating cache stored in [File] (production: `context.noBackupFilesDir`).
 * - Never performs disk I/O in the constructor; loads lazily on [ioDispatcher] on first Kids use.
 * - Debounces disk writes (~2 s after the last put) and writes atomically (temp file + rename)
 *   after copying maps outside the lock.
 * - Migrates/deletes legacy `quern_kids_rating_cache_v1` SharedPreferences once on first load.
 */
class KidsRatingCacheStore internal constructor(
    private val cacheFile: File,
    private val legacyPrefsProvider: (() -> Pair<String?, () -> Unit>)? = null,
    maxEntries: Int = MAX_ENTRIES,
    negativeTtlMs: Long = NEGATIVE_TTL_MS,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    clock: () -> Long = System::currentTimeMillis
) : InMemoryKidsRatingCache(maxEntries, negativeTtlMs, clock) {

    constructor(context: Context) : this(
        cacheFile = File(context.applicationContext.noBackupFilesDir, CACHE_FILE_NAME),
        legacyPrefsProvider = {
            val prefs = context.applicationContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(LEGACY_KEY_SNAPSHOT, null)
            raw to { prefs.edit().clear().apply() }
        }
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val loadMutex = Mutex()
    private val writeMutex = Mutex()
    private val writeJobLock = Any()

    private val loaded = AtomicBoolean(false)
    private val dirty = AtomicBoolean(false)
    private var pendingWriteJob: Job? = null

    internal val diskWriteCount = AtomicInteger(0)

    override suspend fun ensureLoaded() {
        if (loaded.get()) return
        loadMutex.withLock {
            if (loaded.get()) return
            withContext(ioDispatcher) {
                loadFromDiskOrMigrateLegacy()
            }
            loaded.set(true)
        }
    }

    override fun lookupImdbToTmdb(imdbId: String): CacheLookup<CachedTmdbRef> {
        if (!loaded.get()) {
            triggerLazyLoad()
            return CacheLookup.Miss
        }
        return super.lookupImdbToTmdb(imdbId)
    }

    override fun lookupRating(type: MediaType, tmdbId: Int): CacheLookup<String> {
        if (!loaded.get()) {
            triggerLazyLoad()
            return CacheLookup.Miss
        }
        return super.lookupRating(type, tmdbId)
    }

    private fun triggerLazyLoad() {
        if (loaded.get()) return
        scope.launch { ensureLoaded() }
    }

    override fun onMutated() {
        dirty.set(true)
        synchronized(writeJobLock) {
            pendingWriteJob?.cancel()
            pendingWriteJob = scope.launch {
                delay(debounceMs)
                writeSnapshotIfDirty()
            }
        }
    }

    override suspend fun flush() {
        synchronized(writeJobLock) {
            pendingWriteJob?.cancel()
            pendingWriteJob = null
        }
        withContext(ioDispatcher) {
            writeSnapshotIfDirty()
        }
    }

    override fun clearAll() {
        synchronized(writeJobLock) {
            pendingWriteJob?.cancel()
            pendingWriteJob = null
        }
        dirty.set(false)
        super.clearAll()
        loaded.set(true)
        scope.launch {
            writeMutex.withLock {
                runCatching { cacheFile.delete() }
                runCatching { tempFile().delete() }
                runCatching { legacyPrefsProvider?.invoke()?.second?.invoke() }
            }
        }
    }

    internal suspend fun clearAllAndAwait() {
        synchronized(writeJobLock) {
            pendingWriteJob?.cancel()
            pendingWriteJob = null
        }
        dirty.set(false)
        super.clearAll()
        loaded.set(true)
        withContext(ioDispatcher) {
            writeMutex.withLock {
                runCatching { cacheFile.delete() }
                runCatching { tempFile().delete() }
                runCatching { legacyPrefsProvider?.invoke()?.second?.invoke() }
            }
        }
    }

    private suspend fun writeSnapshotIfDirty() {
        writeMutex.withLock {
            if (!dirty.compareAndSet(true, false)) return
            // Copy under lock, encode & write outside lock
            val copy = snapshotCopy()
            val encoded = runCatching { json.encodeToString(copy) }.getOrNull() ?: return
            runCatching {
                cacheFile.parentFile?.mkdirs()
                val tmp = tempFile()
                tmp.writeText(encoded, Charsets.UTF_8)
                if (!tmp.renameTo(cacheFile)) {
                    if (cacheFile.exists()) cacheFile.delete()
                    if (!tmp.renameTo(cacheFile)) {
                        cacheFile.writeText(encoded, Charsets.UTF_8)
                        tmp.delete()
                    }
                }
                diskWriteCount.incrementAndGet()
            }
        }
    }

    private fun loadFromDiskOrMigrateLegacy() {
        if (cacheFile.isFile) {
            val parsed = runCatching {
                json.decodeFromString<KidsRatingCacheFileSnapshot>(cacheFile.readText(Charsets.UTF_8))
            }.getOrNull()
            if (parsed != null) {
                if (parsed.version >= CURRENT_SNAPSHOT_VERSION) {
                    mergeLoadedSnapshot(parsed)
                } else {
                    // Older cache version predates strictest non-US rating extraction:
                    // keep IMDb->TMDB mappings, discard cached ratings so they are re-checked.
                    mergeLoadedSnapshot(
                        KidsRatingCacheFileSnapshot(
                            version = CURRENT_SNAPSHOT_VERSION,
                            imdbToTmdb = parsed.imdbToTmdb,
                            ratings = emptyMap()
                        )
                    )
                    dirty.set(true)
                }
            }
            // Still clean up any leftover legacy prefs once
            runCatching {
                val (legacyRaw, clearLegacy) = legacyPrefsProvider?.invoke() ?: return@runCatching
                if (legacyRaw != null) clearLegacy()
            }
            return
        }

        // One-time migration from legacy SharedPreferences (pre-v3 ratings are discarded for re-check)
        val (legacyRaw, clearLegacy) = runCatching { legacyPrefsProvider?.invoke() }.getOrNull() ?: return
        if (legacyRaw != null) {
            val legacy = runCatching {
                json.decodeFromString<LegacyKidsRatingCacheSnapshot>(legacyRaw)
            }.getOrNull()
            if (legacy != null) {
                val migrated = KidsRatingCacheFileSnapshot(
                    version = CURRENT_SNAPSHOT_VERSION,
                    imdbToTmdb = legacy.imdbToTmdb.mapValues { (_, v) -> CachedRatingEntry(value = v, checkedAtMs = 0L) },
                    ratings = emptyMap()
                )
                mergeLoadedSnapshot(migrated)
                dirty.set(true)
            }
            runCatching { clearLegacy() }
        }
    }

    private fun tempFile(): File = File(cacheFile.parentFile, "${cacheFile.name}.tmp")

    companion object {
        internal const val CURRENT_SNAPSHOT_VERSION = 3
        private const val CACHE_FILE_NAME = "kids_rating_cache_v1.json"
        private const val LEGACY_PREFS_NAME = "quern_kids_rating_cache_v1"
        private const val LEGACY_KEY_SNAPSHOT = "cache_snapshot_v1"
        const val DEFAULT_DEBOUNCE_MS = 2_000L
    }
}
