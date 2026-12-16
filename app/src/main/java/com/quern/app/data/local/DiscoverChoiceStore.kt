package com.quern.app.data.local

import android.content.Context
import com.quern.app.data.SavedDiscoverChoice
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Device-only per-profile persistence for the last Discover filter choice.
 * Intentionally excluded from account sync and full backups.
 */
class DiscoverChoiceStore(
    context: Context,
    private val json: Json
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(profileId: String): SavedDiscoverChoice? {
        val raw = prefs.getString(keyFor(profileId), null) ?: return null
        return runCatching { json.decodeFromString<SavedDiscoverChoice>(raw) }.getOrNull()
    }

    fun save(profileId: String, choice: SavedDiscoverChoice) {
        val raw = runCatching { json.encodeToString(choice) }.getOrNull() ?: return
        prefs.edit().putString(keyFor(profileId), raw).apply()
    }

    private fun keyFor(profileId: String): String = "choice_${profileId.ifBlank { "default" }}"

    companion object {
        private const val PREFS_NAME = "quern_discover_choices"
    }
}
