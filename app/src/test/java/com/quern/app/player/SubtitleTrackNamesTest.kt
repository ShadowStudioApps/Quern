package com.quern.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleTrackNamesTest {
    @Test
    fun `preferred language comes first and the rest keep their order`() {
        val tracks = listOf("it", "en", "ara", "fr", "ar")
        assertEquals(
            listOf("ara", "ar", "it", "en", "fr"),
            SubtitleTrackNames.preferredFirst(tracks, "ar") { it }
        )
        assertEquals(tracks, SubtitleTrackNames.preferredFirst(tracks, null) { it })
    }

    @Test
    fun `a bare code becomes the language name and identical entries are numbered`() {
        val arabic = "\u2068العربية\u2069"
        assertEquals(
            listOf("$arabic 1 • Addon", "$arabic 2 • Addon", "\u2068English\u2069 • Addon"),
            SubtitleTrackNames.displayLabels(
                listOf("ARA • Addon" to "ar", "ARA • Addon" to "ar", "ENG • Addon" to "en")
            )
        )
    }

    @Test
    fun `named, unknown and mismatched labels stay as they are`() {
        assertEquals(
            listOf("Italiano", "SDH", "XYZ • Addon"),
            SubtitleTrackNames.displayLabels(
                listOf("Italiano" to "it", "SDH" to "en", "XYZ • Addon" to "xyz")
            )
        )
    }
}
