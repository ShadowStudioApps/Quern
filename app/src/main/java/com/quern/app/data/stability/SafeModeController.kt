package com.quern.app.data.stability

import android.content.Context
import android.content.SharedPreferences

/**
 * Persisted crash-recovery snapshot (current tab + open Details id/type only).
 */
data class CrashRecoverySnapshot(
    val tabName: String,
    val detailId: String?,
    val detailType: String?,
    val crashedInDetails: Boolean
) {
    val shouldReopenDetails: Boolean
        get() = !crashedInDetails && !detailId.isNullOrBlank() && !detailType.isNullOrBlank()
}

/**
 * Minimal key-value backend so [SafeModeController] can be unit-tested on the JVM
 * without Android framework dependencies.
 */
interface StabilityKeyValueStore {
    fun getInt(key: String, default: Int): Int
    fun getBoolean(key: String, default: Boolean): Boolean
    fun getString(key: String): String?
    fun putSync(block: MutableMap<String, Any?>.() -> Unit)
    fun putAsync(block: MutableMap<String, Any?>.() -> Unit) = putSync(block)
}

class SharedPrefsStabilityStore(private val prefs: SharedPreferences) : StabilityKeyValueStore {
    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)
    override fun getBoolean(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)
    override fun getString(key: String): String? = prefs.getString(key, null)

    private fun buildEditor(block: MutableMap<String, Any?>.() -> Unit): SharedPreferences.Editor {
        val updates = linkedMapOf<String, Any?>()
        updates.block()
        val editor = prefs.edit()
        for ((k, v) in updates) {
            when (v) {
                null -> editor.remove(k)
                is Boolean -> editor.putBoolean(k, v)
                is Int -> editor.putInt(k, v)
                is Long -> editor.putLong(k, v)
                is String -> editor.putString(k, v)
            }
        }
        return editor
    }

    override fun putSync(block: MutableMap<String, Any?>.() -> Unit) {
        // commit() so state survives immediate process termination in UncaughtExceptionHandler.
        buildEditor(block).commit()
    }

    override fun putAsync(block: MutableMap<String, Any?>.() -> Unit) {
        // apply() avoids blocking the main thread on frequent navigation state updates.
        buildEditor(block).apply()
    }

    companion object {
        fun open(context: Context): SharedPrefsStabilityStore =
            SharedPrefsStabilityStore(
                context.getSharedPreferences("quern_stability_v1", Context.MODE_PRIVATE)
            )
    }
}

/**
 * Manages Safe Mode activation/clearing and crash-recovery navigation state.
 *
 * Rules:
 * - If the app crashes 2 times within 60 s of launch (counting launches that die before Home is
 *   shown for 10 s), the next launch starts in Safe Mode.
 * - Safe Mode clears itself after one clean session (Home shown for 10 s), or when the user
 *   explicitly chooses "Restart normally".
 * - Never deletes any user data.
 */
