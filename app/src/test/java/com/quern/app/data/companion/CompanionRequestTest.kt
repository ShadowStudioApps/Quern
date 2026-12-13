package com.quern.app.data.companion

import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class CompanionRequestTest {
    @Test fun earlyDisconnectIsQuietAndNextRequestStillParses() {
        for (input in listOf("", "GET /", "GET / HTTP/1.1\r\nHost: example.com", "POST /addon HTTP/1.1\r\n")) {
            assertNull(readCompanionRequest(Buffer().writeUtf8(input)))
        }
        val next = readCompanionRequest(Buffer().writeUtf8("GET /diagnostics.txt HTTP/1.1\r\n\r\n"))
        assertEquals("/diagnostics.txt", next?.path)
    }

    @Test fun existingRoutesPreserveFormBytesAndPairingHeaders() {
        val body = "data=اختبار"
        for ((path, tab) in mapOf("/debrid" to "debrid", "/addon" to "addons",
            "/server" to "servers", "/json-import" to "import")) {
            val reader = Buffer().writeUtf8("POST $path HTTP/1.1\r\nX-Quern-Code: test\r\n" +
                "Content-Length: ${body.encodeToByteArray().size}\r\n\r\n$body")
            val request = readCompanionRequest(reader)!!
            assertEquals(tab, tabForPath(request.path))
            assertEquals("test", request.pairingHeader)
            assertEquals(body, reader.readUtf8(request.length.toLong()))
        }
        val cookie = readCompanionRequest(Buffer().writeUtf8(
            "POST /backup/unlock HTTP/1.1\r\nCookie: quern_pair=test\r\n\r\n"))!!
        assertTrue(cookie.pairingHeader.isEmpty())
        assertEquals("test", cookie.cookie)
        assertTrue(CompanionBackup(null).handles(cookie.path))
    }
}
