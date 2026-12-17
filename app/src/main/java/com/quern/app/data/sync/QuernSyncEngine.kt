package com.quern.app.data.sync

import com.quern.app.data.servers.cleanServerUrl
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.quern.app.BuildConfig
import com.quern.app.data.addons.AddonRepository
import com.quern.app.data.debrid.DebridManager
import com.quern.app.data.KIND_FAVORITE
import com.quern.app.data.KIND_PROGRESS
import com.quern.app.data.arrOrNull
import com.quern.app.data.asJsonArrayOrNull
import com.quern.app.data.asJsonObjectOrNull
import com.quern.app.data.asJsonPrimitiveOrNull
import com.quern.app.data.boolOrNull
import com.quern.app.data.intOrNull
import com.quern.app.data.longOrNull
import com.quern.app.data.objOrNull
import com.quern.app.data.runSuspendCatching
import com.quern.app.data.strOrEmpty
import com.quern.app.data.strOrNull
import com.quern.app.data.local.CollectionStore
import com.quern.app.data.local.AddonDao
import com.quern.app.data.local.QuernDatabase
import com.quern.app.data.local.FavoriteDao
import com.quern.app.data.local.FavoriteEntity
import com.quern.app.data.plugins.PluginRepositoryManager
import com.quern.app.data.plugins.PluginSync
import com.quern.app.data.plugins.clearPluginAccountData
import com.quern.app.data.local.TombstoneDao
import com.quern.app.data.local.TombstoneEntity
import com.quern.app.data.local.WatchHistoryDao
import com.quern.app.data.local.WatchHistoryEntity
import com.quern.app.data.local.PinHasher
import com.quern.app.data.local.SecureVault
import com.quern.app.data.local.SettingsStore
import com.quern.app.data.metadata.TmdbClient
import com.quern.app.data.metadata.TraktClient
import com.quern.app.data.servers.MediaServerManager
import com.quern.app.domain.model.DebridServiceType
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.TraktAuthState
import com.quern.app.domain.model.UserProfile
import com.quern.app.ui.components.isTvHardware
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import androidx.room.withTransaction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest

data class SyncStatus(
    val running: Boolean = false,
    /** Wall-clock time of the last fully successful sync, 0 = never. */
    val lastSyncAt: Long = 0L,
    val lastError: AccountError? = null,
    /**
     * An encrypted section on the server can't be decrypted with this device's key (the password
     * was reset elsewhere). Private uploads wait for recovery or explicit replacement.
     */
    val keyMismatch: Boolean = false,
    val freshStart: FreshStartOffer? = null,
    val firstPullAttemptedFor: String? = null
)

/**
 * Account sync engine (docs/account-sync-format.md). Covers the `addons`, `settings`, `profiles`,
 * `secrets` and `device_<id>` sections; `favorites` and `progress` come next.
 *
 * Per section it remembers the last server revision it saw and a hash of the local data as it was
 * right after the last successful pull or push. A section is uploaded only when the local hash
 * changes, so data applied from the server is never echoed back.
 */
