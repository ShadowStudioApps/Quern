package com.quern.app.data.addons

import com.quern.app.domain.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleMatchTest {

    @Test
    fun `extra segment encodes spaces and separators`() {
        val hint = SubtitleFileHint("00ff", 1234L, "My Show & Co.mkv")
        assertEquals("/videoHash=00ff&videoSize=1234&filename=My%20Show%20%26%20Co.mkv", hint.extraSegment())
    }

    @Test
    fun `an empty hint adds nothing to the request`() {
        assertEquals("", SubtitleFileHint().extraSegment())
        assertEquals("", SubtitleFileHint(videoHash = " ", videoSize = 0L, filename = "").extraSegment())
    }

    @Test
    fun `hash adds the file size to the words of both ends`() {
        val head = ByteArray(SubtitleFileMatch.HASH_CHUNK_BYTES).also { it[0] = 1 }
        val tail = ByteArray(SubtitleFileMatch.HASH_CHUNK_BYTES).also { it[9] = 1 }
        // 0x20000 + 1 + 0x100 (the second byte of a little-endian word).
        assertEquals("0000000000020101", SubtitleFileMatch.videoFileHash(131_072L, head, tail))
    }

    @Test
    fun `file name comes from the url only when it is a video`() {
        assertEquals("A Movie.mkv", SubtitleFileMatch.filenameFromUrl("https://example.com/d/A%20Movie.mkv?t=1"))
        assertNull(SubtitleFileMatch.filenameFromUrl("https://example.com/stream/abc123"))
    }

    @Test
    fun `a personal server address is recognised by scheme, host and port`() {
        val servers = listOf("http://192.168.1.10:8096/")
        assertTrue(SubtitleFileMatch.isServedBy("http://192.168.1.10:8096/Videos/1/stream.mkv", servers))
        assertFalse(SubtitleFileMatch.isServedBy("http://192.168.1.10:9000/Videos/1/stream.mkv", servers))
    }

    @Test
    fun `total size is read from the content range`() {
        assertEquals(5_000L, SubtitleFileMatch.totalSizeFromContentRange("bytes 0-99/5000"))
        assertNull(SubtitleFileMatch.totalSizeFromContentRange("bytes 0-99/*"))
    }

    @Test
    fun `matched tracks go first and change the pick only when the first one differs`() {
        val current = listOf(track("https://example.com/a", "ara"), track("https://example.com/b", "eng"))
        val merged = MatchedSubtitlePolicy.merge(current, listOf(track("https://example.com/c", "ar")))
        assertEquals("https://example.com/c", merged.first().url)
        assertEquals(3, merged.size)
        assertTrue(MatchedSubtitlePolicy.changesFirstChoice(current, merged))

        val same = MatchedSubtitlePolicy.merge(current, listOf(current.first()))
        assertFalse(MatchedSubtitlePolicy.changesFirstChoice(current, same))
    }

    private fun track(url: String, language: String) =
        SubtitleTrack(id = url, url = url, language = language, label = language)
}
