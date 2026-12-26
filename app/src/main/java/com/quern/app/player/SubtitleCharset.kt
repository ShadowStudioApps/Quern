package com.quern.app.player

import java.nio.charset.Charset

/**
 * Media3 reads a subtitle file without a byte order mark as UTF-8 only. Many Arabic-script
 * files are still saved as windows-1256 and would show as replacement characters.
 */
object SubtitleCharset {
    private val arabicScriptLanguages = setOf("ar", "ara", "arabic", "fa", "fas", "per", "ur", "urd")

    /** Returns the text re-encoded as UTF-8, or null when the bytes should be used as they are. */
    fun toUtf8(data: ByteArray, offset: Int, length: Int, language: String?): ByteArray? {
        val code = language?.lowercase()?.substringBefore('-')?.substringBefore('_')
        if (code !in arabicScriptLanguages) return null
        val end = offset + length
        if (hasByteOrderMark(data, offset, end) || looksLikeUtf8(data, offset, end)) return null
        return String(data, offset, length, Charset.forName("windows-1256")).toByteArray(Charsets.UTF_8)
    }

    private fun hasByteOrderMark(data: ByteArray, start: Int, end: Int): Boolean {
        fun at(i: Int) = if (start + i < end) data[start + i].toInt() and 0xFF else -1
        return (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) ||
            (at(0) == 0xFF && at(1) == 0xFE) ||
            (at(0) == 0xFE && at(1) == 0xFF)
    }

    /** True unless broken sequences are at least as common as valid ones, so one bad byte changes nothing. */
    private fun looksLikeUtf8(data: ByteArray, start: Int, end: Int): Boolean {
        var valid = 0
        var broken = 0
        var i = start
        while (i < end) {
            val lead = data[i].toInt() and 0xFF
            if (lead < 0x80) {
                i++
                continue
            }
            val following = when (lead) {
                in 0xC2..0xDF -> 1
                in 0xE0..0xEF -> 2
                in 0xF0..0xF4 -> 3
                else -> 0
            }
            val complete = following > 0 && i + following < end &&
                (1..following).all { data[i + it].toInt() and 0xC0 == 0x80 }
            if (complete) {
                valid++
                i += following + 1
            } else {
                broken++
                i++
            }
        }
        return broken == 0 || valid > broken
    }
}
