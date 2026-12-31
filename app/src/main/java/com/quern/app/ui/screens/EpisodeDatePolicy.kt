package com.quern.app.ui.screens

import com.quern.app.ui.components.bidiIsolate
import com.quern.app.ui.theme.toWesternDigits
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val EPISODE_UTC_TZ: TimeZone = TimeZone.getTimeZone("UTC")
private val ISO_DATE_PREFIX_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")

/**
 * Strictly parses an ISO calendar date (`yyyy-MM-dd`, optionally followed by `T...` or space)
 * in UTC so displayed air dates never shift across time zones.
 */
fun parseEpisodeAirDateUtc(raw: String?): Date? {
    val trimmed = raw?.trim() ?: return null
    if (trimmed.length < 10) return null
    if (trimmed.length > 10 && trimmed[10] != 'T' && trimmed[10] != ' ') return null
    val iso = trimmed.substring(0, 10)
    if (!ISO_DATE_PREFIX_REGEX.matches(iso)) return null
    val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
        timeZone = EPISODE_UTC_TZ
    }
    return runCatching { parser.parse(iso) }.getOrNull()
}

/** Creates a UTC [SimpleDateFormat] for displaying episode air dates in [locale]. */
fun createEpisodeDateFormatter(pattern: String, locale: Locale): SimpleDateFormat =
    SimpleDateFormat(pattern, locale).apply {
        timeZone = EPISODE_UTC_TZ
    }

/**
 * Formats the secondary episode card line as `"<date> · <runtime>"`, falling back to whichever
 * piece is present, or `null` when neither a valid air date nor a positive runtime exists.
 * Each part is wrapped with [bidiIsolate] so RTL and mixed-direction strings stay ordered cleanly.
 */
fun formatEpisodeMetaLine(
    airDate: String?,
    runtimeMinutes: Int?,
    dateFormatter: SimpleDateFormat,
    formatRuntime: (Int) -> String
): String? {
    val dateText = parseEpisodeAirDateUtc(airDate)
        ?.let { date -> toWesternDigits(dateFormatter.format(date)) }
        ?.takeIf { it.isNotBlank() }
    val runtimeText = runtimeMinutes
        ?.takeIf { it > 0 }
        ?.let(formatRuntime)
        ?.takeIf { it.isNotBlank() }
    return when {
        dateText != null && runtimeText != null -> "${bidiIsolate(dateText)} · ${bidiIsolate(runtimeText)}"
        dateText != null -> bidiIsolate(dateText)
        runtimeText != null -> bidiIsolate(runtimeText)
        else -> null
    }
}
