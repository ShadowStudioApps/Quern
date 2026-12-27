package com.quern.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

class RtlSubtitleTextTest {
    private val rlm = "\u200F"

    private fun fix(text: String, language: String? = "ar") = RtlSubtitleText.apply(text, language)

    @Test
    fun `a period stored at the start moves to the end`() {
        assertEquals("${rlm}حسنا، لنبدأ.$rlm", fix(".حسنا، لنبدأ"))
    }

    @Test
    fun `a period already at the end stays there`() {
        assertEquals("${rlm}حسنا.$rlm", fix("حسنا."))
    }

    @Test
    fun `left to right marks at the edges are replaced`() {
        assertEquals("${rlm}حسنا.$rlm", fix("\u202Aحسنا.\u202C"))
    }

    @Test
    fun `each line is handled on its own`() {
        assertEquals("${rlm}أعطني مصباحا.$rlm\n${rlm}من أولا؟$rlm", fix(".أعطني مصباحا\nمن أولا؟"))
    }

    @Test
    fun `ellipsis, dashes and lines that already end in punctuation keep their start`() {
        assertEquals("$rlm...ثم ذهب$rlm", fix("...ثم ذهب"))
        assertEquals("$rlm- مرحبا$rlm", fix("- مرحبا"))
        assertEquals("$rlm.حسنا؟$rlm", fix(".حسنا؟"))
    }

    @Test
    fun `a mixed line is treated as right to left`() {
        assertEquals("${rlm}NASA أعلنت ذلك.$rlm", fix(".NASA أعلنت ذلك"))
    }

    @Test
    fun `other languages and lines without right to left letters are untouched`() {
        assertEquals(".حسنا", fix(".حسنا", "en"))
        assertEquals(".حسنا", fix(".حسنا", null))
        assertEquals(".NASA 2026", fix(".NASA 2026"))
    }
}
