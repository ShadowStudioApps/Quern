package com.quern.app.data.sync

import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.UserProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What [com.quern.app.data.local.SettingsStore] changed on its own while loading: retired theme
 * names and `crystal_*` background keys. [loaded] is the converted state before any user edit.
 */
internal data class StoredThemeConversion(
    val loaded: AppSettings,
    val storedTheme: String?,
    val storedProfiles: List<UserProfile>?
)

/**
 * Keeps the automatic theme conversion from looking like a user edit to account sync. A section
 * whose saved hash matches the data as it was before the conversion had nothing to upload, so its
 * hash moves to the converted data. Anything else keeps its hash and uploads as usual.
 */
internal object ThemeConversionSync {
    /** Theme names that v1.14 and v1.15 wrote and this version replaced. */
    private val RETIRED_THEMES = setOf("ONYX", "SLATE", "SILVER", "SAPPHIRE")

    /** Added after v1.14.0, so a hash saved by that version does not cover it. */
    private const val KEY_ADDED_AFTER_1_14 = "seekPreviewImagesEnabled"

    /** Returns null when loading changed nothing. */
    fun detect(storedTheme: String?, storedProfiles: List<UserProfile>, loaded: AppSettings): StoredThemeConversion? {
        val theme = storedTheme?.takeIf { it in RETIRED_THEMES && it != loaded.theme.name }
        val profiles = storedProfiles.takeIf { stored ->
            stored.any { AppThemePreset.migrateBackgroundKey(it.backgroundKey) != it.backgroundKey }
        }
        if (theme == null && profiles == null) return null
        return StoredThemeConversion(loaded, theme, profiles)
    }

    /** The `values` object of the `settings` section as older versions would have hashed it. */
    fun settingsBefore(converted: JsonObject, storedTheme: String): List<JsonObject> {
        val before = JsonObject(converted.mapValues { (key, value) ->
            if (key == "theme") JsonPrimitive(storedTheme) else value
        })
        return listOf(before, JsonObject(before.filterKeys { it != KEY_ADDED_AFTER_1_14 }))
    }

    /** The hash to save instead of [savedHash], or null when the section must keep it. */
    fun rebasedHash(savedHash: String, before: List<String>, converted: String): String? =
        converted.takeIf { savedHash.isNotBlank() && savedHash != converted && savedHash in before }
}