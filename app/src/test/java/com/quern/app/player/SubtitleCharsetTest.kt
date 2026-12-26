package com.quern.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.charset.Charset

class SubtitleCharsetTest {
    private val windows1256 = Charset.forName("windows-1256")
    private val srt = "1\r\n00:00:01,000 --> 00:00:04,000\r\nمرحباً، كيف حالك؟ پچگ\r\n\r\n" +
        "2\r\n00:00:05,000 --> 00:00:08,000\r\nأنا بخير... شكراً لك!\r\n"

    private fun convert(bytes: ByteArray, language: String?) =
        SubtitleCharset.toUtf8(bytes, 0, bytes.size, language)?.toString(Charsets.UTF_8)

    @Test
    fun windowsArabicBecomesReadableUtf8() {
        val bytes = srt.toByteArray(windows1256)
        listOf("ar", "ara", "AR-SA", "Arabic", "fas").forEach { assertEquals(srt, convert(bytes, it)) }
    }

    @Test
    fun utf8IsLeftAlone() {
        assertNull(convert(srt.toByteArray(Charsets.UTF_8), "ara"))
        assertNull(convert(byteArrayOf(-17, -69, -65) + srt.toByteArray(Charsets.UTF_8), "ara"))
        assertNull(convert("plain ascii".toByteArray(), "ara"))
    }

    @Test
    fun oneBrokenByteDoesNotReEncodeAUtf8File() {
        assertNull(convert(srt.toByteArray(Charsets.UTF_8) + byteArrayOf(-1), "ara"))
    }

    @Test
    fun utf16WithByteOrderMarkIsLeftAlone() {
        assertNull(convert(srt.toByteArray(Charsets.UTF_16), "ara"))
    }

    @Test
    fun otherLanguagesAreNotGuessed() {
        val bytes = srt.toByteArray(windows1256)
        listOf("fr", "ru", "und", "", null).forEach { assertNull(convert(bytes, it)) }
    }

    @Test
    fun onlyTheGivenRangeIsRead() {
        val body = srt.toByteArray(windows1256)
        val padded = ByteArray(3) + body + ByteArray(2)
        assertEquals(srt, SubtitleCharset.toUtf8(padded, 3, body.size, "ar")!!.toString(Charsets.UTF_8))
    }
}
