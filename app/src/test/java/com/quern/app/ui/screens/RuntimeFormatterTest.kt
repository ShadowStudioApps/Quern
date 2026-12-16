package com.quern.app.ui.screens

import com.quern.app.ui.theme.toWesternDigits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuntimeFormatterTest {

    @Test
    fun formatRuntimeReadable_supportsAllRequiredFormats() {
        assertEquals("1h 52m", formatRuntimeReadable("112 min"))
        assertEquals("1h 52m", formatRuntimeReadable("112"))
        assertEquals("1h 52m", formatRuntimeReadable("1h 52m"))
        assertEquals("1h", formatRuntimeReadable("1h"))
        assertEquals("2h 5m", formatRuntimeReadable("2 hr 5 min"))
        assertEquals("1h 52m", formatRuntimeReadable("PT1H52M"))
        assertEquals("1h 52m", formatRuntimeReadable("1:52:00"))
    }

    @Test
    fun formatRuntimeReadable_edgeCasesAndUnknownText() {
        assertNull(formatRuntimeReadable(null))
        assertNull(formatRuntimeReadable("   "))
        assertEquals("45m", formatRuntimeReadable("45 min"))
        assertEquals("45m", formatRuntimeReadable("PT45M"))
        assertEquals("45m", formatRuntimeReadable("0:45:00"))
        assertEquals("2h", formatRuntimeReadable("120"))
        assertEquals("2h", formatRuntimeReadable("PT2H"))
        assertEquals("TBD", formatRuntimeReadable("TBD"))
        assertEquals("approx two hours", formatRuntimeReadable("approx two hours"))
        assertEquals("Season 1", formatRuntimeReadable("Season 1"))
    }

    @Test
    fun toWesternDigits_convertsArabicIndicDigitsToAscii() {
        assertEquals("0123456789", toWesternDigits("٠١٢٣٤٥٦٧٨٩"))
        assertEquals("المصادر النشطة • 3 مصادر", toWesternDigits("المصادر النشطة • ٣ مصادر"))
        assertEquals("م1 ح12", toWesternDigits("م١ ح١٢"))
    }
}
