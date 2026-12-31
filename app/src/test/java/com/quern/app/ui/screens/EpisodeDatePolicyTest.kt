package com.quern.app.ui.screens

import com.quern.app.ui.components.bidiIsolate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class EpisodeDatePolicyTest {
    private val enFormatter = createEpisodeDateFormatter("MMM d, yyyy", Locale.US)
    private val arFormatter = createEpisodeDateFormatter("d MMM yyyy", Locale("ar"))

    private fun fmtMin(m: Int) = "$m min"

    @Test
    fun parseEpisodeAirDateUtc_acceptsValidIsoAndTimestamp() {
        val date = parseEpisodeAirDateUtc("2023-01-08")
        assertNotNull(date)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { time = date!! }
        assertEquals(2023, cal.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, cal.get(Calendar.MONTH))
        assertEquals(8, cal.get(Calendar.DAY_OF_MONTH))

        val fromTs = parseEpisodeAirDateUtc("2023-01-08T00:00:00.000Z")
        assertEquals(date, fromTs)
    }

    @Test
    fun parseEpisodeAirDateUtc_rejectsNullShortInvalidAndGarbage() {
        assertNull(parseEpisodeAirDateUtc(null))
        assertNull(parseEpisodeAirDateUtc(""))
        assertNull(parseEpisodeAirDateUtc("   "))
        assertNull(parseEpisodeAirDateUtc("2023-01"))
        assertNull(parseEpisodeAirDateUtc("2023-1-8"))
        assertNull(parseEpisodeAirDateUtc("2023-02-30"))
        assertNull(parseEpisodeAirDateUtc("2023-13-01"))
        assertNull(parseEpisodeAirDateUtc("2023-01-08garbage"))
        assertNull(parseEpisodeAirDateUtc("not-a-date"))
    }

    @Test
    fun formatEpisodeMetaLine_joinsValidDateAndRuntime() {
        val line = formatEpisodeMetaLine("2023-01-08", 53, enFormatter, ::fmtMin)
        assertEquals("${bidiIsolate("Jan 8, 2023")} · ${bidiIsolate("53 min")}", line)
    }

    @Test
    fun formatEpisodeMetaLine_handlesDateOnlyAndFutureDate() {
        assertEquals(
            bidiIsolate("Jan 8, 2023"),
            formatEpisodeMetaLine("2023-01-08", null, enFormatter, ::fmtMin)
        )
        assertEquals(
            bidiIsolate("Jan 8, 2023"),
            formatEpisodeMetaLine("2023-01-08", 0, enFormatter, ::fmtMin)
        )
        assertEquals(
            bidiIsolate("Nov 15, 2030"),
            formatEpisodeMetaLine("2030-11-15", -5, enFormatter, ::fmtMin)
        )
    }

    @Test
    fun formatEpisodeMetaLine_handlesMissingOrGarbageDateWithRuntime() {
        assertEquals(
            bidiIsolate("53 min"),
            formatEpisodeMetaLine(null, 53, enFormatter, ::fmtMin)
        )
        assertEquals(
            bidiIsolate("53 min"),
            formatEpisodeMetaLine("2023-02", 53, enFormatter, ::fmtMin)
        )
        assertEquals(
            bidiIsolate("53 min"),
            formatEpisodeMetaLine("garbage", 53, enFormatter, ::fmtMin)
        )
    }

    @Test
    fun formatEpisodeMetaLine_returnsNullWhenNeitherValidDateNorRuntime() {
        assertNull(formatEpisodeMetaLine(null, null, enFormatter, ::fmtMin))
        assertNull(formatEpisodeMetaLine(null, 0, enFormatter, ::fmtMin))
        assertNull(formatEpisodeMetaLine("", 0, enFormatter, ::fmtMin))
        assertNull(formatEpisodeMetaLine("2023-99-99", null, enFormatter, ::fmtMin))
        assertNull(formatEpisodeMetaLine("abc", 0, enFormatter, ::fmtMin))
    }

    @Test
    fun formatEpisodeMetaLine_normalizesDigitsToWesternInArabic() {
        val line = formatEpisodeMetaLine("2023-01-08", 53, arFormatter) { "$it د" }
        assertNotNull(line)
        val hasArabicIndic = line!!.any { it in '\u0660'..'\u0669' || it in '\u06F0'..'\u06F9' }
        assertEquals(false, hasArabicIndic)
        assertEquals(true, line.contains("2023"))
        assertEquals(true, line.contains("8"))
        assertEquals(true, line.contains("53 د"))
    }
}
