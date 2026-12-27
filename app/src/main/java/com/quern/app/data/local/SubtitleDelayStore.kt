package com.quern.app.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The stored map in least-recently-saved order, so the oldest entries are dropped first. */
object SubtitleDelayPolicy {
    const val MAX_ENTRIES = 500

    fun key(profileId: String, contentId: String): String =
        "${profileId.trim().lowercase().ifBlank { "default" }}::${contentId.trim()}"

    /** A null [offsetMs] forgets the entry, which then follows the default offset again. */
    fun update(current: Map<String, Long>, key: String, offsetMs: Long?): Map<String, Long> {
        val next = LinkedHashMap(current)
        next.remove(key)
        if (offsetMs != null) next[key] = offsetMs
        while (next.size > MAX_ENTRIES) next.remove(next.keys.first())
        return next
    }
}

/** Remembers, on this device only, the subtitle timing chosen for each movie or episode. */
class SubtitleDelayStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun get(profileId: String, contentId: String): Long? =
        read()[SubtitleDelayPolicy.key(profileId, contentId)]

    fun save(profileId: String, contentId: String, offsetMs: Long?) {
        write(SubtitleDelayPolicy.update(read(), SubtitleDelayPolicy.key(profileId, contentId), offsetMs))
    }

    fun clearProfile(profileId: String) {
        val prefix = SubtitleDelayPolicy.key(profileId, "")
        write(read().filterKeys { !it.startsWith(prefix) })
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun read(): Map<String, Long> {
        val raw = prefs.getString(KEY_DELAYS, null) ?: return emptyMap()
        return runCatching { Json.decodeFromString<Map<String, Long>>(raw) }.getOrDefault(emptyMap())
    }

    private fun write(delays: Map<String, Long>) {
        prefs.edit().putString(KEY_DELAYS, Json.encodeToString(delays)).apply()
    }

    private companion object {
        const val PREFS_NAME = "quern_subtitle_delays"
        const val KEY_DELAYS = "delays"
    }
}
