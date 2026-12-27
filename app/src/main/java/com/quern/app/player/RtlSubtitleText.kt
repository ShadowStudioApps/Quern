package com.quern.app.player

/**
 * Keeps sentence punctuation on the correct side of Arabic-script subtitle lines. Some files store
 * the final period at the start of the line, a workaround for players without bidi support; others
 * carry marks that lay the line out left to right.
 */
object RtlSubtitleText {
    data class Edit(val start: Int, val end: Int, val replacement: String)

    private const val RLM = "\u200F"
    private val languages = setOf("ar", "ara", "arb", "fa", "fas", "per", "ur", "urd", "he", "heb", "iw", "yi")
    private const val MOVABLE = ".،,!:؛"
    private const val TERMINAL = ".،,!:؛?؟…"

    /** Edits for one cue, ordered from the end of the text so they can be applied one after another. */
    fun edits(text: String, language: String?): List<Edit> {
        val code = language?.lowercase()?.substringBefore('-')?.substringBefore('_')
        if (code !in languages) return emptyList()
        val result = mutableListOf<Edit>()
        var lineStart = 0
        for (line in text.split('\n')) {
            fixLine(line, lineStart, result)
            lineStart += line.length + 1
        }
        return result.asReversed()
    }

    fun apply(text: String, language: String?): String {
        val builder = StringBuilder(text)
        edits(text, language).forEach { builder.replace(it.start, it.end, it.replacement) }
        return builder.toString()
    }

    private fun fixLine(line: String, offset: Int, out: MutableList<Edit>) {
        var start = 0
        var end = line.length
        while (start < end && isPadding(line[start])) start++
        while (end > start && isPadding(line[end - 1])) end--
        if ((start until end).none { isRtlLetter(line[it]) }) return

        var moved = ""
        if (end - start > 1 && line[start] in MOVABLE && line[start + 1] !in TERMINAL && line[end - 1] !in TERMINAL) {
            moved = line[start].toString()
            start++
            while (start < end && isPadding(line[start])) start++
        }
        out += Edit(offset, offset + start, RLM)
        out += Edit(offset + end, offset + line.length, moved + RLM)
    }

    /** Whitespace and invisible direction marks at the edges of a line. */
    private fun isPadding(c: Char): Boolean =
        c.isWhitespace() || c == '\u200E' || c == '\u200F' || c == '\uFEFF' ||
            c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069'

    private fun isRtlLetter(c: Char): Boolean {
        if (!c.isLetter()) return false
        val direction = Character.getDirectionality(c)
        return direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
            direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }
}
