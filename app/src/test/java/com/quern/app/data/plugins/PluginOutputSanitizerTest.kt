package com.quern.app.data.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginOutputSanitizerTest {

    @Test
    fun validOutput_isSanitizedAndNormalized() {
        val raw = """
            {
              "streams": [
                {
                  "title": "  1080p\r\nDirect  ",
                  "url": "https://cdn.example.com/video/example.m3u8",
                  "headers": {
                    "referer": "https://example.com/\r\nX-Injected: bad",
                    "User-Agent": "Quern/1.0",
                    "Authorization": "Bearer secret-should-be-dropped",
                    "Cookie": "session=dropped"
                  },
                  "quality": "2160p UHD",
                  "sizeBytes": 2254857830,
                  "subtitles": [
                    {
                      "url": "https://cdn.example.com/subs/en.vtt",
                      "language": "en",
                      "label": "English"
                    },
                    {
                      "url": "file:///etc/hosts",
                      "language": "xx",
                      "label": "Bad"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = PluginOutputSanitizer.sanitize(raw)
        assertEquals(1, result.size)
        val s = result.single()
        assertEquals("1080p  Direct", s.title)
        assertEquals("https://cdn.example.com/video/example.m3u8", s.url)
        assertEquals("4K", s.quality)
        assertEquals(2254857830L, s.sizeBytes)
        assertEquals(
            mapOf(
                "Referer" to "https://example.com/X-Injected: bad",
                "User-Agent" to "Quern/1.0"
            ),
            s.headers
        )
        assertEquals(1, s.subtitles.size)
        assertEquals("https://cdn.example.com/subs/en.vtt", s.subtitles.single().url)
    }

    @Test
    fun capsAt30Streams() {
        val streamsJson = (1..45).joinToString(prefix = "[", postfix = "]") { idx ->
            """{"title":"Stream $idx","url":"https://cdn.example.com/s$idx.mp4","quality":"1080p"}"""
        }
        val result = PluginOutputSanitizer.sanitize("""{"streams":$streamsJson}""")
        assertEquals(PluginOutputSanitizer.MAX_STREAMS, result.size)
        assertEquals("Stream 1", result.first().title)
        assertEquals("Stream 30", result.last().title)
    }

    @Test
    fun dropsUnsafeSchemesAndPrivateHosts() {
        val raw = """
            {
              "streams": [
                {"title":"File","url":"file:///data/data/com.quern.app/databases/quern.db"},
                {"title":"Content","url":"content://com.quern.app.fileprovider/x"},
                {"title":"JS","url":"javascript:alert(1)"},
                {"title":"Loopback","url":"http://127.0.0.1/video.mp4"},
                {"title":"LAN","url":"https://192.168.1.10/video.mp4"},
                {"title":"Localhost","url":"https://localhost/video.mp4"},
                {"title":"UserInfo","url":"https://user:pass@cdn.example.com/video.mp4"},
                {"title":"PlainHttp","url":"http://cdn.example.com/video.mp4"},
                {"title":"Secure","url":"https://cdn.example.com/video.mp4","subtitles":[{"url":"http://cdn.example.com/en.vtt"}]}
              ]
            }
        """.trimIndent()
        val result = PluginOutputSanitizer.sanitize(raw)
        assertEquals(1, result.size)
        assertEquals("Secure", result.single().title)
        assertTrue(result.single().subtitles.isEmpty())
    }

    @Test
    fun enforcesSizeBoundsAndQualityVocabulary() {
        val raw = """
            {
              "streams": [
                {"title":"Neg","url":"https://cdn.example.com/1.mp4","sizeBytes":-5,"quality":"fhd"},
                {"title":"Huge","url":"https://cdn.example.com/2.mp4","sizeBytes":999999999999999,"quality":"720p"},
                {"title":"UnknownQ","url":"https://cdn.example.com/3.mp4","sizeBytes":1024,"quality":"cam"}
              ]
            }
        """.trimIndent()
        val result = PluginOutputSanitizer.sanitize(raw)
        assertEquals(3, result.size)
        assertNull(result[0].sizeBytes)
        assertEquals("1080p", result[0].quality)
        assertNull(result[1].sizeBytes)
        assertEquals("720p", result[1].quality)
        assertEquals(1024L, result[2].sizeBytes)
        assertNull(result[2].quality)
    }

    @Test
    fun capsHeaderValueLengthTo512() {
        val longVal = "a".repeat(800)
        val headers = PluginOutputSanitizer.sanitizeHeaders(mapOf("User-Agent" to longVal))
        assertEquals(512, headers["User-Agent"]?.length)
    }

    @Test
    fun dropsControlAndNonAsciiHeaderValues() {
        val headers = PluginOutputSanitizer.sanitizeHeaders(
            mapOf("User-Agent" to "bad\u0000value", "Accept" to "bad\u0080value")
        )
        assertTrue(headers.isEmpty())
    }

    @Test
    fun malformedJsonReturnsEmptyList() {
        assertTrue(PluginOutputSanitizer.sanitize("not json").isEmpty())
        assertTrue(PluginOutputSanitizer.sanitize("{}").isEmpty())
    }
}
