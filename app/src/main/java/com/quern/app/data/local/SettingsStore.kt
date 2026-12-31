package com.quern.app.data.local

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.quern.app.data.sync.StoredThemeConversion
import com.quern.app.data.sync.ThemeConversionSync
import com.quern.app.domain.model.AccentColorChoice
import com.quern.app.domain.model.AppFontChoice
import com.quern.app.domain.model.AppIconOption
import com.quern.app.domain.model.AppLanguage
import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.AudioLanguage
import com.quern.app.domain.model.BufferProfile
import com.quern.app.domain.model.CardCornerPreset
import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CardSizePreset
import com.quern.app.domain.model.ContinueWatchingAction
import com.quern.app.domain.model.ContinueWatchingSort
import com.quern.app.domain.model.DefaultAspectMode
import com.quern.app.domain.model.FontScalePreset
import com.quern.app.domain.model.MaxResolutionCap
import com.quern.app.domain.model.PreferredQuality
import com.quern.app.domain.model.SourceSelectionMode
import com.quern.app.domain.model.NavigationStyle
import com.quern.app.domain.model.PlayerEngine
import com.quern.app.domain.model.QuernDevicePreset
import com.quern.app.domain.model.SubtitleLanguage
import com.quern.app.domain.model.SubtitleSize
import com.quern.app.domain.model.UiModeOverride
import com.quern.app.domain.model.UpdateChannel
import com.quern.app.domain.model.UserProfile
import com.quern.app.ui.components.isTvHardware
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Strictly non-secret settings snapshot for portable export/import.
 * Never includes API keys, tokens, credentials, server URLs, or profile PINs.
 */
@Serializable
internal data class NonSecretSettingsSnapshot(
    val version: Int = 1,
    val language: String = AppLanguage.SYSTEM.name,
    val theme: String = AppThemePreset.RUBY.name,
    val amoledPureBlack: Boolean = false,
    val accentColor: String = AccentColorChoice.THEME_DEFAULT.name,
    val fontChoice: String = AppFontChoice.DEFAULT.name,
    val fontScale: String = FontScalePreset.STANDARD.name,
    val navigationStyle: String = NavigationStyle.SIDEBAR_LEFT.name,
    val showHeroBanner: Boolean = true,
    val showPosterLabels: Boolean = true,
    val hideUnreleasedContent: Boolean = false,
    val releaseAlertsEnabled: Boolean = false,
    val showContinueWatching: Boolean = true,
    val continueWatchingSort: String = ContinueWatchingSort.RECENT.name,
    val continueWatchingAction: String = ContinueWatchingAction.RESUME_DIRECT.name,
    val hideEpisodeSpoilers: Boolean = false,
    val cardSize: String = CardSizePreset.STANDARD.name,
    val cardShape: String = CardShapePreset.PORTRAIT.name,
    val cardCorner: String = CardCornerPreset.ROUNDED.name,
    val playerEngine: String = PlayerEngine.MEDIA3_EXOPLAYER.name,
    val preferredExternalPlayerPackage: String = "",
    val audioVolumeBoostEnabled: Boolean = false,
    val defaultPlaybackSpeed: Float = 1.0f,
    val defaultAspectMode: String = DefaultAspectMode.FIT.name,
    val bufferProfile: String = BufferProfile.BALANCED.name,
    val subtitleLanguage: String = SubtitleLanguage.ARABIC.name,
    val subtitleSize: String = SubtitleSize.MEDIUM.name,
    val seekStepSeconds: Int = 10,
    val seekPreviewImagesEnabled: Boolean = true,
    val subtitleBackgroundHex: Long = 0x8C000000,
    val defaultSubtitleOffsetMs: Long = 0L,
    val showRatingBadges: Boolean = true,
    val subtitleColorHex: Long = 0xFFFFFFFF,
    val audioLanguage: String = AudioLanguage.ORIGINAL.name,
    val skipIntroEnabled: Boolean = true,
    val introDbLookupEnabled: Boolean = true,
    val skipOutroEnabled: Boolean = true,
    val autoPlayNext: Boolean = true,
    val nextEpisodeCountdownSec: Int = 10,
    val stillWatchingEnabled: Boolean = true,
    val stillWatchingEpisodes: Int = 3,
    val sourceSelectionMode: String? = null,
    val hiddenCatalogKeys: List<String> = emptyList(),
    val homeRowOrder: List<String> = emptyList(),
    val updateChannel: String = UpdateChannel.STABLE.name,
    val showWhatsNewAfterUpdate: Boolean = true,
)

