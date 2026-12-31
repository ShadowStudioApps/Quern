package com.quern.app.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Metadata fingerprint of the last source that actually played for a series.
 * Intentionally stores no URLs or credentials.
 */
@Serializable
data class RememberedSeriesSource(
    val addonId: String,
    val bingeGroup: String? = null,
    val resolution: String? = null,
    val hdr: String? = null,
    val releaseGroup: String? = null,
    val updatedAt: Long = 0L
)

/**
 * Per-profile, per-series remembered playback preferences so users do not have to
 * re-pick audio language, subtitle language, or preferred source on every episode.
 */
@Serializable
data class SeriesPreference(
    val audioLanguage: String? = null,
    val audioLabel: String? = null,
    val subtitleLanguage: String? = null,
    val subtitleLabel: String? = null,
    val subtitlesDisabled: Boolean? = null,
    val preferredAddonId: String? = null,
    val rememberedSource: RememberedSeriesSource? = null,
    val updatedAt: Long = 0L
) {
    val isEmpty: Boolean
        get() = audioLanguage.isNullOrBlank() &&
            audioLabel.isNullOrBlank() &&
            subtitleLanguage.isNullOrBlank() &&
            subtitleLabel.isNullOrBlank() &&
            subtitlesDisabled == null &&
            preferredAddonId.isNullOrBlank() &&
            rememberedSource == null
}

object SeriesPreferencePolicy {
    /**
     * Builds a stable storage key isolated by both profile and series identity.
     */
    fun storageKey(profileId: String, seriesKey: String): String {
        val cleanProfile = profileId.trim().lowercase().ifBlank { "default" }
        val cleanSeries = seriesKey.trim().lowercase()
        return "$cleanProfile::$cleanSeries"
    }

    fun mergeAudio(
        existing: SeriesPreference?,
        language: String?,
        label: String?,
        nowMs: Long = System.currentTimeMillis()
    ): SeriesPreference {
        val base = existing ?: SeriesPreference()
        return base.copy(
            audioLanguage = language?.trim()?.takeIf { it.isNotBlank() },
            audioLabel = label?.trim()?.takeIf { it.isNotBlank() },
            updatedAt = nowMs
        )
    }

    fun mergeSubtitle(
        existing: SeriesPreference?,
        disabled: Boolean,
        language: String?,
        label: String?,
        nowMs: Long = System.currentTimeMillis()
    ): SeriesPreference {
        val base = existing ?: SeriesPreference()
        return if (disabled) {
            base.copy(
                subtitlesDisabled = true,
                subtitleLanguage = null,
                subtitleLabel = null,
                updatedAt = nowMs
            )
        } else {
            base.copy(
                subtitlesDisabled = false,
                subtitleLanguage = language?.trim()?.takeIf { it.isNotBlank() },
                subtitleLabel = label?.trim()?.takeIf { it.isNotBlank() },
                updatedAt = nowMs
            )
        }
    }

    fun mergePreferredAddon(
        existing: SeriesPreference?,
        addonId: String?,
        nowMs: Long = System.currentTimeMillis()
    ): SeriesPreference {
        val base = existing ?: SeriesPreference()
        val cleanAddon = addonId?.trim()?.takeIf { it.isNotBlank() } ?: return base
        return base.copy(
            preferredAddonId = cleanAddon,
            updatedAt = nowMs
        )
    }

    fun mergeRememberedSource(
        existing: SeriesPreference?,
        source: RememberedSeriesSource?,
        nowMs: Long = System.currentTimeMillis()
    ): SeriesPreference {
        val base = existing ?: SeriesPreference()
        val cleanAddon = source?.addonId?.trim()?.takeIf { it.isNotBlank() } ?: return base
        val clean = RememberedSeriesSource(
            addonId = cleanAddon,
            bingeGroup = source.bingeGroup?.trim()?.takeIf { it.isNotEmpty() },
            resolution = source.resolution?.trim()?.takeIf { it.isNotEmpty() },
            hdr = source.hdr?.trim()?.takeIf { it.isNotEmpty() },
            releaseGroup = source.releaseGroup?.trim()?.takeIf { it.isNotEmpty() },
            updatedAt = if (source.updatedAt > 0L) source.updatedAt else nowMs
        )
        return base.copy(
            preferredAddonId = cleanAddon,
            rememberedSource = clean,
            updatedAt = nowMs
        )
    }
}

class SeriesPreferenceStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun get(profileId: String, seriesKey: String): SeriesPreference? {
        val key = seriesKey.trim()
        if (key.isEmpty()) return null
        val raw = prefs.getString(KEY_PREFIX + SeriesPreferencePolicy.storageKey(profileId, key), null)
            ?: return null
        return runCatching { json.decodeFromString<SeriesPreference>(raw) }.getOrNull()
    }

    fun saveAudio(profileId: String, seriesKey: String, language: String?, label: String?) {
        val key = seriesKey.trim()
        if (key.isEmpty()) return
        val updated = SeriesPreferencePolicy.mergeAudio(get(profileId, key), language, label)
        persist(profileId, key, updated)
    }

    fun saveSubtitle(
        profileId: String,
        seriesKey: String,
        disabled: Boolean,
        language: String?,
        label: String?
    ) {
        val key = seriesKey.trim()
        if (key.isEmpty()) return
        val updated = SeriesPreferencePolicy.mergeSubtitle(get(profileId, key), disabled, language, label)
        persist(profileId, key, updated)
    }

    fun savePreferredAddon(profileId: String, seriesKey: String, addonId: String?) {
        val key = seriesKey.trim()
        val cleanAddon = addonId?.trim()?.takeIf { it.isNotBlank() } ?: return
        if (key.isEmpty()) return
        val updated = SeriesPreferencePolicy.mergePreferredAddon(get(profileId, key), cleanAddon)
        persist(profileId, key, updated)
    }

    fun saveRememberedSource(profileId: String, seriesKey: String, source: RememberedSeriesSource?) {
        val key = seriesKey.trim()
        if (key.isEmpty() || source == null || source.addonId.isBlank()) return
        val updated = SeriesPreferencePolicy.mergeRememberedSource(get(profileId, key), source)
        persist(profileId, key, updated)
    }

    fun clear(profileId: String, seriesKey: String) {
        val key = seriesKey.trim()
        if (key.isEmpty()) return
        prefs.edit().remove(KEY_PREFIX + SeriesPreferencePolicy.storageKey(profileId, key)).apply()
    }

    fun clearProfile(profileId: String) {
        val cleanProfile = profileId.trim().lowercase().ifEmpty { return }
        val prefix = "$KEY_PREFIX$cleanProfile::"
        val editor = prefs.edit()
        prefs.all.keys.forEach { key ->
            if (key.startsWith(prefix)) editor.remove(key)
        }
        editor.apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun persist(profileId: String, seriesKey: String, pref: SeriesPreference) {
        val fullKey = KEY_PREFIX + SeriesPreferencePolicy.storageKey(profileId, seriesKey)
        if (pref.isEmpty) {
            prefs.edit().remove(fullKey).apply()
        } else {
            val encoded = runCatching { json.encodeToString(pref) }.getOrNull() ?: return
            prefs.edit().putString(fullKey, encoded).apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "quern_series_prefs"
        private const val KEY_PREFIX = "pref_"
    }
}
