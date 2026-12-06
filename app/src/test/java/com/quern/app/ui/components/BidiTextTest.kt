package com.quern.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class BidiTextTest {

    @Test
    fun wrapsNonEmptyTextInFirstStrongIsolates() {
        assertEquals("\u2068الحلقة 4\u2069", bidiIsolate("الحلقة 4"))
        assertEquals("\u2068Episode 4\u2069", bidiIsolate("Episode 4"))
    }

    @Test
    fun leavesEmptyStringUnchangedAndIsIdempotent() {
        assertEquals("", bidiIsolate(""))
        val once = bidiIsolate("الحلقة 4")
        assertEquals(once, bidiIsolate(once))
    }

    @Test
    fun isolatesArabicTitleInsideMixedDirectionLabels() {
        assertEquals(
            "S1E4 · \u2068الحلقة 4\u2069",
            "S1E4 · ${bidiIsolate("الحلقة 4")}"
        )
        assertEquals(
            "\u2068اللعبة\u2069 · S1E5",
            "${bidiIsolate("اللعبة")} · S1E5"
        )
    }
}