enum class PinMigrationState {
    IDLE,
    MIGRATING,
    DONE,
    FAILED
}

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("quern_app_settings_v4", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val syncJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val stateLock = Any()
    // Keep both above _settings: load() uses the writer during construction.
    private val diskWriter = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "quern-settings-io").apply { isDaemon = true }
    }
    private val pendingSnapshot = java.util.concurrent.atomic.AtomicReference<AppSettings?>(null)

    private val isTvDevice = isTvHardware(context)

    /** Set by load() when it converted retired theme data. Keep above _settings. */
    internal var themeConversion: StoredThemeConversion? = null
        private set
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _pinMigrationState = MutableStateFlow(PinMigrationState.IDLE)
    val pinMigrationState: StateFlow<PinMigrationState> = _pinMigrationState.asStateFlow()

    private val migrationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        migrateLegacyPlaintextPinsAsync()
    }

    fun retryPinMigrationIfNeeded() {
        migrateLegacyPlaintextPinsAsync()
    }

    /**
     * Idempotent background migration of any legacy plaintext profile PINs to salted PBKDF2 hashes.
     * - Sets PinMigrationState.MIGRATING synchronously before returning so UI can gate locked profile selection.
     * - Runs PBKDF2 off the main thread on Dispatchers.Default.
     * - Builds and validates the complete new profiles JSON before overwriting profiles_json.
     * - Never throws uncaught and never overwrites original profiles_json on failure (exposes FAILED state).
     * - Profiles without a PIN or already hashed are untouched.
     */
    private fun migrateLegacyPlaintextPinsAsync() {
        val snapshotToMigrate: List<UserProfile>
        synchronized(stateLock) {
            if (_pinMigrationState.value == PinMigrationState.MIGRATING) return
            val currentProfiles = _settings.value.profiles
            val needsMigration = currentProfiles.any { !it.pinCode.isNullOrBlank() && !PinHasher.isHashed(it.pinCode) }
            if (!needsMigration) {
                _pinMigrationState.value = PinMigrationState.DONE
                return
            }
            snapshotToMigrate = currentProfiles
            _pinMigrationState.value = PinMigrationState.MIGRATING
        }

        migrationScope.launch {
            try {
                // Hash legacy plaintext PINs off the main thread using captured immutable snapshot
                val hashedById = mutableMapOf<String, String>()
                for (profile in snapshotToMigrate) {
                    val pin = profile.pinCode
                    if (!pin.isNullOrBlank() && !PinHasher.isHashed(pin)) {
                        hashedById[profile.id] = PinHasher.hashPin(pin)
                    }
                }

                // Atomically merge, pre-serialize, and verify the complete profiles JSON before committing
                synchronized(stateLock) {
                    val curr = _settings.value
                    val merged = curr.profiles.map { p ->
                        val pin = p.pinCode
                        if (!pin.isNullOrBlank() && !PinHasher.isHashed(pin)) {
                            val preHashed = hashedById[p.id] ?: PinHasher.hashPin(pin)
                            p.copy(pinCode = preHashed)
                        } else {
                            p
                        }
                    }
                    // Build & validate full JSON BEFORE touching SharedPreferences
                    val encodedProfilesJson = json.encodeToString(merged)
                    val verified = json.decodeFromString<List<UserProfile>>(encodedProfilesJson)
                    check(verified.size == merged.size) { "Profile migration JSON verification mismatch" }
                    check(verified.all { it.pinCode.isNullOrBlank() || PinHasher.isHashed(it.pinCode) }) {
                        "Profile migration verification failed"
                    }

                    val next = curr.copy(profiles = merged)
                    val committed = prefs.edit().putString("profiles_json", encodedProfilesJson).commit()
                    check(committed) { "Failed to persist migrated profiles_json" }
                    _settings.value = next
                    _pinMigrationState.value = PinMigrationState.DONE
                    // Enqueue the hashed snapshot onto the single-thread writer while still holding
                    // stateLock so any earlier queued plaintext snapshot cannot overwrite it.
                    enqueuePersist(next)
                }
            } catch (_: Throwable) {
                // Preserve original profiles_json intact and surface FAILED so UI can offer retry/reset instead of locking out
                _pinMigrationState.value = PinMigrationState.FAILED
            }
        }
    }

    private fun enqueuePersist(snapshot: AppSettings) {
        val hadPending = pendingSnapshot.getAndSet(snapshot) != null
        if (!hadPending) {
            diskWriter.execute {
                val latest = pendingSnapshot.getAndSet(null) ?: return@execute
                save(latest)
            }
        }
    }

    /** Waits until all queued settings writes have been persisted to disk. */
    suspend fun flush() = kotlinx.coroutines.withContext(Dispatchers.IO) {
        flushBlocking()
    }

    /** Blocks until all queued settings writes have been persisted (used by crash handler & tests). */
    fun flushBlocking() {
        val latch = java.util.concurrent.CountDownLatch(1)
        diskWriter.execute {
            val latest = pendingSnapshot.getAndSet(null)
            if (latest != null) save(latest)
            latch.countDown()
        }
        runCatching { latch.await(5, java.util.concurrent.TimeUnit.SECONDS) }
    }

    /** Writes the converted theme data, so the next start finds nothing to convert. */
    internal fun persistThemeConversion() {
        themeConversion = null
        synchronized(stateLock) { enqueuePersist(_settings.value) }
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = synchronized(stateLock) {
            val updated = transform(_settings.value)
            _settings.value = updated
            updated
        }
        enqueuePersist(next)
    }

    fun reset() {
        val cleared = synchronized(stateLock) {
            pendingSnapshot.set(null)
            val defaults = AppSettings(matchFrameRate = isTvDevice, sidebarAutoHide = isTvDevice)
            _settings.value = defaults
            defaults
        }
        // Serialize the synchronous clear().commit() on the single-thread writer so it never runs
        // on the main thread and cannot race with an earlier queued write.
        val future = diskWriter.submit<Boolean> {
            pendingSnapshot.set(null)
            prefs.edit().clear().commit()
        }
        check(future.get()) { "Could not reset settings" }
        synchronized(stateLock) { _settings.value = cleared }
    }

    fun applyPreset(preset: QuernDevicePreset) {
        update { curr ->
            when (preset) {
                QuernDevicePreset.LOW_END -> curr.copy(
                    showHeroBanner = false,
                    showPosterLabels = true,
                    cardSize = CardSizePreset.COMPACT,
                    cardCorner = CardCornerPreset.SHARP,
                    fontScale = FontScalePreset.STANDARD,
                    bufferProfile = BufferProfile.LOW
                )
            }
        }
    }

    /**
     * Values for the account `settings` section (docs/account-sync-format.md). Leaves out keys that
     * belong to one device (navigation, card size, buffer, player app) and hidden catalogs, which
     * travel with the `addons` section.
     */
    fun syncSettingsValues(source: AppSettings = _settings.value): JsonObject {
        val all = syncJson.encodeToJsonElement(buildSnapshot(source)).jsonObject
        return JsonObject(all.filterKeys { it !in SYNC_EXCLUDED_KEYS })
    }

    /**
     * Applies a remote `settings` section defensively per field. Unknown keys, null values,
     * mismatched JSON types, and unknown enum values are ignored while keeping the current value
     * so one bad/future field can never abort account sync.
     */
    fun applySyncSettingsValues(values: JsonObject) {
        fun str(key: String): String? = (values[key] as? JsonPrimitive)?.contentOrNull
        fun bool(key: String): Boolean? = (values[key] as? JsonPrimitive)?.booleanOrNull
        fun int(key: String): Int? = (values[key] as? JsonPrimitive)?.intOrNull
        fun long(key: String): Long? = (values[key] as? JsonPrimitive)?.longOrNull
        fun float(key: String): Float? = (values[key] as? JsonPrimitive)?.floatOrNull

        update { curr ->
            curr.copy(
                language = str("language")
                    ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                    ?: curr.language,
                theme = AppThemePreset.fromStored(str("theme"), str("accentColor")) ?: curr.theme,
                fontChoice = str("fontChoice")
                    ?.let { runCatching { AppFontChoice.valueOf(it) }.getOrNull() }
                    ?: curr.fontChoice,
                showHeroBanner = bool("showHeroBanner") ?: curr.showHeroBanner,
                showPosterLabels = bool("showPosterLabels") ?: curr.showPosterLabels,
                hideUnreleasedContent = bool("hideUnreleasedContent") ?: curr.hideUnreleasedContent,
                releaseAlertsEnabled = bool("releaseAlertsEnabled") ?: curr.releaseAlertsEnabled,
                showContinueWatching = bool("showContinueWatching") ?: curr.showContinueWatching,
                continueWatchingSort = str("continueWatchingSort")
                    ?.let { runCatching { ContinueWatchingSort.valueOf(it) }.getOrNull() }
                    ?: curr.continueWatchingSort,
                continueWatchingAction = str("continueWatchingAction")
                    ?.let { runCatching { ContinueWatchingAction.valueOf(it) }.getOrNull() }
                    ?: curr.continueWatchingAction,
                hideEpisodeSpoilers = bool("hideEpisodeSpoilers") ?: curr.hideEpisodeSpoilers,
                cardShape = str("cardShape")
                    ?.let { runCatching { CardShapePreset.valueOf(it) }.getOrNull() }
                    ?: curr.cardShape,
                cardCorner = str("cardCorner")
                    ?.let { runCatching { CardCornerPreset.valueOf(it) }.getOrNull() }
                    ?: curr.cardCorner,
                audioVolumeBoostEnabled = bool("audioVolumeBoostEnabled") ?: curr.audioVolumeBoostEnabled,
                defaultPlaybackSpeed = float("defaultPlaybackSpeed")
                    ?.takeIf { it.isFinite() }
                    ?.coerceIn(0.5f, 2.5f)
                    ?: curr.defaultPlaybackSpeed,
                defaultAspectMode = str("defaultAspectMode")
                    ?.let { runCatching { DefaultAspectMode.valueOf(it) }.getOrNull() }
                    ?: curr.defaultAspectMode,
                subtitleLanguage = str("subtitleLanguage")
                    ?.let { runCatching { SubtitleLanguage.valueOf(it) }.getOrNull() }
                    ?: curr.subtitleLanguage,
                subtitleSize = str("subtitleSize")
                    ?.let { runCatching { SubtitleSize.valueOf(it) }.getOrNull() }
                    ?: curr.subtitleSize,
                seekStepSeconds = int("seekStepSeconds")?.takeIf { it in listOf(5, 10, 15, 30) } ?: curr.seekStepSeconds,
                seekPreviewImagesEnabled = bool("seekPreviewImagesEnabled") ?: curr.seekPreviewImagesEnabled,
                subtitleBackgroundHex = long("subtitleBackgroundHex") ?: curr.subtitleBackgroundHex,
                defaultSubtitleOffsetMs = long("defaultSubtitleOffsetMs")?.coerceIn(-30_000L, 30_000L) ?: curr.defaultSubtitleOffsetMs,
                showRatingBadges = bool("showRatingBadges") ?: curr.showRatingBadges,
                subtitleColorHex = long("subtitleColorHex") ?: curr.subtitleColorHex,
                audioLanguage = str("audioLanguage")
                    ?.let { runCatching { AudioLanguage.valueOf(it) }.getOrNull() }
                    ?: curr.audioLanguage,
                skipIntroEnabled = bool("skipIntroEnabled") ?: curr.skipIntroEnabled,
                skipOutroEnabled = bool("skipOutroEnabled") ?: curr.skipOutroEnabled,
                autoPlayNext = bool("autoPlayNext") ?: curr.autoPlayNext,
                nextEpisodeCountdownSec = int("nextEpisodeCountdownSec")
                    ?.coerceIn(3, 30)
                    ?: curr.nextEpisodeCountdownSec,
                updateChannel = str("updateChannel")
                    ?.let { runCatching { UpdateChannel.valueOf(it) }.getOrNull() }
                    ?: curr.updateChannel,
                showWhatsNewAfterUpdate = bool("showWhatsNewAfterUpdate") ?: curr.showWhatsNewAfterUpdate
            )
        }
    }

    /**
     * Values for the per-device-class account section (`settings_tv` or `settings_phone`,
     * see docs/account-sync-format.md). Kept as a flat key/value object so future keys
     * (such as UI scale) stay forward-compatible.
     */
    fun syncDeviceSettingsValues(): JsonObject {
        val s = _settings.value
        return buildJsonObject {
            put("navigationStyle", s.navigationStyle.name)
            put("sidebarAutoHide", s.sidebarAutoHide)
            put("amoledModeVersion", 1)
            put("amoledPureBlack", s.amoledPureBlack)
            put("cardSize", s.cardSize.name)
            put("fontScale", s.fontScale.name)
            put("bufferProfile", s.bufferProfile.name)
            put("playerEngine", s.playerEngine.name)
            put("preferredExternalPlayerPackage", s.preferredExternalPlayerPackage)
            put("appIcon", s.appIcon.storageKey)
            put("uiModeOverride", s.uiModeOverride.name)
            put("screenScalePercent", s.screenScalePercent)
            put("pluginsEnabled", s.pluginsEnabled)
            put("matchFrameRate", s.matchFrameRate)
            put("introDbLookupEnabled", s.introDbLookupEnabled)
            put("stillWatchingEnabled", s.stillWatchingEnabled)
            put("stillWatchingEpisodes", s.stillWatchingEpisodes)
            put("preferredQuality", s.preferredQuality.name)
            put("sourceSelectionMode", s.sourceSelectionMode.name)
            // Left out until the user sets one, so the section does not change for everyone else.
            s.sourceOrder?.let { order -> put("sourceOrder", JsonArray(order.map { JsonPrimitive(it) })) }
            put("maxResolutionCap", s.maxResolutionCap.name)
            put("hideDolbyVision", s.hideDolbyVision)
            put("hideRemux", s.hideRemux)
            put("cachedOnlySources", s.cachedOnlySources)
        }
    }

    /**
     * Applies a remote `settings_tv` or `settings_phone` section. Unknown keys are ignored and
     * unknown enum values keep the current value.
     */
    fun applySyncDeviceSettingsValues(values: JsonObject) {
        fun str(key: String): String? = (values[key] as? JsonPrimitive)?.contentOrNull
        val rawEngine = str("playerEngine")
        update { curr ->
            val nextEngine = when {
                (values["preferExternalPlayer"] as? JsonPrimitive)?.booleanOrNull == true -> PlayerEngine.EXTERNAL
                rawEngine == null -> curr.playerEngine
                rawEngine == "MPV" -> PlayerEngine.EXTERNAL
                else -> runCatching { PlayerEngine.valueOf(rawEngine) }.getOrDefault(curr.playerEngine)
            }
            val incomingPkg = str("preferredExternalPlayerPackage")
            val nextPkg = when {
                rawEngine == "MPV" && incomingPkg.isNullOrBlank() -> "is.xyz.mpv"
                incomingPkg != null -> incomingPkg
                else -> curr.preferredExternalPlayerPackage
            }
            curr.copy(
                theme = AppThemePreset.fromStored(str("theme"), str("accentColor")) ?: curr.theme,
                amoledPureBlack = if ((values["amoledModeVersion"] as? JsonPrimitive)?.intOrNull == 1) {
                    (values["amoledPureBlack"] as? JsonPrimitive)?.booleanOrNull ?: curr.amoledPureBlack
                } else curr.amoledPureBlack,
                sidebarAutoHide = (values["sidebarAutoHide"] as? JsonPrimitive)?.booleanOrNull
                    ?: curr.sidebarAutoHide,
                navigationStyle = str("navigationStyle")
                    ?.let { runCatching { NavigationStyle.valueOf(it) }.getOrNull() }
                    ?: curr.navigationStyle,
                cardSize = str("cardSize")
                    ?.let { runCatching { CardSizePreset.valueOf(it) }.getOrNull() }
                    ?: curr.cardSize,
                fontScale = str("fontScale")
                    ?.let { runCatching { FontScalePreset.valueOf(it) }.getOrNull() }
                    ?: curr.fontScale,
                bufferProfile = str("bufferProfile")
                    ?.let { runCatching { BufferProfile.valueOf(it) }.getOrNull() }
                    ?: curr.bufferProfile,
                playerEngine = nextEngine,
                preferredExternalPlayerPackage = nextPkg,
                appIcon = AppIconOption.fromStorageKey(str("appIcon")) ?: curr.appIcon,
                uiModeOverride = str("uiModeOverride")
                    ?.let { runCatching { UiModeOverride.valueOf(it) }.getOrNull() }
                    ?: curr.uiModeOverride,
                screenScalePercent = (values["screenScalePercent"] as? JsonPrimitive)?.intOrNull
                    ?.coerceIn(75, 100)
                    ?: curr.screenScalePercent,
                pluginsEnabled = (values["pluginsEnabled"] as? JsonPrimitive)?.booleanOrNull ?: curr.pluginsEnabled,
                matchFrameRate = (values["matchFrameRate"] as? JsonPrimitive)?.booleanOrNull
                    ?: curr.matchFrameRate,
                introDbLookupEnabled = (values["introDbLookupEnabled"] as? JsonPrimitive)?.booleanOrNull
                    ?: curr.introDbLookupEnabled,
                stillWatchingEnabled = (values["stillWatchingEnabled"] as? JsonPrimitive)?.booleanOrNull
                    ?: curr.stillWatchingEnabled,
                stillWatchingEpisodes = (values["stillWatchingEpisodes"] as? JsonPrimitive)?.intOrNull
                    ?.takeIf { it in listOf(2, 3, 4) }
                    ?: curr.stillWatchingEpisodes,
                preferredQuality = str("preferredQuality")
                    ?.let { runCatching { PreferredQuality.valueOf(it) }.getOrNull() }
                    ?: curr.preferredQuality,
                sourceSelectionMode = str("sourceSelectionMode")
                    ?.let { runCatching { SourceSelectionMode.valueOf(it) }.getOrNull() }
                    ?: curr.sourceSelectionMode,
                sourceOrder = (values["sourceOrder"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
                    ?.distinct()
                    ?: curr.sourceOrder,
                maxResolutionCap = str("maxResolutionCap")
                    ?.let { runCatching { MaxResolutionCap.valueOf(it) }.getOrNull() }
                    ?: curr.maxResolutionCap,
                hideDolbyVision = (values["hideDolbyVision"] as? JsonPrimitive)?.booleanOrNull
                    ?: curr.hideDolbyVision,
                hideRemux = (values["hideRemux"] as? JsonPrimitive)?.booleanOrNull
                    ?: curr.hideRemux,
                cachedOnlySources = (values["cachedOnlySources"] as? JsonPrimitive)?.booleanOrNull
                    ?: curr.cachedOnlySources
            )
        }
    }

    fun exportNonSecretSettingsCode(): String {
        val rawJson = json.encodeToString(buildSnapshot())
        val encoded = Base64.encodeToString(rawJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "QUERN-CFG-1:$encoded"
    }

    private fun buildSnapshot(s: AppSettings = _settings.value): NonSecretSettingsSnapshot {
        return NonSecretSettingsSnapshot(
            language = s.language.name,
            theme = s.theme.name,
            amoledPureBlack = s.amoledPureBlack,
            accentColor = s.accentColor.name,
            fontChoice = s.fontChoice.name,
            fontScale = s.fontScale.name,
            navigationStyle = s.navigationStyle.name,
            showHeroBanner = s.showHeroBanner,
            showPosterLabels = s.showPosterLabels,
            hideUnreleasedContent = s.hideUnreleasedContent,
            releaseAlertsEnabled = s.releaseAlertsEnabled,
            showContinueWatching = s.showContinueWatching,
            continueWatchingSort = s.continueWatchingSort.name,
            continueWatchingAction = s.continueWatchingAction.name,
            hideEpisodeSpoilers = s.hideEpisodeSpoilers,
            cardSize = s.cardSize.name,
            cardShape = s.cardShape.name,
            cardCorner = s.cardCorner.name,
            playerEngine = s.playerEngine.name,
            preferredExternalPlayerPackage = s.preferredExternalPlayerPackage,
            audioVolumeBoostEnabled = s.audioVolumeBoostEnabled,
            defaultPlaybackSpeed = s.defaultPlaybackSpeed,
            defaultAspectMode = s.defaultAspectMode.name,
            bufferProfile = s.bufferProfile.name,
            subtitleLanguage = s.subtitleLanguage.name,
            subtitleSize = s.subtitleSize.name,
            seekStepSeconds = s.seekStepSeconds,
            seekPreviewImagesEnabled = s.seekPreviewImagesEnabled,
            subtitleBackgroundHex = s.subtitleBackgroundHex,
            defaultSubtitleOffsetMs = s.defaultSubtitleOffsetMs,
            showRatingBadges = s.showRatingBadges,
            subtitleColorHex = s.subtitleColorHex,
            audioLanguage = s.audioLanguage.name,
            skipIntroEnabled = s.skipIntroEnabled,
            introDbLookupEnabled = s.introDbLookupEnabled,
            skipOutroEnabled = s.skipOutroEnabled,
            autoPlayNext = s.autoPlayNext,
            nextEpisodeCountdownSec = s.nextEpisodeCountdownSec,
            stillWatchingEnabled = s.stillWatchingEnabled,
            stillWatchingEpisodes = s.stillWatchingEpisodes,
            sourceSelectionMode = s.sourceSelectionMode.name,
            hiddenCatalogKeys = s.hiddenCatalogKeys.toList(),
            homeRowOrder = s.homeRowOrder,
            updateChannel = s.updateChannel.name,
            showWhatsNewAfterUpdate = s.showWhatsNewAfterUpdate,
        )
    }

    fun importNonSecretSettingsCode(rawCode: String): Result<String> = runCatching {
        val cleaned = rawCode.trim()
        val payload = when {
            cleaned.startsWith("QUERN-CFG-1:") -> {
                val b64 = cleaned.removePrefix("QUERN-CFG-1:").trim()
                String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
            }
            cleaned.startsWith("{") -> cleaned
            else -> error("Invalid settings code format (expected QUERN-CFG-1:...)")
        }
        val values = json.parseToJsonElement(payload) as? JsonObject
            ?: error("Invalid settings JSON object")
        val snap = json.decodeFromJsonElement<NonSecretSettingsSnapshot>(values)
        applySnapshot(
            snap,
            legacyExternal = (values["preferExternalPlayer"] as? JsonPrimitive)?.booleanOrNull == true
        )
        "Settings imported successfully (secrets untouched)."
    }

    private fun applySnapshot(snap: NonSecretSettingsSnapshot, legacyExternal: Boolean = false) {
        update { curr ->
            curr.copy(
                language = runCatching { AppLanguage.valueOf(snap.language) }.getOrDefault(curr.language),
                theme = AppThemePreset.fromStored(snap.theme, snap.accentColor) ?: curr.theme,
                fontChoice = runCatching { AppFontChoice.valueOf(snap.fontChoice) }.getOrDefault(curr.fontChoice),
                fontScale = runCatching { FontScalePreset.valueOf(snap.fontScale) }.getOrDefault(curr.fontScale),
                navigationStyle = runCatching { NavigationStyle.valueOf(snap.navigationStyle) }.getOrDefault(curr.navigationStyle),
                showHeroBanner = snap.showHeroBanner,
                showPosterLabels = snap.showPosterLabels,
                hideUnreleasedContent = snap.hideUnreleasedContent,
                releaseAlertsEnabled = snap.releaseAlertsEnabled,
                showContinueWatching = snap.showContinueWatching,
                continueWatchingSort = runCatching { ContinueWatchingSort.valueOf(snap.continueWatchingSort) }.getOrDefault(curr.continueWatchingSort),
                continueWatchingAction = runCatching { ContinueWatchingAction.valueOf(snap.continueWatchingAction) }.getOrDefault(curr.continueWatchingAction),
                hideEpisodeSpoilers = snap.hideEpisodeSpoilers,
                cardSize = runCatching { CardSizePreset.valueOf(snap.cardSize) }.getOrDefault(curr.cardSize),
                cardShape = runCatching { CardShapePreset.valueOf(snap.cardShape) }.getOrDefault(curr.cardShape),
                cardCorner = runCatching { CardCornerPreset.valueOf(snap.cardCorner) }.getOrDefault(curr.cardCorner),
                playerEngine = if (legacyExternal || snap.playerEngine == "MPV") PlayerEngine.EXTERNAL
                    else runCatching { PlayerEngine.valueOf(snap.playerEngine) }.getOrDefault(curr.playerEngine),
                preferredExternalPlayerPackage = if (snap.playerEngine == "MPV" && snap.preferredExternalPlayerPackage.isBlank()) {
                    "is.xyz.mpv"
                } else {
                    snap.preferredExternalPlayerPackage
                },
                audioVolumeBoostEnabled = snap.audioVolumeBoostEnabled,
                defaultPlaybackSpeed = snap.defaultPlaybackSpeed.coerceIn(0.5f, 2.5f),
                defaultAspectMode = runCatching { DefaultAspectMode.valueOf(snap.defaultAspectMode) }.getOrDefault(curr.defaultAspectMode),
                bufferProfile = runCatching { BufferProfile.valueOf(snap.bufferProfile) }.getOrDefault(curr.bufferProfile),
                subtitleLanguage = runCatching { SubtitleLanguage.valueOf(snap.subtitleLanguage) }.getOrDefault(curr.subtitleLanguage),
                subtitleSize = runCatching { SubtitleSize.valueOf(snap.subtitleSize) }.getOrDefault(curr.subtitleSize),
                seekStepSeconds = snap.seekStepSeconds.takeIf { it in listOf(5, 10, 15, 30) } ?: 10,
                seekPreviewImagesEnabled = snap.seekPreviewImagesEnabled,
                subtitleBackgroundHex = snap.subtitleBackgroundHex,
                defaultSubtitleOffsetMs = snap.defaultSubtitleOffsetMs.coerceIn(-30_000L, 30_000L),
                showRatingBadges = snap.showRatingBadges,
                subtitleColorHex = snap.subtitleColorHex,
                audioLanguage = runCatching { AudioLanguage.valueOf(snap.audioLanguage) }.getOrDefault(curr.audioLanguage),
                skipIntroEnabled = snap.skipIntroEnabled,
                introDbLookupEnabled = snap.introDbLookupEnabled,
                skipOutroEnabled = snap.skipOutroEnabled,
                autoPlayNext = snap.autoPlayNext,
                nextEpisodeCountdownSec = snap.nextEpisodeCountdownSec.coerceIn(3, 30),
                stillWatchingEnabled = snap.stillWatchingEnabled,
                stillWatchingEpisodes = snap.stillWatchingEpisodes.takeIf { it in listOf(2, 3, 4) } ?: 3,
                sourceSelectionMode = snap.sourceSelectionMode
                    ?.let { runCatching { SourceSelectionMode.valueOf(it) }.getOrNull() }
                    ?: curr.sourceSelectionMode,
                hiddenCatalogKeys = snap.hiddenCatalogKeys.toSet(),
                homeRowOrder = snap.homeRowOrder.filter { it.isNotBlank() }.distinct(),
                updateChannel = runCatching { UpdateChannel.valueOf(snap.updateChannel) }.getOrDefault(curr.updateChannel),
                showWhatsNewAfterUpdate = snap.showWhatsNewAfterUpdate,
            )
        }
    }

    fun exportNonSecretSettingsPrettyJson(): String {
        val code = exportNonSecretSettingsCode().removePrefix("QUERN-CFG-1:")
        return String(Base64.decode(code, Base64.DEFAULT), Charsets.UTF_8)
    }

    private fun load(): AppSettings {
        val defaults = AppSettings()
        val lang = prefs.getString("lang", defaults.language.name)
            ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() } ?: defaults.language
        val storedTheme = prefs.getString("theme", null)
        val theme = AppThemePreset.fromStored(storedTheme,
            prefs.getString("accent_color", null)) ?: defaults.theme
        val amoled = if (prefs.getBoolean("amoled_mode_v1", false)) {
            prefs.getBoolean("amoled_black", false)
        } else {
            diskWriter.execute {
                prefs.edit().putBoolean("amoled_mode_v1", true).putBoolean("amoled_black", false)
                    .putString("theme", theme.name).putString("accent_color", AccentColorChoice.THEME_DEFAULT.name)
                    .apply()
            }
            false
        }
        val fontChoice = prefs.getString("font_choice", defaults.fontChoice.name)
            ?.let { runCatching { AppFontChoice.valueOf(it) }.getOrNull() } ?: defaults.fontChoice
        val fontScale = prefs.getString("font_scale", defaults.fontScale.name)
            ?.let { runCatching { FontScalePreset.valueOf(it) }.getOrNull() } ?: defaults.fontScale
        val icon = AppIconOption.fromStorageKey(prefs.getString("app_icon", null)) ?: defaults.appIcon
        val navStyle = prefs.getString("nav_style", defaults.navigationStyle.name)
            ?.let { runCatching { NavigationStyle.valueOf(it) }.getOrNull() } ?: defaults.navigationStyle
        val subLang = prefs.getString("sub_lang", defaults.subtitleLanguage.name)
            ?.let { runCatching { SubtitleLanguage.valueOf(it) }.getOrNull() } ?: defaults.subtitleLanguage
        val subSize = prefs.getString("sub_size", defaults.subtitleSize.name)
            ?.let { runCatching { SubtitleSize.valueOf(it) }.getOrNull() } ?: defaults.subtitleSize
        val subColor = prefs.getLong("sub_color", defaults.subtitleColorHex)
        val audioLang = prefs.getString("audio_lang", defaults.audioLanguage.name)
            ?.let { runCatching { AudioLanguage.valueOf(it) }.getOrNull() } ?: defaults.audioLanguage
        val skipIntro = prefs.getBoolean("skip_intro", defaults.skipIntroEnabled)
        val introDbLookup = prefs.getBoolean("intro_db_lookup", defaults.introDbLookupEnabled)
        val skipOutro = prefs.getBoolean("skip_outro", defaults.skipOutroEnabled)
        val autoPlayNext = prefs.getBoolean("auto_next", defaults.autoPlayNext)
        val countdown = prefs.getInt("next_countdown", defaults.nextEpisodeCountdownSec)
        val stillWatchingEnabled = prefs.getBoolean("still_watching_enabled", defaults.stillWatchingEnabled)
        val stillWatchingEpisodes = prefs.getInt("still_watching_episodes", defaults.stillWatchingEpisodes)
            .takeIf { it in listOf(2, 3, 4) } ?: defaults.stillWatchingEpisodes
        val sourceSelectionMode = prefs.getString("source_selection_mode", defaults.sourceSelectionMode.name)
            ?.let { runCatching { SourceSelectionMode.valueOf(it) }.getOrNull() } ?: defaults.sourceSelectionMode
        val preferredQuality = prefs.getString("preferred_quality", defaults.preferredQuality.name)
            ?.let { runCatching { PreferredQuality.valueOf(it) }.getOrNull() } ?: defaults.preferredQuality
        val maxResolutionCap = prefs.getString("max_resolution_cap", defaults.maxResolutionCap.name)
            ?.let { runCatching { MaxResolutionCap.valueOf(it) }.getOrNull() } ?: defaults.maxResolutionCap
        val hideDolbyVision = prefs.getBoolean("hide_dolby_vision", defaults.hideDolbyVision)
        val hideRemux = prefs.getBoolean("hide_remux", defaults.hideRemux)
        val cachedOnlySources = prefs.getBoolean("cached_only_sources", defaults.cachedOnlySources)
        val rawEngine = prefs.getString("player_engine", defaults.playerEngine.name)
        val playerEngine = if (rawEngine == "MPV" || prefs.getBoolean("ext_player", false)) {
            PlayerEngine.EXTERNAL
        } else {
            rawEngine?.let { runCatching { PlayerEngine.valueOf(it) }.getOrNull() } ?: defaults.playerEngine
        }
        val rawExternalPkg = prefs.getString("ext_player_pkg", defaults.preferredExternalPlayerPackage) ?: defaults.preferredExternalPlayerPackage
        val externalPkg = if (rawEngine == "MPV" && rawExternalPkg.isBlank()) "is.xyz.mpv" else rawExternalPkg
        if (prefs.contains("ext_player")) {
            prefs.edit().putString("player_engine", playerEngine.name)
                .putString("ext_player_pkg", externalPkg).remove("ext_player").apply()
        }
        val audioBoost = prefs.getBoolean("audio_vol_boost", defaults.audioVolumeBoostEnabled)
        val defaultSpeed = prefs.getFloat("default_speed", defaults.defaultPlaybackSpeed)
        val defaultAspect = prefs.getString("default_aspect", defaults.defaultAspectMode.name)
            ?.let { runCatching { DefaultAspectMode.valueOf(it) }.getOrNull() } ?: defaults.defaultAspectMode
        val bufferProfile = prefs.getString("buffer_profile", defaults.bufferProfile.name)
            ?.let { runCatching { BufferProfile.valueOf(it) }.getOrNull() } ?: defaults.bufferProfile
        val showHero = prefs.getBoolean("show_hero", defaults.showHeroBanner)
        val showPosterLabels = prefs.getBoolean("show_poster_labels", defaults.showPosterLabels)
        val hideUnreleased = prefs.getBoolean("hide_unreleased", defaults.hideUnreleasedContent)
        val releaseAlerts = prefs.getBoolean("release_alerts_enabled", defaults.releaseAlertsEnabled)
        val showCw = prefs.getBoolean("show_cw", defaults.showContinueWatching)
        val cwSort = prefs.getString("cw_sort", defaults.continueWatchingSort.name)
            ?.let { runCatching { ContinueWatchingSort.valueOf(it) }.getOrNull() } ?: defaults.continueWatchingSort
        val cwAction = prefs.getString("cw_action", defaults.continueWatchingAction.name)
            ?.let { runCatching { ContinueWatchingAction.valueOf(it) }.getOrNull() } ?: defaults.continueWatchingAction
        val cardSize = prefs.getString("card_size", defaults.cardSize.name)
            ?.let { runCatching { CardSizePreset.valueOf(it) }.getOrNull() } ?: defaults.cardSize
        val cardShape = prefs.getString("card_shape", defaults.cardShape.name)
            ?.let { runCatching { CardShapePreset.valueOf(it) }.getOrNull() } ?: defaults.cardShape
        val cardCorner = prefs.getString("card_corner", defaults.cardCorner.name)
            ?.let { runCatching { CardCornerPreset.valueOf(it) }.getOrNull() } ?: defaults.cardCorner
        val uiMode = prefs.getString("ui_mode", defaults.uiModeOverride.name)
            ?.let { runCatching { UiModeOverride.valueOf(it) }.getOrNull() } ?: defaults.uiModeOverride
        val screenScalePercent = prefs.getInt("screen_scale_pct", defaults.screenScalePercent).coerceIn(75, 100)
        val hiddenCatalogs = prefs.getStringSet("hidden_catalog_keys", emptySet())?.toSet() ?: emptySet()
        val homeRowOrder = prefs.getString("home_row_order_json", null)
            ?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?: emptyList()
        val sourceOrder = prefs.getString("source_order_json", null)
            ?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }
        val updateChannel = prefs.getString("update_channel", defaults.updateChannel.name)
            ?.let { runCatching { UpdateChannel.valueOf(it) }.getOrNull() } ?: defaults.updateChannel
        val showWhatsNewAfter = prefs.getBoolean("show_whats_new_after_update", defaults.showWhatsNewAfterUpdate)
        val pluginsEnabled = prefs.getBoolean("plugins_enabled", defaults.pluginsEnabled)
        val profileId = prefs.getString("profile_id", defaults.activeProfileId) ?: defaults.activeProfileId
        val storedProfiles = prefs.getString("profiles_json", null)
            ?.let { runCatching { json.decodeFromString<List<UserProfile>>(it) }.getOrNull() }
            ?.takeIf { it.isNotEmpty() }
            ?: defaults.profiles
        val profiles = storedProfiles.map { profile ->
            val migrated = AppThemePreset.migrateBackgroundKey(profile.backgroundKey)
            if (migrated != profile.backgroundKey) profile.copy(backgroundKey = migrated) else profile
        }

        val loaded = AppSettings(
            language = lang,
            theme = theme,
            amoledPureBlack = amoled,
            accentColor = AccentColorChoice.THEME_DEFAULT,
            fontChoice = fontChoice,
            fontScale = fontScale,
            appIcon = icon,
            navigationStyle = navStyle,
            sidebarAutoHide = prefs.getBoolean("sidebar_auto_hide", isTvDevice),
            subtitleLanguage = subLang,
            subtitleSize = subSize,
            seekStepSeconds = prefs.getInt("seek_step_seconds", defaults.seekStepSeconds),
            seekPreviewImagesEnabled = prefs.getBoolean("seek_preview_images_enabled", defaults.seekPreviewImagesEnabled),
            subtitleBackgroundHex = prefs.getLong("sub_background_color", defaults.subtitleBackgroundHex),
            defaultSubtitleOffsetMs = prefs.getLong("sub_default_offset_ms", defaults.defaultSubtitleOffsetMs),
            showRatingBadges = prefs.getBoolean("show_rating_badges", defaults.showRatingBadges),
            subtitleColorHex = subColor,
            audioLanguage = audioLang,
            skipIntroEnabled = skipIntro,
            introDbLookupEnabled = introDbLookup,
            skipOutroEnabled = skipOutro,
            autoPlayNext = autoPlayNext,
            nextEpisodeCountdownSec = countdown,
            stillWatchingEnabled = stillWatchingEnabled,
            stillWatchingEpisodes = stillWatchingEpisodes,
            sourceSelectionMode = sourceSelectionMode,
            preferredQuality = preferredQuality,
            sourceOrder = sourceOrder,
            maxResolutionCap = maxResolutionCap,
            hideDolbyVision = hideDolbyVision,
            hideRemux = hideRemux,
            cachedOnlySources = cachedOnlySources,
            playerEngine = playerEngine,
            preferredExternalPlayerPackage = externalPkg,
            audioVolumeBoostEnabled = audioBoost,
            defaultPlaybackSpeed = defaultSpeed,
            defaultAspectMode = defaultAspect,
            bufferProfile = bufferProfile,
            showHeroBanner = showHero,
            showPosterLabels = showPosterLabels,
            hideUnreleasedContent = hideUnreleased,
            releaseAlertsEnabled = releaseAlerts,
            showContinueWatching = showCw,
            continueWatchingSort = cwSort,
            continueWatchingAction = cwAction,
            hideEpisodeSpoilers = prefs.getBoolean("hide_episode_spoilers", defaults.hideEpisodeSpoilers),
            cardSize = cardSize,
            cardShape = cardShape,
            cardCorner = cardCorner,
            uiModeOverride = uiMode,
            screenScalePercent = screenScalePercent,
            matchFrameRate = prefs.getBoolean("match_frame_rate", isTvDevice),
            hiddenCatalogKeys = hiddenCatalogs,
            homeRowOrder = homeRowOrder,
            updateChannel = updateChannel,
            showWhatsNewAfterUpdate = showWhatsNewAfter,
            pluginsEnabled = pluginsEnabled,
            activeProfileId = profileId,
            profiles = profiles
        )
        themeConversion = ThemeConversionSync.detect(storedTheme, storedProfiles, loaded)
        return loaded
    }

    private fun save(s: AppSettings) {
        val profilesJson = json.encodeToString(s.profiles)
        val homeRowOrderJson = json.encodeToString(s.homeRowOrder)
        prefs.edit()
            .putString("lang", s.language.name)
            .putString("theme", s.theme.name)
            .putBoolean("amoled_black", s.amoledPureBlack)
            .putBoolean("amoled_mode_v1", true)
            .putString("accent_color", s.accentColor.name)
            .putString("font_choice", s.fontChoice.name)
            .putString("font_scale", s.fontScale.name)
            .putString("app_icon", s.appIcon.storageKey)
            .putString("nav_style", s.navigationStyle.name)
            .putBoolean("sidebar_auto_hide", s.sidebarAutoHide)
            .putString("sub_lang", s.subtitleLanguage.name)
            .putString("sub_size", s.subtitleSize.name)
            .putInt("seek_step_seconds", s.seekStepSeconds)
            .putBoolean("seek_preview_images_enabled", s.seekPreviewImagesEnabled)
            .putLong("sub_background_color", s.subtitleBackgroundHex)
            .putLong("sub_default_offset_ms", s.defaultSubtitleOffsetMs)
            .putBoolean("show_rating_badges", s.showRatingBadges)
            .putLong("sub_color", s.subtitleColorHex)
            .putString("audio_lang", s.audioLanguage.name)
            .putBoolean("skip_intro", s.skipIntroEnabled)
            .putBoolean("intro_db_lookup", s.introDbLookupEnabled)
            .putBoolean("skip_outro", s.skipOutroEnabled)
            .putBoolean("auto_next", s.autoPlayNext)
            .putInt("next_countdown", s.nextEpisodeCountdownSec)
            .putBoolean("still_watching_enabled", s.stillWatchingEnabled)
            .putInt("still_watching_episodes", s.stillWatchingEpisodes)
            .putString("source_selection_mode", s.sourceSelectionMode.name)
            .putString("preferred_quality", s.preferredQuality.name)
            .putString("max_resolution_cap", s.maxResolutionCap.name)
            .putBoolean("hide_dolby_vision", s.hideDolbyVision)
            .putBoolean("hide_remux", s.hideRemux)
            .putBoolean("cached_only_sources", s.cachedOnlySources)
            .putString("player_engine", s.playerEngine.name)
            .putString("ext_player_pkg", s.preferredExternalPlayerPackage)
            .putBoolean("audio_vol_boost", s.audioVolumeBoostEnabled)
            .putFloat("default_speed", s.defaultPlaybackSpeed)
            .putString("default_aspect", s.defaultAspectMode.name)
            .putString("buffer_profile", s.bufferProfile.name)
            .putBoolean("show_hero", s.showHeroBanner)
            .putBoolean("show_poster_labels", s.showPosterLabels)
            .putBoolean("hide_unreleased", s.hideUnreleasedContent)
            .putBoolean("release_alerts_enabled", s.releaseAlertsEnabled)
            .putBoolean("show_cw", s.showContinueWatching)
            .putString("cw_sort", s.continueWatchingSort.name)
            .putString("cw_action", s.continueWatchingAction.name)
            .putBoolean("hide_episode_spoilers", s.hideEpisodeSpoilers)
            .putString("card_size", s.cardSize.name)
            .putString("card_shape", s.cardShape.name)
            .putString("card_corner", s.cardCorner.name)
            .putString("ui_mode", s.uiModeOverride.name)
            .putInt("screen_scale_pct", s.screenScalePercent)
            .putBoolean("match_frame_rate", s.matchFrameRate)
            .putStringSet("hidden_catalog_keys", s.hiddenCatalogKeys)
            .putString("home_row_order_json", homeRowOrderJson)
            .putString("source_order_json", s.sourceOrder?.let { json.encodeToString(it) })
            .putString("update_channel", s.updateChannel.name)
            .putBoolean("show_whats_new_after_update", s.showWhatsNewAfterUpdate)
            .putBoolean("plugins_enabled", s.pluginsEnabled)
            .putString("profile_id", s.activeProfileId)
            .putString("profiles_json", profilesJson)
            .apply()
    }

    private companion object {
        /** Per-device keys (synced separately in `settings_tv` / `settings_phone`) plus keys owned by other sections. */
        val SYNC_EXCLUDED_KEYS = setOf(
            "version",
            "hiddenCatalogKeys",
            "homeRowOrder",
            "navigationStyle",
            "cardSize",
            "fontScale",
            "bufferProfile",
            "playerEngine",
            "preferredExternalPlayerPackage",
            "appIcon",
            "uiModeOverride",
            "screenScalePercent",
            "matchFrameRate",
            "introDbLookupEnabled",
            "stillWatchingEnabled",
            "stillWatchingEpisodes",
            "sourceSelectionMode",
            "pluginsEnabled",
            "amoledPureBlack"
        )
    }
}