@OptIn(FlowPreview::class)
class QuernSyncEngine(
    private val context: Context,
    private val account: QuernAccount,
    private val settingsStore: SettingsStore,
    private val database: QuernDatabase,
    private val pluginManager: PluginRepositoryManager,
    private val releasePluginSandbox: () -> Unit,
    private val addonDao: AddonDao,
    private val addonRepository: AddonRepository,
    private val debridManager: DebridManager,
    private val serverManager: MediaServerManager,
    private val tmdbClient: TmdbClient,
    private val traktClient: TraktClient,
    private val favoriteDao: FavoriteDao,
    private val historyDao: WatchHistoryDao,
    private val tombstoneDao: TombstoneDao,
    private val vault: SecureVault,
    private val json: Json
) {
    private val collectionStore = CollectionStore(database)

    // Order matters: profiles are applied before secrets so PINs find their profile.
    private enum class Section(val key: String, val encrypted: Boolean) {
        ADDONS("addons", true),
        PLUGINS("plugins", true),
        COLLECTIONS("collections", false),
        SETTINGS("settings", false),
        SETTINGS_TV("settings_tv", false),
        SETTINGS_PHONE("settings_phone", false),
        PROFILES("profiles", false),
        SECRETS("secrets", true),
        // Merged per item (newest updatedAt wins), not whole-section last writer wins.
        FAVORITES("favorites", false),
        PROGRESS("progress", true);

        val isDeviceSettings: Boolean get() = this == SETTINGS_TV || this == SETTINGS_PHONE
    }

    /** Each device reads and writes only the per-device-class settings section for its own hardware. */
    private val deviceSettingsSection: Section by lazy {
        if (isTv()) Section.SETTINGS_TV else Section.SETTINGS_PHONE
    }

    private val activeSections: List<Section> by lazy {
        Section.entries.filter { !it.isDeviceSettings || it == deviceSettingsSection }
    }

    private class ConflictException : Exception("Section changed on the server")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = account.sessionWriteLock
    private val baseUrl = QuernCloudConfig.SUPABASE_URL

    private val _status = MutableStateFlow(SyncStatus(lastSyncAt = vault.getString(KEY_LAST_SYNC).toLongOrNull() ?: 0L))
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val _addonsApplied = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits after addons or hidden catalogs changed because of the server, so Home can reload. */
    val addonsApplied: SharedFlow<Unit> = _addonsApplied.asSharedFlow()

    private val _secretsApplied = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits after synced secrets (TMDB, Trakt, Debrid, servers) were applied or cleared. */
    val secretsApplied: SharedFlow<Unit> = _secretsApplied.asSharedFlow()

    private val _profilesAppliedCount = MutableStateFlow(0)
    /** Increments after a sync pull applies `profiles` (and any accompanying `secrets` PINs). */
    val profilesAppliedCount: StateFlow<Int> = _profilesAppliedCount.asStateFlow()

    private val _accountResetPending = MutableStateFlow(vault.getString(KEY_RESET_PENDING).isNotBlank())
    /** True while a sign-out/delete local cleanup failed or was interrupted and has not yet completed. */
    val accountResetPending: StateFlow<Boolean> = _accountResetPending.asStateFlow()

    private var started = false

    init {
        account.ensurePendingResetCleared = { finishPendingAccountReset() }
        adoptThemeConversion()
    }

    /** Call once at app start. Follows the account: syncs while signed in, idles while signed out. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            account.state
                .map { if (it.isSignedIn) it else null }
                .distinctUntilChanged()
                .collectLatest { session ->
                    val userId = session?.userId.orEmpty()
                    if (userId.isBlank()) {
                        _status.value = SyncStatus()
                        return@collectLatest
                    }
                    if (hasPendingAccountReset() && !finishPendingAccountReset()) {
                        _status.value = SyncStatus(lastError = AccountError.SERVER)
                        return@collectLatest
                    }
                    lock.withLock {
                        if (hasPendingAccountReset()) return@collectLatest
                        if (account.state.value.userId == userId && vault.getString(KEY_SYNC_USER) != userId) {
                            resetSyncState(userId)
                        }
                    }
                    syncNow()
                    coroutineScope {
                        launch {
                            while (true) {
                                delay(PERIODIC_PULL_MS)
                                syncNow()
                            }
                        }
                        launch {
                            merge(
                                settingsStore.settings.drop(1).map { Unit },
                                database.pluginDao().observeSyncRows().drop(1).map { Unit },
                                addonDao.observeAll().drop(1).map { Unit },
                                collectionStore.changes.drop(1).map { Unit },
                                // Debrid keys, servers, TMDB and Trakt live in the vault.
                                vault.changes.filter { key -> SECRET_KEY_PREFIXES.any(key::startsWith) }.map { Unit },
                                favoriteDao.observeAllRows().drop(1).map { Unit },
                                tombstoneDao.observeAll().drop(1).map { Unit }
                            )
                                .debounce(PUSH_DEBOUNCE_MS)
                                .collect { pushChangesNow() }
                        }
                        launch {
                            // Progress is saved every few seconds while playing: upload once it settles.
                            historyDao.observeAllRows()
                                .drop(1)
                                .debounce(PROGRESS_DEBOUNCE_MS)
                                .collect { pushChangesNow() }
                        }
                    }
                }
        }
    }

    /** App came back to the foreground. */
    fun onForeground() {
        if (hasPendingAccountReset()) {
            scope.launch { finishPendingAccountReset() }
            return
        }
        if (account.state.value.isSignedIn) scope.launch { syncNow() }
    }

    /** Flush dirty sections and prevent sync from uploading the local reset. */
    suspend fun signOut(discardUnsynced: Boolean): AccountUiMessage = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!discardUnsynced) {
                if (recoveryPending()) return@withLock AccountUiMessage.SignOutSaveFailed
                val error = runStep {
                    // Check reachability even when every section is already clean.
                    fetchRows("section,revision,encrypted", null)
                    activeSections.forEach { pushIfChanged(it, requireSaved = true) }
                }
                if (error != null) return@withLock AccountUiMessage.SignOutSaveFailed
            }
            withContext(NonCancellable) {
                settingsStore.flush()
                vault.commitStrings(mapOf(KEY_RESET_PENDING to "true"))
                _accountResetPending.value = true
                val sessionCleared = runSuspendCatching { account.signOut() }
                    .onFailure { Log.w(TAG, "Sign-out session clear failed: ${it.javaClass.simpleName}") }
                    .isSuccess
                clearLocalAccountData(sessionCleared = sessionCleared)
            }
            AccountUiMessage.SignedOut
        }
    }

    suspend fun deleteAccount(): Result<Unit> = withContext(Dispatchers.IO) {
        lock.withLock {
            withContext(NonCancellable) {
                account.deleteAccount().onSuccess {
                    settingsStore.flush()
                    vault.commitStrings(mapOf(KEY_RESET_PENDING to "true"))
                    _accountResetPending.value = true
                    val sessionCleared = runSuspendCatching { account.forgetSession() }
                        .onFailure { Log.w(TAG, "Delete-account session clear failed: ${it.javaClass.simpleName}") }
                        .isSuccess
                    clearLocalAccountData(sessionCleared = sessionCleared)
                }
            }
        }
    }

    fun hasPendingAccountReset(): Boolean =
        _accountResetPending.value || vault.getString(KEY_RESET_PENDING).isNotBlank()

    /**
     * Retries interrupted or failed local account cleanup without crashing startup.
     * Keeps [KEY_RESET_PENDING] durable until Room, debrid, settings, session, and vault cleanup
     * all succeed. Returns true when no cleanup remains pending.
     */
    suspend fun finishPendingAccountReset(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!hasPendingAccountReset()) return@withLock true
            val sessionCleared = runSuspendCatching { account.forgetSession() }
                .onFailure { Log.w(TAG, "Pending reset forgetSession failed: ${it.javaClass.simpleName}") }
                .isSuccess
            clearLocalAccountData(sessionCleared = sessionCleared)
        }
    }

    private fun clearLocalAccountData(sessionCleared: Boolean = true): Boolean {
        val roomCleared = runCatching {
            serverManager.clearCredentials()
            pluginManager.invalidateAccount()
            clearPluginAccountData(releasePluginSandbox, database::clearAllTables)
        }
            .onFailure { Log.w(TAG, "Failed to clear Room tables: ${it.javaClass.simpleName}") }
            .isSuccess
        val debridCleared = runCatching { debridManager.applySyncedKeys(emptyMap()) }
            .onFailure { Log.w(TAG, "Failed to clear debrid state: ${it.javaClass.simpleName}") }
            .isSuccess
        val settingsCleared = runCatching {
            settingsStore.flushBlocking()
            settingsStore.reset()
        }
            .onFailure { Log.w(TAG, "Failed to reset SettingsStore: ${it.javaClass.simpleName}") }
            .isSuccess
        val prerequisitesOk = sessionCleared && roomCleared && debridCleared && settingsCleared
        val vaultCleared = if (prerequisitesOk) {
            runCatching {
                vault.commitStrings(mapOf(KEY_RESTORE_PENDING to "true"))
                // Only clear the reset marker atomically once every local cleanup step has succeeded.
                vault.commitRemoveExcept(setOf(QuernAccount.KEY_DEVICE_ID, KEY_RESTORE_PENDING))
            }.onFailure { err ->
                Log.w(TAG, "Failed to commit vault reset; retaining pending marker: ${err.javaClass.simpleName}")
            }.isSuccess
        } else {
            // Scrub stale credentials/secrets if vault is healthy, while keeping KEY_RESET_PENDING durable.
            runCatching {
                vault.commitStrings(mapOf(KEY_RESET_PENDING to "true", KEY_RESTORE_PENDING to "true"))
                vault.commitRemoveExcept(setOf(QuernAccount.KEY_DEVICE_ID, KEY_RESET_PENDING, KEY_RESTORE_PENDING))
            }.onFailure { err ->
                Log.w(TAG, "Failed partial vault scrub while retaining pending marker: ${err.javaClass.simpleName}")
            }
            false
        }
        val completed = prerequisitesOk && vaultCleared
        _accountResetPending.value = !completed
        _status.value = SyncStatus()
        _addonsApplied.tryEmit(Unit)
        _secretsApplied.tryEmit(Unit)
        return completed
    }

    /** Pull everything newer from the server, then upload local changes and refresh this device's row. */
    suspend fun syncNow(confirmed: FreshStartOffer? = null) {
        if (!account.state.value.isSignedIn) return
        lock.withLock {
            val session = account.state.value
            if (!session.isSignedIn || hasPendingAccountReset()) return
            val userId = session.userId
            if (vault.getString(KEY_SYNC_USER) != userId) {
                resetSyncState(userId)
            }
            if (confirmed != null && (confirmed !== _status.value.freshStart ||
                    confirmed.generation != session.sessionGeneration)) return
            _status.value = _status.value.copy(running = true, freshStart = null)
            val error = runStep {
                val privateError = pullAll(confirmed)
                val blocked = privateError != null || _status.value.keyMismatch || confirmed != null
                PasswordRecovery.publish(activeSections, blocked, { it.encrypted },
                    { pushIfChanged(it) }, ::writeDeviceRow)
                if (privateError != null) throw AccountException(privateError, "Private sync incomplete")
                if (!_status.value.keyMismatch) pluginManager.restoreAccepted()
            }
            val currentSession = account.state.value
            if (currentSession.isSignedIn && currentSession.userId == userId) {
                finish(error, userId)
            }
        }
    }

    private suspend fun pushChangesNow() {
        if (!account.state.value.isSignedIn) return
        lock.withLock {
            val session = account.state.value
            if (!session.isSignedIn || hasPendingAccountReset() ||
                vault.getString(KEY_SYNC_USER) != session.userId) return
            val error = runStep {
                PasswordRecovery.publish(activeSections, recoveryPending(), { it.encrypted },
                    { pushIfChanged(it) }, {})
            }
            if (error != null) _status.value = _status.value.copy(lastError = error)
        }
    }

    private suspend fun runStep(block: suspend () -> Unit): AccountError? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: AccountException) {
        Log.w(TAG, "Sync failed: ${e.reason}")
        e.reason
    } catch (e: IOException) {
        Log.w(TAG, "Sync network error: ${e.javaClass.simpleName}")
        AccountError.NETWORK
    } catch (e: Exception) {
        Log.w(TAG, "Sync error: ${e.javaClass.simpleName}")
        AccountError.SERVER
    }

    private fun finish(error: AccountError?, userId: String) {
        val now = System.currentTimeMillis()
        if (error == null) vault.putString(KEY_LAST_SYNC, now.toString())
        _status.value = _status.value.copy(
            running = false,
            firstPullAttemptedFor = userId,
            lastError = error,
            lastSyncAt = if (error == null) now else _status.value.lastSyncAt
        )
    }

    // ---------------------------------------------------------------- pull

    private fun recoveryPending(): Boolean {
        if (vault.getString(KEY_SYNC_USER) != account.state.value.userId) return true
        val key = account.encryptionKey() ?: return true
        return try {
            PasswordRecovery.needsVerification(key, vault.getString(KEY_FINGERPRINT),
                vault.getString(KEY_RESTORE_PENDING).isNotBlank(), _status.value.keyMismatch)
        } finally {
            key.fill(0)
        }
    }

    private suspend fun pullAll(confirmed: FreshStartOffer?): AccountError? {
        val verify = recoveryPending()
        val started = SystemClock.elapsedRealtime()
        var revisionsMs = 0L
        var rowsMs = 0L
        var addonsMs = 0L
        var addonCount = 0
        try {
            val revisions = fetchRows(select = "section,revision,encrypted", sections = null)
                .associateBy { it.section }
            revisionsMs = SystemClock.elapsedRealtime() - started
            val stale = activeSections.filter { section ->
                val remote = revisions[section.key] ?: return@filter false
                PasswordRecovery.needsPull(remote.revision, lastRevision(section), section.encrypted, verify) ||
                    (section == Section.ADDONS && isAddonsPullIncomplete())
            }
            if (stale.isEmpty() && !verify) return null

            val rowsStarted = SystemClock.elapsedRealtime()
            val rows = if (stale.isEmpty()) emptyMap() else fetchRows(
                select = "section,revision,encrypted,payload,updated_at",
                sections = stale.map { it.key }
            ).associateBy { it.section }
            rowsMs = SystemClock.elapsedRealtime() - rowsStarted
            check(stale.all { it.key in rows })
            if (!verify) rows[Section.ADDONS.key]?.let { row ->
                val addonsStarted = SystemClock.elapsedRealtime()
                applyRow(Section.ADDONS, row)
                addonsMs = SystemClock.elapsedRealtime() - addonsStarted
                addonCount = addonDao.getAll().size
            }

            var profilesApplied = false
            stale.forEach { section ->
                if (section != Section.ADDONS && !(verify && section.encrypted)) rows[section.key]?.let { row ->
                    applyRow(section, row)
                    if (section == Section.PROFILES) profilesApplied = true
                }
            }
            // An unfinished private recovery must not prevent public uploads or device presence.
            val privateError = runStep {
                try {
                    if (verify) verifyPrivateRows(rows, confirmed)
                    else if (_status.value.keyMismatch) verifyPrivateRows(fetchPrivateRows(), null)
                } catch (_: ConflictException) {
                    // Read the CAS winner without carrying consent to a new revision.
                    verifyPrivateRows(fetchPrivateRows(), null, allowAutomatic = false)
                }
            }
            if (profilesApplied) _profilesAppliedCount.value += 1
            return privateError
        } finally {
            val totalMs = SystemClock.elapsedRealtime() - started
            Log.i(TAG, "pullAll took $totalMs ms (revisions $revisionsMs ms, rows $rowsMs ms, addons $addonsMs ms, n=$addonCount)")
        }
    }

    private suspend fun fetchPrivateRows() = fetchRows(
        "section,revision,encrypted,payload,updated_at", activeSections.filter { it.encrypted }.map { it.key }
    ).associateBy { it.section }

    private suspend fun verifyPrivateRows(
        rows: Map<String, RemoteRow>, confirmed: FreshStartOffer?, allowAutomatic: Boolean = true
    ) {
        val sections = activeSections.filter { it.encrypted }.associateBy { it.key }
        val key = checkNotNull(account.encryptionKey())
        try {
            var nextOffer: FreshStartOffer? = null
            val complete = PasswordRecovery.reconcile(
                rows = sections.keys.mapNotNull(rows::get), key = key,
                previous = if (allowAutomatic) vault.getString(KEY_FINGERPRINT) else "",
                signedInAt = account.signedInAtMs(),
                restoring = vault.getString(KEY_RESTORE_PENDING).isNotBlank(),
                local = { name ->
                    check(vault.getString(KEY_REPLACE_PENDING).isBlank())
                    check(name != Section.ADDONS.key || !isAddonsPullIncomplete())
                    buildLocal(sections.getValue(name))
                },
                revision = { lastRevision(sections.getValue(it)) }, incompleteAddons = ::isAddonsPullIncomplete,
                generation = account.state.value.sessionGeneration,
                confirmed = confirmed, offer = { nextOffer = it },
                apply = { row, obj ->
                    val section = sections.getValue(row.section)
                    applyDecoded(section, row, obj)
                    check(section != Section.ADDONS || !isAddonsPullIncomplete())
                },
                replace = { row, copy ->
                    val section = sections.getValue(row.section)
                    val revision = upload(section, copy, row.revision)
                    vault.commitStrings(mapOf(KEY_REV + row.section to revision.toString(),
                        KEY_HASH + row.section to hash(copy)))
                },
                checkpoint = { vault.commitStrings(mapOf(KEY_FINGERPRINT to it, KEY_RESTORE_PENDING to "")) }
            )
            _status.value = _status.value.copy(keyMismatch = !complete, freshStart = nextOffer)
        } finally {
            key.fill(0)
        }
    }

    private suspend fun pullSection(s: Section) {
        val row = fetchRows(select = "section,revision,encrypted,payload,updated_at", sections = listOf(s.key)).firstOrNull()
        if (row == null) {
            // Row is gone on the server (e.g. account data deleted): upload again from scratch.
            setLastRevision(s, 0L)
            setLocalHash(s, "")
            if (s == Section.ADDONS) clearAddonsRecovery()
            return
        }
        applyRow(s, row)
        if (s == Section.PROFILES) _profilesAppliedCount.value += 1
    }

    private suspend fun applyRow(s: Section, row: RemoteRow) {
        if (s.encrypted) require(row.encrypted)
        val text = row.payload ?: return
        val plain = if (row.encrypted) {
            val key = account.encryptionKey() ?: return
            val decrypted = AccountCrypto.decrypt(text, key)
            key.fill(0)
            if (decrypted == null) {
                _status.value = _status.value.copy(keyMismatch = true)
                return
            }
            decrypted
        } else {
            text
        }
        val obj = runCatching { json.parseToJsonElement(plain).asJsonObjectOrNull() }.getOrNull() ?: return
        applyDecoded(s, row, obj)
    }

    private suspend fun applyDecoded(s: Section, row: RemoteRow, obj: JsonObject) {
        // First time this device meets the account: keep what it already has next to the server copy.
        val firstLink = PasswordRecovery.firstLink(lastRevision(s), localHash(s),
            vault.getString(KEY_RESTORE_PENDING).isNotBlank())
        // True when this device holds something newer than the server copy and must upload after applying.
        var needsUpload = firstLink && s != Section.SETTINGS && !s.isDeviceSettings
        when (s) {
            Section.ADDONS -> {
                val result = applyAddons(
                    obj = obj,
                    union = firstLink,
                    userId = account.state.value.userId
                )
                _addonsApplied.tryEmit(Unit)
                if (!result.allResolved) {
                    // At least one remote addon manifest failed to fetch transiently: keep the old
                    // revision so the next sync retries it, and keep durable recovery state active.
                    Log.w(TAG, "Addons pull incomplete at revision ${row.revision}; deferring revision advance")
                    return
                }
                if (result.needsUpload) needsUpload = true
                val nextHash = if (needsUpload) "" else hash(buildLocal(s))
                vault.commitStrings(
                    mapOf(
                        KEY_REV + s.key to row.revision.toString(),
                        KEY_HASH + s.key to nextHash,
                        KEY_ADDONS_RECOVERY to ""
                    )
                )
                Log.i(TAG, "Applied ${s.key} revision ${row.revision}")
                return
            }
            Section.PLUGINS -> {
                val remote = PluginSync.decode(obj)
                pluginManager.mergeSync(remote)
                // Hash the server snapshot so a concurrent local edit stays dirty.
                vault.commitStrings(mapOf(KEY_REV + s.key to row.revision.toString(),
                    KEY_HASH + s.key to hash(PluginSync.encode(remote))))
                return
            }
            Section.SETTINGS -> obj.objOrNull("values")?.let(settingsStore::applySyncSettingsValues)
            Section.SETTINGS_TV, Section.SETTINGS_PHONE ->
                obj.objOrNull("values")?.let(settingsStore::applySyncDeviceSettingsValues)
            Section.COLLECTIONS -> {
                val incoming = runCatching { collectionStore.decode(obj.toString()) }.getOrNull() ?: return
                collectionStore.update { local ->
                    if (firstLink) (incoming + local).distinctBy { it.id }.take(100) else incoming
                }
            }
            Section.PROFILES -> applyProfiles(obj, union = firstLink)
            Section.SECRETS -> {
                applySecrets(obj, union = firstLink)
                _secretsApplied.tryEmit(Unit)
            }
            Section.FAVORITES, Section.PROGRESS -> needsUpload = mergeItems(s, obj)
        }

        setLastRevision(s, row.revision)
        Log.i(TAG, "Applied ${s.key} revision ${row.revision}")
        // An empty hash makes the next push upload this device's (merged) copy.
        setLocalHash(s, if (needsUpload) "" else hash(buildLocal(s)))
    }

    /**
     * Per-item merge for favorites and progress: for each (profileId, contentId) the newest
     * `updatedAt` wins, deletions included. Remote winners are written to Room (deletions become
     * local tombstones so they keep spreading). Returns true when the local copy has items that are
     * newer than, or missing from, the server copy.
     */
    private suspend fun mergeItems(s: Section, remoteObj: JsonObject, restoring: Boolean = false): Boolean {
        val origins = serverManager.configuredOrigins()
        val remote = itemsByKey(remoteObj)
        val local = itemsByKey(buildLocal(s))
        val kind = if (s == Section.FAVORITES) KIND_FAVORITE else KIND_PROGRESS
        var localWins = local.keys.any { it !in remote }

        for ((key, raw) in remote) {
            val r = raw.cleanSyncedMediaUrls(origins)
            // Force a clean write-back even when timestamps tie and the local item wins.
            if (r["posterUrl"] != raw["posterUrl"] || r["backdropUrl"] != raw["backdropUrl"]) localWins = true
            val l = local[key]
            val rTime = r.updatedAt()
            val lTime = l?.updatedAt() ?: Long.MIN_VALUE
            if (l != null && shouldKeepLocalItem(lTime, l.isDeleted(), rTime, r.isDeleted(), restoring)) {
                if (lTime > rTime) localWins = true
                continue
            }
            val (profileId, contentId) = key
            if (r.isDeleted()) {
                if (s == Section.FAVORITES) favoriteDao.delete(profileId, contentId) else historyDao.delete(profileId, contentId)
                tombstoneDao.upsert(TombstoneEntity(kind, profileId, contentId, rTime))
            } else {
                tombstoneDao.delete(kind, profileId, contentId)
                if (s == Section.FAVORITES) {
                    favoriteDao.upsert(
                        FavoriteEntity(
                            profileId = profileId,
                            contentId = contentId,
                            title = r.str("title"),
                            mediaType = r.str("mediaType").ifBlank { "movie" },
                            posterUrl = r.strOrNull("posterUrl"),
                            backdropUrl = r.strOrNull("backdropUrl"),
                            year = r.strOrNull("year"),
                            rating = r.strOrNull("rating"),
                            origin = r.str("origin").ifBlank { "ADDON" },
                            sourceId = r.strOrNull("sourceId"),
                            addedAt = rTime
                        )
                    )
                } else {
                    // The stream URL is never synced (it may hold tokens): keep this device's own.
                    val existing = historyDao.getById(profileId, contentId)
                    historyDao.upsert(
                        WatchHistoryEntity(
                            profileId = profileId,
                            contentId = contentId,
                            title = r.str("title"),
                            mediaType = r.str("mediaType").ifBlank { "movie" },
                            posterUrl = r.strOrNull("posterUrl"),
                            backdropUrl = r.strOrNull("backdropUrl"),
                            positionMs = r.longOrNull("positionMs") ?: 0L,
                            durationMs = r.longOrNull("durationMs") ?: 0L,
                            episodeId = r.strOrNull("episodeId"),
                            episodeLabel = r.strOrNull("episodeLabel"),
                            lastStreamUrl = existing?.lastStreamUrl.cleanServerUrl(contentId, origins),
                            updatedAt = rTime
                        )
                    )
                }
            }
        }
        return localWins
    }

    private fun itemsByKey(obj: JsonObject): Map<Pair<String, String>, JsonObject> =
        obj.arrOrNull("items").orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { o ->
                val pid = o.strOrEmpty("profileId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val cid = o.strOrEmpty("contentId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                (pid to cid) to o
            }
            .toMap()

    private fun JsonObject.updatedAt(): Long = this.longOrNull("updatedAt") ?: 0L
    private fun JsonObject.isDeleted(): Boolean = this.boolOrNull("deleted") == true

    private suspend fun applySecrets(
        obj: JsonObject,
        union: Boolean,
        saveServer: suspend (MediaServerConfig) -> Unit = serverManager::saveServer
    ) {
        // Debrid: whole map, blank/missing = removed (union keeps keys only this device has).
        val remoteDebrid = obj.objOrNull("debrid").orEmpty().mapNotNull { (name, value) ->
            val type = runCatching { DebridServiceType.valueOf(name) }.getOrNull() ?: return@mapNotNull null
            type to value.asJsonPrimitiveOrNull()?.contentOrNull.orEmpty()
        }.toMap().filterValues { it.isNotBlank() }
        val debrid = if (union) {
            DebridServiceType.entries.associateWith { debridManager.getApiKey(it) }.filterValues { it.isNotBlank() } + remoteDebrid
        } else {
            remoteDebrid
        }
        debridManager.applySyncedKeys(debrid)
        scope.launch { runSuspendCatching { debridManager.refreshAllStatuses() } }

        // Media servers, by id.
        val remoteServers = obj.arrOrNull("servers").orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val type = runCatching { MediaServerType.valueOf(o.str("type")) }.getOrNull() ?: return@mapNotNull null
            MediaServerConfig(
                id = id,
                name = o.str("name"),
                type = type,
                baseUrl = o.str("baseUrl"),
                apiKeyOrToken = o.str("token"),
                username = o.str("username"),
                password = o.str("password"),
                userId = o.str("userId"),
                enabled = o.boolOrNull("enabled") ?: true
            )
        }
        val localServers = serverManager.getAllServers()
        remoteServers.forEach { r ->
            if (localServers.firstOrNull { it.id == r.id } != r) saveServer(r)
        }
        if (!union) {
            val keep = remoteServers.map { it.id }.toSet()
            localServers.filter { it.id !in keep }.forEach { serverManager.deleteServer(it.id) }
        }

        // TMDB.
        obj.objOrNull("tmdb")?.let { t ->
            val apiKey = t.str("apiKey")
            if (!(union && apiKey.isBlank())) {
                tmdbClient.saveConfig(TmdbConfig(apiKey = apiKey, language = t.str("language").ifBlank { "en-US" }))
            }
        }

        // Trakt.
        obj.objOrNull("trakt")?.let { t ->
            val state = TraktAuthState(
                clientId = t.str("clientId"),
                clientSecret = t.str("clientSecret"),
                accessToken = t.str("accessToken"),
                refreshToken = t.str("refreshToken"),
                username = t.str("username").takeIf { it.isNotBlank() }
            )
            if (!(union && state.clientId.isBlank() && state.accessToken.isBlank())) {
                traktClient.applySyncedState(state)
            }
        }

        // Profile PIN hashes. Only accept real hashes, never a plaintext PIN.
        val pins = obj.objOrNull("profilePins").orEmpty()
            .mapValues { it.value.asJsonPrimitiveOrNull()?.contentOrNull }
            .filterValues { PinHasher.isHashed(it) }
        settingsStore.update { cur ->
            cur.copy(profiles = cur.profiles.map { p ->
                val pin = pins[p.id] ?: if (union) p.pinCode else null
                if (pin == p.pinCode) p else p.copy(pinCode = pin)
            })
        }
    }

    private fun JsonObject.str(name: String): String = this.strOrEmpty(name)

    private data class AddonsRecoveryState(
        val userId: String,
        val inProgress: Boolean,
        val pendingUrls: List<String>,
        val appliedRemoteUrls: List<String>,
        val baselineHash: String?,
        val localEdited: Boolean
    )

    private data class ApplyAddonsResult(
        val allResolved: Boolean,
        val needsUpload: Boolean
    )

    /**
     * Reconciles remote addons against local Room storage.
     * When any remote manifest fails transiently, persists account-scoped recovery state BEFORE
     * mutating Room/Settings so recovery survives process death, distinguishes user removals from
     * never-downloaded remote manifests, and guards uploads until reconciliation completes.
     */
    private suspend fun applyAddons(
        obj: JsonObject,
        union: Boolean,
        userId: String,
        restoring: Boolean = false,
        prepared: Map<String, Pair<InstalledAddon, String>>? = null
    ): ApplyAddonsResult {
        val remote = obj.arrOrNull("addons").orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { a ->
                val rawUrl = a.strOrNull("manifestUrl")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val url = addonRepository.normalizeManifestUrl(rawUrl)
                Triple(url, a.boolOrNull("enabled") ?: true, a.intOrNull("order") ?: Int.MAX_VALUE)
            }
            .sortedBy { it.third }
        val hidden = obj.arrOrNull("hiddenCatalogKeys").orEmpty()
            .mapNotNull { it.asJsonPrimitiveOrNull()?.contentOrNull }
            .toSet()
        val hasRemoteRowOrder = obj.containsKey("homeRowOrder")
        val remoteRowOrder = obj.arrOrNull("homeRowOrder").orEmpty()
            .mapNotNull { it.asJsonPrimitiveOrNull()?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            .distinct()

        val existingRecovery = currentAddonsRecovery(userId)
        val initialLocal = addonDao.getAll()
        val initialLocalUrls = initialLocal.map { it.manifestUrl }
        val installed = initialLocalUrls.toMutableSet()

        val existingPending = existingRecovery?.pendingUrls?.toSet().orEmpty()
        val existingApplied = existingRecovery?.appliedRemoteUrls?.toSet().orEmpty()
        val hasLocalEdits = existingRecovery != null && (
            existingRecovery.localEdited ||
                (existingRecovery.baselineHash != null && hash(buildLocal(Section.ADDONS)) != existingRecovery.baselineHash) ||
                existingApplied.any { it !in installed }
            )

        // Fetch only remote addons not installed locally that were NEVER successfully applied yet
        // (or are still pending). Skip URLs in existingApplied that the user explicitly removed.
        val toFetch = remote.map { it.first }.distinct().filter { url ->
            url !in installed && (existingRecovery == null || url in existingPending || url !in existingApplied)
        }
        val alreadyInstalledRemote = remote.map { it.first }.distinct().filter { it in installed }

        val fetched = prepared ?: coroutineScope {
            val limiter = Semaphore(6)
            toFetch.associateWith { url ->
                async {
                    limiter.withPermit {
                        try {
                            addonRepository.fetchAddonManifest(url, timeoutMs = 8_000L)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
            }.mapValues { (_, task) -> task.await() }
        }

        val failedUrls = LinkedHashSet<String>()
        val fetchedUrls = LinkedHashSet<String>()
        for (url in toFetch) {
            if (fetched[url] != null) fetchedUrls += url else failedUrls += url
        }

        // Always persist an account-scoped in-progress checkpoint BEFORE the first Room or Settings
        // mutation, including when every manifest fetch succeeded. If this commit fails, abort before
        // mutating Room or Settings so partial state can never become visible unguarded.
        if (userId.isNotBlank()) {
            persistAddonsRecovery(
                AddonsRecoveryState(
                    userId = userId,
                    inProgress = true,
                    pendingUrls = (failedUrls + fetchedUrls).toList(),
                    appliedRemoteUrls = (existingApplied + alreadyInstalledRemote).distinct(),
                    baselineHash = existingRecovery?.baselineHash,
                    localEdited = hasLocalEdits
                )
            )
        }

        // Fetch outside the transaction. A backup section must commit all its rows together.
        suspend fun persist(): ApplyAddonsResult {
            if (restoring) require(failedUrls.isEmpty())
            // Persist fetched manifests and track what succeeded vs failed.
            val resolved = LinkedHashMap<String, Boolean>()
            val newlyInstalled = LinkedHashMap<String, Boolean>()
            for ((url, enabled, _) in remote) {
                when {
                    url in installed -> resolved[url] = enabled
                    url in toFetch -> {
                        val saved = fetched[url]?.let { manifest ->
                            try {
                                addonRepository.storeFetchedAddon(manifest).manifestUrl.also {
                                    installed += it
                                    newlyInstalled[it] = enabled
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        }
                        if (saved != null) {
                            resolved[saved] = enabled
                        } else {
                            failedUrls += url
                        }
                    }
                    // Otherwise: URL was already applied before recovery and removed locally -> do not reinstall.
                }
            }

            if (restoring) require(failedUrls.isEmpty())
            if (hasLocalEdits) {
                // Preserve local additions, removals, enabled flags, relative order, hidden catalogs,
                // and homeRowOrder while integrating any remote addons that recovered on retry.
                newlyInstalled.forEach { (url, enabled) ->
                    addonDao.setEnabled(url, enabled)
                }
                val finalOrder = initialLocalUrls + newlyInstalled.keys.filterNot { it in initialLocalUrls }
                finalOrder.forEachIndexed { index, url ->
                    addonDao.setPriority(url, index)
                }
            } else {
                val local = addonDao.getAll()
                if (!union) {
                    local.filter { it.manifestUrl !in resolved }.forEach { addonDao.delete(it.manifestUrl) }
                }
                val order = resolved.keys.toList() +
                    if (union) local.map { it.manifestUrl }.filter { it !in resolved } else emptyList()
                order.forEachIndexed { index, url ->
                    addonDao.setPriority(url, index)
                    resolved[url]?.let { addonDao.setEnabled(url, it) }
                }
                settingsStore.update { cur ->
                    val nextRowOrder = when {
                        union -> (remoteRowOrder + cur.homeRowOrder).distinct()
                        hasRemoteRowOrder -> remoteRowOrder
                        else -> cur.homeRowOrder
                    }
                    cur.copy(
                        hiddenCatalogKeys = if (union) cur.hiddenCatalogKeys + hidden else hidden,
                        homeRowOrder = nextRowOrder
                    )
                }
            }

            if (failedUrls.isNotEmpty()) {
                if (userId.isNotBlank()) {
                    val appliedNow = (existingApplied + alreadyInstalledRemote + newlyInstalled.keys - failedUrls).distinct()
                    val updatedBaseline = if (hasLocalEdits) {
                        existingRecovery?.baselineHash
                    } else {
                        hash(buildLocal(Section.ADDONS))
                    }
                    persistAddonsRecovery(
                        AddonsRecoveryState(
                            userId = userId,
                            inProgress = false,
                            pendingUrls = failedUrls.toList(),
                            appliedRemoteUrls = appliedNow,
                            baselineHash = updatedBaseline,
                            localEdited = hasLocalEdits
                        )
                    )
                }
                return ApplyAddonsResult(allResolved = false, needsUpload = false)
            }

            return ApplyAddonsResult(
                allResolved = true,
                needsUpload = union || hasLocalEdits
            )
        }
        return if (restoring) database.withTransaction { persist() } else persist()
    }

    private fun sanitizeHttpsImageUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= 2048 } ?: return null
        return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed else null
    }

    private fun applyProfiles(obj: JsonObject, union: Boolean) {
        val remote = obj.arrOrNull("profiles").orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { p ->
                val id = p.strOrNull("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = p.strOrNull("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                UserProfile(
                    id = id,
                    name = name.take(40),
                    avatarColorHex = p.longOrNull("avatarColorHex") ?: 0xFF345372L,
                    avatarKey = p.strOrNull("avatarKey"),
                    avatarUrl = sanitizeHttpsImageUrl(p.strOrNull("avatarUrl")),
                    backgroundKey = com.quern.app.domain.model.AppThemePreset.migrateBackgroundKey(
                        p.strOrNull("backgroundKey")?.take(32)
                    ),
                    backgroundUrl = sanitizeHttpsImageUrl(p.strOrNull("backgroundUrl"))
                )
            }
            .distinctBy { it.id }
        if (remote.isEmpty()) return
        settingsStore.update { cur ->
            val localById = cur.profiles.associateBy { it.id }
            // PIN hashes never travel in this section: keep this device's PIN for known profiles.
            val merged = remote.map { r ->
                localById[r.id]?.copy(
                    name = r.name,
                    avatarColorHex = r.avatarColorHex,
                    avatarKey = r.avatarKey,
                    avatarUrl = r.avatarUrl,
                    backgroundKey = r.backgroundKey,
                    backgroundUrl = r.backgroundUrl
                ) ?: r
            }
            val remoteIds = merged.map { it.id }.toSet()
            val profiles = if (union) merged + cur.profiles.filter { it.id !in remoteIds } else merged
            val active = if (profiles.any { it.id == cur.activeProfileId }) cur.activeProfileId else profiles.first().id
            cur.copy(profiles = profiles, activeProfileId = active)
        }
    }

    // ---------------------------------------------------------------- push

    private suspend fun pushIfChanged(s: Section, requireSaved: Boolean = false) {
        // A storage failure or process death during Replace must not publish partial data.
        if (vault.getString(KEY_REPLACE_PENDING).isNotBlank()) {
            if (requireSaved) throw AccountException(AccountError.SERVER, "Local restore incomplete")
            return
        }
        if (s == Section.ADDONS && isAddonsPullIncomplete()) {
            if (requireSaved) {
                throw AccountException(AccountError.SERVER, "Addons pull incomplete; cannot confirm addon changes are saved")
            }
            Log.w(TAG, "Skipping addons push while previous pull was incomplete")
            return
        }
        if (s.encrypted && _status.value.keyMismatch) {
            if (requireSaved) throw AccountException(AccountError.WRONG_CREDENTIALS, "Cannot save encrypted data")
            return
        }
        val local = buildLocal(s)
        val h = hash(local)
        if (!PasswordRecovery.dirty(h, localHash(s))) return
        try {
            val newRevision = upload(s, local)
            setLastRevision(s, newRevision)
            setLocalHash(s, h)
            Log.i(TAG, "Uploaded ${s.key} -> revision $newRevision")
        } catch (e: ConflictException) {
            // Preserve unsaved local edits so the user can cancel and resolve the conflict.
            if (requireSaved) throw e
            // Another device wrote first. Last writer wins per section, and theirs is newer.
            pullSection(s)
        }
    }

    private suspend fun upload(s: Section, local: JsonObject, lastRev: Long = lastRevision(s)): Long {
        val payload = if (s.encrypted) {
            val key = account.encryptionKey() ?: throw AccountException(AccountError.WRONG_CREDENTIALS, "No key")
            AccountCrypto.encrypt(local.toString(), key).also { key.fill(0) }
        } else {
            local.toString()
        }
        val userId = account.state.value.userId
        val insert = lastRev == 0L
        val body = buildJsonObject {
            if (insert) {
                put("user_id", userId)
                put("section", s.key)
            }
            put("payload", payload)
            put("encrypted", s.encrypted)
            put("updated_by", account.deviceId)
        }.toString().toRequestBody(JSON_MEDIA)
        // Insert a new row, or update only if nobody else changed it since our last revision.
        val url = if (insert) {
            "$baseUrl/rest/v1/$TABLE".toHttpUrl()
        } else {
            "$baseUrl/rest/v1/$TABLE".toHttpUrl().newBuilder()
                .addQueryParameter("user_id", "eq.$userId")
                .addQueryParameter("section", "eq.${s.key}")
                .addQueryParameter("revision", "eq.$lastRev")
                .build()
        }
        account.authorizedCall { token ->
            val builder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Prefer", "return=representation")
            if (insert) builder.post(body).build() else builder.patch(body).build()
        }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 409) throw ConflictException()
            if (!resp.isSuccessful) throw httpError(resp.code)
            val row = runCatching {
                json.parseToJsonElement(text).asJsonArrayOrNull()?.firstOrNull()?.asJsonObjectOrNull()
            }.getOrNull()
                ?: throw ConflictException() // PATCH matched nothing: the revision moved on
            return row.longOrNull("revision") ?: (lastRev + 1)
        }
    }

    private suspend fun writeDeviceRow() {
        val body = buildJsonObject {
            put("user_id", account.state.value.userId)
            put("section", "device_${account.deviceId}")
            put("payload", buildJsonObject {
                put("formatVersion", 1)
                put("name", deviceName())
                put("model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                put("platform", if (isTv()) "android-tv" else "android")
                put("appVersion", BuildConfig.VERSION_NAME)
                put("lastSeen", System.currentTimeMillis())
            }.toString())
            put("encrypted", false)
            put("updated_by", account.deviceId)
        }.toString().toRequestBody(JSON_MEDIA)
        account.authorizedCall { token ->
            Request.Builder()
                .url("$baseUrl/rest/v1/$TABLE?on_conflict=user_id,section")
                .header("Authorization", "Bearer $token")
                .header("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(body)
                .build()
        }.use { resp -> if (!resp.isSuccessful) throw httpError(resp.code) }
    }

    // ---------------------------------------------------------------- local snapshots

    private val backupAttempts = BackupAttempts()
    private val backupDevice get() = if (isTv()) "tv" else "phone"

    internal suspend fun exportBackup(password: String?, repeat: String?): ByteArray = withContext(Dispatchers.IO) {
        require(password == repeat && (password == null || password.isNotBlank()))
        lock.withLock {
            check(!hasPendingAccountReset())
            val parts = linkedMapOf<String, JsonObject>()
            for (s in Section.entries) {
                if (s == Section.SECRETS) continue
                parts[s.key] = if (s.isDeviceSettings && s != deviceSettingsSection) {
                    buildJsonObject { put("formatVersion", 1); put("values", JsonObject(emptyMap())) }
                } else buildLocal(s)
            }
            parts["servers"] = buildJsonObject {
                put("formatVersion", 1)
                put("servers", buildJsonArray {
                    database.mediaServerDao().getAll().forEach { server ->
                        add(buildJsonObject {
                            put("id", server.id)
                            put("type", server.type)
                            put("name", server.name)
                            put("baseUrl", FullBackup.cleanBase(server.baseUrl))
                            put("enabled", server.enabled)
                        })
                    }
                })
            }
            FullBackup.encode(parts, password?.let { buildSecrets() }, password, backupDevice, BuildConfig.VERSION_NAME)
        }
    }

    internal suspend fun previewBackup(bytes: ByteArray) = withContext(Dispatchers.IO) {
        FullBackup.parse(bytes, backupDevice)
    }

    internal suspend fun unlockBackup(plan: BackupPlan, password: String) = withContext(Dispatchers.Default) {
        FullBackup.unlock(plan, password, backupDevice, backupAttempts)
            ?: throw BackupFailure("password", backupAttempts.remaining())
    }

    internal suspend fun restoreBackup(plan: BackupPlan, password: String, replace: Boolean, confirmation: String) =
        withContext(Dispatchers.IO + NonCancellable) {
            require(!replace || confirmation == "Replace")
            val skipped = plan.bad.toMutableSet()
            lock.withLock {
                check(!hasPendingAccountReset())
                val sections = plan.sections
                check(!plan.needsPassword)
                val secrets = (sections["secrets"] as? JsonObject)?.let {
                    if (plan.unlocked) it else backupAttempts.unlock(it, password)
                }
                if (plan.hasSecrets && secrets == null) {
                    if (replace) throw BackupFailure("password", backupAttempts.remaining())
                    skipped += "secrets"
                }
                suspend fun write(prepared: Replacement<Pair<InstalledAddon, String>>?) {
                    if (replace) {
                        vault.commitStrings(mapOf(KEY_REPLACE_PENDING to "true"))
                        // Never sign out or delete the account. Keep its session and section revisions.
                        serverManager.clearCredentials()
                        pluginManager.invalidateAccount()
                        clearPluginAccountData(releasePluginSandbox, database::clearAllTables)
                        debridManager.applySyncedKeys(emptyMap())
                        settingsStore.flush()
                        settingsStore.reset()
                        vault.clearForBackupReplace()
                    }
                    suspend fun restore(key: String, action: suspend (JsonObject) -> Unit) {
                        val obj = sections[key] as? JsonObject ?: return
                        try {
                            action(obj)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            if (replace) throw BackupFailure(key, duringWrite = true)
                            skipped += key
                        }
                    }
                    restore("settings") { settingsStore.applySyncSettingsValues(it.getValue("values") as JsonObject) }
                    restore(deviceSettingsSection.key) {
                        settingsStore.applySyncDeviceSettingsValues(it.getValue("values") as JsonObject)
                    }
                    restore("profiles") { applyProfiles(it, union = !replace) }
                    suspend fun serverSection(action: suspend (suspend (MediaServerConfig) -> Unit) -> Unit) {
                        serverManager.withBackupWriter { save -> database.withTransaction { action(save) } }
                    }
                    restore("servers") { obj ->
                        serverSection { save ->
                            val dao = database.mediaServerDao()
                            val known = dao.getAll().associateBy { it.id }
                            for (el in obj.arrOrNull("servers").orEmpty()) {
                                val row = el as JsonObject
                                val id = row.str("id")
                                // Never redirect existing vault credentials to an imported address.
                                if (id in known) continue
                                save(MediaServerConfig(
                                    id = id, name = row.str("name"), type = MediaServerType.valueOf(row.str("type")),
                                    baseUrl = FullBackup.cleanBase(row.str("baseUrl")), enabled = row.boolOrNull("enabled") ?: true
                                ))
                            }
                        }
                    }
                    if (secrets != null) restore("secrets") {
                        serverSection { save -> applySecrets(secrets, union = true, saveServer = save) }
                    }
                    restore("addons") {
                        applyAddons(it, union = !replace, userId = "", restoring = true, prepared = prepared?.manifests)
                    }
                    restore("collections") { obj ->
                        val incoming = prepared?.collections ?: collectionStore.decode(obj.toString())
                        collectionStore.update { local ->
                            if (replace) incoming else (incoming + local).distinctBy { it.id }.take(100)
                        }
                    }
                    restore("plugins") { pluginManager.mergeSync(prepared?.plugins ?: PluginSync.decode(it)) }
                    for (section in listOf(Section.FAVORITES, Section.PROGRESS)) {
                        restore(section.key) { obj ->
                            database.withTransaction { mergeItems(section, obj, restoring = true) }
                        }
                    }
                    settingsStore.flush()
                    if (replace) vault.commitStrings(mapOf(KEY_REPLACE_PENDING to ""))
                    _addonsApplied.tryEmit(Unit)
                    _secretsApplied.tryEmit(Unit)
                    scope.launch {
                        pushChangesNow()
                        if ("plugins" in plan.sections) runSuspendCatching { pluginManager.restoreAccepted() }
                    }
                }
                if (replace) {
                    withPreparedReplacement(
                        plan, deviceSettingsSection.key, collectionStore::decode,
                        addonRepository::normalizeManifestUrl,
                        fetch = { url -> addonRepository.fetchAddonManifest(url, timeoutMs = 8_000L) },
                        connected = {
                            context.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null
                        },
                        commit = {
                            try {
                                write(it)
                            } catch (e: BackupFailure) {
                                throw e
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                throw BackupFailure("storage", duringWrite = true)
                            }
                        }
                    )
                } else write(null)
            }
            buildJsonObject {
                put("skipped", skipped.joinToString())
                put("locked", backupAttempts.remaining())
            }
        }

    /**
     * Loading may have converted retired themes and background keys. Unedited sections adopt the
     * converted data as already synced, so the conversion alone never uploads. Runs before any
     * user edit can be saved; on failure the stored data stays as it was and the next start retries.
     */
    private fun adoptThemeConversion() {
        val conversion = settingsStore.themeConversion ?: return
        runCatching {
            val changed = HashMap<String, String>()
            fun rebase(s: Section, before: List<JsonObject>, converted: JsonObject) {
                ThemeConversionSync.rebasedHash(localHash(s), before.map(::hash), hash(converted))
                    ?.let { changed[KEY_HASH + s.key] = it }
            }
            conversion.storedTheme?.let { theme ->
                val values = settingsStore.syncSettingsValues(conversion.loaded)
                rebase(
                    Section.SETTINGS,
                    ThemeConversionSync.settingsBefore(values, theme).map(::settingsSection),
                    settingsSection(values)
                )
            }
            conversion.storedProfiles?.let { stored ->
                rebase(Section.PROFILES, listOf(buildProfiles(stored)), buildProfiles(conversion.loaded.profiles))
            }
            if (changed.isNotEmpty()) vault.commitStrings(changed)
            Log.i(TAG, "Theme conversion adopted without upload: ${changed.size} section(s)")
            settingsStore.persistThemeConversion()
        }.onFailure { Log.w(TAG, "Theme conversion not adopted: ${it.javaClass.simpleName}") }
    }

    private fun settingsSection(values: JsonObject): JsonObject = buildJsonObject {
        put("formatVersion", 1)
        put("values", values)
    }

    private fun buildProfiles(profiles: List<UserProfile>): JsonObject = buildJsonObject {
        put("formatVersion", 1)
        put("profiles", buildJsonArray {
            profiles.forEach { p ->
                val cleanAvatarUrl = sanitizeHttpsImageUrl(p.avatarUrl)
                val cleanBackgroundUrl = sanitizeHttpsImageUrl(p.backgroundUrl)
                add(buildJsonObject {
                    put("id", p.id)
                    put("name", p.name)
                    put("avatarColorHex", p.avatarColorHex)
                    put("avatarKey", p.avatarKey?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("avatarUrl", cleanAvatarUrl?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("backgroundKey", p.backgroundKey?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("backgroundUrl", cleanBackgroundUrl?.let { JsonPrimitive(it) } ?: JsonNull)
                })
            }
        })
    }

    private suspend fun buildLocal(s: Section): JsonObject = when (s) {
        Section.ADDONS -> {
            val addons = addonDao.getAll()
            buildJsonObject {
                put("formatVersion", 1)
                put("addons", buildJsonArray {
                    addons.forEachIndexed { index, a ->
                        add(buildJsonObject {
                            put("manifestUrl", a.manifestUrl)
                            put("name", a.name)
                            put("enabled", a.enabled)
                            put("order", index)
                        })
                    }
                })
                put("hiddenCatalogKeys", JsonArray(settingsStore.settings.value.hiddenCatalogKeys.sorted().map { JsonPrimitive(it) }))
                put("homeRowOrder", JsonArray(settingsStore.settings.value.homeRowOrder.map { JsonPrimitive(it) }))
            }
        }
        Section.PLUGINS -> pluginManager.syncPayload()
        Section.SETTINGS -> settingsSection(settingsStore.syncSettingsValues())
        Section.SETTINGS_TV, Section.SETTINGS_PHONE -> buildJsonObject {
            put("formatVersion", 1)
            put("values", settingsStore.syncDeviceSettingsValues())
        }
        Section.PROFILES -> buildProfiles(settingsStore.settings.value.profiles)
        Section.COLLECTIONS -> json.parseToJsonElement(collectionStore.encode(collectionStore.read())) as JsonObject
        Section.SECRETS -> buildSecrets()
        Section.FAVORITES, Section.PROGRESS -> buildItems(s)
    }

    /** Live rows plus tombstones; for each item only the newer of the two. Sorted so the hash is stable. */
    private suspend fun buildItems(s: Section): JsonObject {
        val origins = serverManager.configuredOrigins()
        tombstoneDao.pruneOlderThan(System.currentTimeMillis() - TOMBSTONE_TTL_MS)
        val kind = if (s == Section.FAVORITES) KIND_FAVORITE else KIND_PROGRESS
        val items = HashMap<Pair<String, String>, JsonObject>()
        if (s == Section.FAVORITES) {
            favoriteDao.getAllRows().forEach { f ->
                items[f.profileId to f.contentId] = buildJsonObject {
                    put("profileId", f.profileId)
                    put("contentId", f.contentId)
                    put("title", f.title)
                    put("mediaType", f.mediaType)
                    putOrNull("posterUrl", f.posterUrl)
                    putOrNull("backdropUrl", f.backdropUrl)
                    putOrNull("year", f.year)
                    putOrNull("rating", f.rating)
                    put("origin", f.origin)
                    putOrNull("sourceId", f.sourceId)
                    put("updatedAt", f.addedAt)
                    put("deleted", false)
                }
            }
        } else {
            historyDao.getAllRows().forEach { h ->
                items[h.profileId to h.contentId] = buildJsonObject {
                    put("profileId", h.profileId)
                    put("contentId", h.contentId)
                    put("title", h.title)
                    put("mediaType", h.mediaType)
                    putOrNull("posterUrl", h.posterUrl)
                    putOrNull("backdropUrl", h.backdropUrl)
                    put("positionMs", h.positionMs)
                    put("durationMs", h.durationMs)
                    putOrNull("episodeId", h.episodeId)
                    putOrNull("episodeLabel", h.episodeLabel)
                    put("updatedAt", h.updatedAt)
                    put("deleted", false)
                }
            }
        }
        tombstoneDao.getAll(kind).forEach { t ->
            val key = t.profileId to t.contentId
            val live = items[key]
            if (live == null || live.updatedAt() < t.deletedAt) {
                items[key] = buildJsonObject {
                    put("profileId", t.profileId)
                    put("contentId", t.contentId)
                    put("updatedAt", t.deletedAt)
                    put("deleted", true)
                }
            }
        }
        val sorted = items.entries.sortedWith(compareBy({ it.key.first }, { it.key.second })).map { it.value }
        return buildJsonObject {
            put("formatVersion", 1)
            put("items", JsonArray(sorted.map { it.cleanSyncedMediaUrls(origins) }))
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putOrNull(name: String, value: String?) {
        put(name, value?.let { JsonPrimitive(it) } ?: JsonNull)
    }

    private suspend fun buildSecrets(): JsonObject {
        val servers = serverManager.getAllServers().sortedBy { it.id }
        val trakt = traktClient.getState()
        return buildJsonObject {
            put("formatVersion", 1)
            put("debrid", buildJsonObject {
                DebridServiceType.entries.forEach { type ->
                    val key = debridManager.getApiKey(type)
                    if (key.isNotBlank()) put(type.name, key)
                }
            })
            put("servers", buildJsonArray {
                servers.forEach { s ->
                    add(buildJsonObject {
                        put("id", s.id)
                        put("name", s.name)
                        put("type", s.type.name)
                        put("baseUrl", s.baseUrl)
                        put("username", s.username)
                        put("userId", s.userId)
                        put("password", s.password)
                        put("token", s.apiKeyOrToken)
                        put("enabled", s.enabled)
                    })
                }
            })
            put("tmdb", buildTmdbSecretsJson(tmdbClient))
            put("trakt", buildJsonObject {
                put("clientId", trakt.clientId)
                put("clientSecret", trakt.clientSecret)
                put("accessToken", trakt.accessToken)
                put("refreshToken", trakt.refreshToken)
                put("username", trakt.username.orEmpty())
            })
            put("profilePins", buildJsonObject {
                settingsStore.settings.value.profiles
                    .filter { PinHasher.isHashed(it.pinCode) }
                    .sortedBy { it.id }
                    .forEach { put(it.id, it.pinCode.orEmpty()) }
            })
        }
    }

    // ---------------------------------------------------------------- server rows

    private suspend fun fetchRows(select: String, sections: List<String>?): List<RemoteRow> {
        val url = "$baseUrl/rest/v1/$TABLE".toHttpUrl().newBuilder()
            .addQueryParameter("select", select)
            .addQueryParameter("user_id", "eq.${account.state.value.userId}")
            .apply {
                if (sections != null) addQueryParameter("section", "in.(${sections.joinToString(",")})")
            }
            .build()
        return account.authorizedCall { token ->
            Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
        }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw httpError(resp.code)
            val arr = requireNotNull(json.parseToJsonElement(text).asJsonArrayOrNull())
            arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                RemoteRow(
                    section = o.strOrNull("section") ?: return@mapNotNull null,
                    revision = o.longOrNull("revision") ?: 0L,
                    encrypted = o.boolOrNull("encrypted") ?: false,
                    payload = o.strOrNull("payload"),
                    updatedAtMs = QuernAccount.parseServerTime(o.strOrNull("updated_at"))
                )
            }
        }
    }

    private fun httpError(code: Int) = AccountException(
        when (code) {
            401, 403 -> AccountError.WRONG_CREDENTIALS
            429 -> AccountError.RATE_LIMITED
            else -> AccountError.SERVER
        },
        "HTTP $code"
    )

    // ---------------------------------------------------------------- per-section bookkeeping

    private fun resetSyncState(userId: String) {
        Section.entries.forEach {
            vault.remove(KEY_REV + it.key)
            vault.remove(KEY_HASH + it.key)
        }
        vault.remove(KEY_ADDONS_RECOVERY)
        vault.remove(KEY_LAST_SYNC)
        vault.commitStrings(mapOf(KEY_SYNC_USER to userId, KEY_FINGERPRINT to ""))
        _status.value = SyncStatus()
    }

    private fun serializeAddonsRecovery(state: AddonsRecoveryState): String = buildJsonObject {
        put("userId", state.userId)
        put("inProgress", state.inProgress)
        put("pendingUrls", buildJsonArray { state.pendingUrls.distinct().forEach { add(JsonPrimitive(it)) } })
        put("appliedRemoteUrls", buildJsonArray { state.appliedRemoteUrls.distinct().forEach { add(JsonPrimitive(it)) } })
        state.baselineHash?.let { put("baselineHash", it) }
        put("localEdited", state.localEdited)
    }.toString()

    private fun currentAddonsRecovery(userId: String = account.state.value.userId): AddonsRecoveryState? {
        if (userId.isBlank()) return null
        val raw = vault.getString(KEY_ADDONS_RECOVERY)
        if (raw.isBlank()) return null
        val obj = runCatching { json.parseToJsonElement(raw).asJsonObjectOrNull() }.getOrNull() ?: return null
        val owner = obj.strOrNull("userId")?.takeIf { it.isNotBlank() } ?: return null
        if (owner != userId) return null
        val inProgress = obj.boolOrNull("inProgress") ?: false
        val pending = obj.arrOrNull("pendingUrls").orEmpty()
            .mapNotNull { it.asJsonPrimitiveOrNull()?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            .distinct()
        if (!inProgress && pending.isEmpty()) return null
        val applied = obj.arrOrNull("appliedRemoteUrls").orEmpty()
            .mapNotNull { it.asJsonPrimitiveOrNull()?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            .distinct()
        return AddonsRecoveryState(
            userId = owner,
            inProgress = inProgress,
            pendingUrls = pending,
            appliedRemoteUrls = applied,
            baselineHash = obj.strOrNull("baselineHash")?.takeIf { it.isNotBlank() },
            localEdited = obj.boolOrNull("localEdited") ?: false
        )
    }

    private fun persistAddonsRecovery(state: AddonsRecoveryState) {
        vault.commitStrings(mapOf(KEY_ADDONS_RECOVERY to serializeAddonsRecovery(state)))
    }

    private fun clearAddonsRecovery() {
        if (vault.getString(KEY_ADDONS_RECOVERY).isNotBlank()) {
            vault.commitStrings(mapOf(KEY_ADDONS_RECOVERY to ""))
        }
    }

    private fun isAddonsPullIncomplete(): Boolean = currentAddonsRecovery() != null

    private fun lastRevision(s: Section): Long = vault.getString(KEY_REV + s.key).toLongOrNull() ?: 0L
    private fun setLastRevision(s: Section, rev: Long) = vault.putString(KEY_REV + s.key, rev.toString())
    private fun localHash(s: Section): String = vault.getString(KEY_HASH + s.key)
    private fun setLocalHash(s: Section, h: String) = vault.putString(KEY_HASH + s.key, h)

    private fun hash(obj: JsonObject): String =
        MessageDigest.getInstance("SHA-256").digest(obj.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun deviceName(): String =
        runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: Build.MODEL.orEmpty()

    private fun isTv(): Boolean = isTvHardware(context)

    companion object {
        internal fun buildTmdbSecretsJson(tmdbClient: TmdbClient): JsonObject {
            val tmdb = tmdbClient.getUserConfig()
            return buildJsonObject {
                put("apiKey", tmdb.apiKey)
                put("language", tmdb.language)
            }
        }

        /**
         * Returns true when the local record (live progress or unwatched tombstone) should be
         * kept instead of applying the remote record during `Section.PROGRESS` / `FAVORITES` merge.
         */
        internal fun shouldKeepLocalItem(
            localUpdatedAt: Long,
            localDeleted: Boolean,
            remoteUpdatedAt: Long,
            remoteDeleted: Boolean,
            restoring: Boolean = false
        ): Boolean = localUpdatedAt > remoteUpdatedAt ||
            (localUpdatedAt == remoteUpdatedAt && (localDeleted == remoteDeleted || (restoring && localDeleted)))

        private const val TAG = "QuernSync"
        private const val TABLE = "quern_sync_sections"
        private val JSON_MEDIA = "application/json".toMediaType()
        private const val PERIODIC_PULL_MS = 10 * 60 * 1000L
        private const val PUSH_DEBOUNCE_MS = 4_000L
        private const val PROGRESS_DEBOUNCE_MS = 30_000L
        /** Deletions older than this have reached every active device; forget them to keep sections small. */
        private const val TOMBSTONE_TTL_MS = 60L * 24 * 60 * 60 * 1000
        /** Vault keys owned by the `secrets` section (see DebridManager, MediaServerManager, TmdbClient, TraktClient). */
        private val SECRET_KEY_PREFIXES = listOf("debrid_key_", "srv_token_", "srv_pass_", "tmdb_", "trakt_")

        private const val KEY_REPLACE_PENDING = "backup_replace_pending"
        private const val KEY_REV = "sync_rev_"
        private const val KEY_HASH = "sync_hash_"
        internal const val KEY_ADDONS_RECOVERY = "sync_addons_recovery"
        internal const val KEY_RESET_PENDING = "account_reset_pending"
        private const val KEY_RESTORE_PENDING = "account_restore_pending"
        private const val KEY_FINGERPRINT = "acct_sync_key_fingerprint_v1"
        private const val KEY_SYNC_USER = "sync_user"
        private const val KEY_LAST_SYNC = "sync_last_at"
    }
}