class SafeModeController(
    private val store: StabilityKeyValueStore,
    private val elapsedClockMs: () -> Long
) {
    private val lock = Any()

    val launchElapsedMs: Long = elapsedClockMs()

    /** True for the entire duration of a Safe Mode launch. */
    val isSafeMode: Boolean

    @Volatile
    private var homeStableFor10s: Boolean = false

    @Volatile
    private var currentTabName: String = "HOME"

    @Volatile
    private var openDetailId: String? = null

    @Volatile
    private var openDetailType: String? = null

    @Volatile
    private var inDetailsNow: Boolean = false

    private var pendingRecovery: CrashRecoverySnapshot?

    init {
        val earlyCrashCount = store.getInt(KEY_EARLY_CRASH_COUNT, 0)
        isSafeMode = earlyCrashCount >= CRASH_THRESHOLD

        val lastCrashed = store.getBoolean(KEY_LAST_SESSION_CRASHED, false)
        pendingRecovery = if (lastCrashed && !isSafeMode) {
            CrashRecoverySnapshot(
                tabName = store.getString(KEY_LAST_TAB) ?: "HOME",
                detailId = store.getString(KEY_LAST_DETAIL_ID),
                detailType = store.getString(KEY_LAST_DETAIL_TYPE),
                crashedInDetails = store.getBoolean(KEY_LAST_CRASH_IN_DETAILS, false)
            )
        } else {
            null
        }

        // Consume crash flag on launch so subsequent normal launches do not re-trigger recovery.
        if (lastCrashed) {
            store.putSync {
                put(KEY_LAST_SESSION_CRASHED, false)
                put(KEY_LAST_CRASH_IN_DETAILS, false)
            }
        }
    }

    fun earlyCrashCount(): Int = store.getInt(KEY_EARLY_CRASH_COUNT, 0)

    fun isInDetails(): Boolean = inDetailsNow

    val hasPendingRecovery: Boolean get() = synchronized(lock) { pendingRecovery != null }

    /** Returns and clears the crash-recovery navigation snapshot once per launch. */
    fun consumeRecoverySnapshot(): CrashRecoverySnapshot? = synchronized(lock) {
        val snap = pendingRecovery
        pendingRecovery = null
        snap
    }

    /** Records the user's current tab for crash recovery. */
    fun updateCurrentTab(tabName: String) {
        if (currentTabName == tabName) return
        currentTabName = tabName
        store.putAsync { put(KEY_LAST_TAB, tabName) }
    }

    /** Records whether Details is currently open (id + type only) and whether the user is actively on Details. */
    fun updateOpenDetail(id: String?, type: String?, inDetailsScreen: Boolean = !id.isNullOrBlank() && !type.isNullOrBlank()) {
        val hasDetail = !id.isNullOrBlank() && !type.isNullOrBlank()
        val inDetails = hasDetail && inDetailsScreen
        if (openDetailId == id && openDetailType == type && inDetailsNow == inDetails) return
        openDetailId = if (hasDetail) id else null
        openDetailType = if (hasDetail) type else null
        inDetailsNow = inDetails
        store.putAsync {
            put(KEY_LAST_DETAIL_ID, openDetailId)
            put(KEY_LAST_DETAIL_TYPE, openDetailType)
        }
    }

    /**
     * Called once Home has been visible for [HOME_STABLE_MS] (10 s).
     * Marks this session as clean and resets the early-crash counter so the next launch
     * starts normally (Safe Mode clears itself after one clean session).
     */
    fun markHomeStable() = synchronized(lock) {
        if (homeStableFor10s) return
        homeStableFor10s = true
        store.putSync {
            put(KEY_EARLY_CRASH_COUNT, 0)
        }
    }

    /**
     * Called when the user clicks "Restart normally" from the Safe Mode banner.
     * Clears the crash counter immediately so the restarted process launches normally.
     */
    fun prepareNormalRestart() = synchronized(lock) {
        store.putSync {
            put(KEY_EARLY_CRASH_COUNT, 0)
            put(KEY_LAST_SESSION_CRASHED, false)
            put(KEY_LAST_CRASH_IN_DETAILS, false)
        }
    }

    /**
     * Called synchronously from the UncaughtExceptionHandler before chaining to the previous handler.
     */
    fun onUncaughtCrash() = synchronized(lock) {
        val elapsedSinceLaunch = (elapsedClockMs() - launchElapsedMs).coerceAtLeast(0L)
        val isEarlyLaunchCrash = !homeStableFor10s && elapsedSinceLaunch <= CRASH_WINDOW_MS
        val nextCount = if (isEarlyLaunchCrash) {
            (store.getInt(KEY_EARLY_CRASH_COUNT, 0) + 1).coerceAtMost(CRASH_THRESHOLD + 1)
        } else {
            0
        }
        store.putSync {
            put(KEY_EARLY_CRASH_COUNT, nextCount)
            put(KEY_LAST_SESSION_CRASHED, true)
            put(KEY_LAST_CRASH_IN_DETAILS, inDetailsNow)
            put(KEY_LAST_TAB, currentTabName)
            put(KEY_LAST_DETAIL_ID, openDetailId)
            put(KEY_LAST_DETAIL_TYPE, openDetailType)
        }
    }

    companion object {
        const val CRASH_WINDOW_MS = 60_000L
        const val HOME_STABLE_MS = 10_000L
        const val CRASH_THRESHOLD = 2

        internal const val KEY_EARLY_CRASH_COUNT = "early_crash_count"
        internal const val KEY_LAST_SESSION_CRASHED = "last_session_crashed"
        internal const val KEY_LAST_CRASH_IN_DETAILS = "last_crash_in_details"
        internal const val KEY_LAST_TAB = "last_tab"
        internal const val KEY_LAST_DETAIL_ID = "last_detail_id"
        internal const val KEY_LAST_DETAIL_TYPE = "last_detail_type"
    }
}
