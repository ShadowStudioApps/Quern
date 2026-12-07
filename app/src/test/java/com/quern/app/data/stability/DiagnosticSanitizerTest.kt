package com.quern.app.data.stability

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticSanitizerTest {

    @Test
    fun stripsUrlsOfAllSupportedSchemes() {
        val raw = listOf(
            "Failed fetching https://addon.example.org/secret-token/manifest.json?key=abc",
            "Server http://192.168.1.10:8096/Items/123",
            "Deep link stremio://example.net/manifest.json",
            "Link quern://link?s=abc&k=xyz",
            "Magnet magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
            "File file:///data/user/0/com.quern.app/files/quern.db",
            "Socket wss://stream.example.com/live/token123"
        ).joinToString("\n")

        val sanitized = DiagnosticSanitizer.sanitizeMessage(raw)

        assertFalse(sanitized.contains("addon.example.org"))
        assertFalse(sanitized.contains("192.168.1.10"))
        assertFalse(sanitized.contains("stremio://"))
        assertFalse(sanitized.contains("quern://"))
        assertFalse(sanitized.contains("magnet:?"))
        assertFalse(sanitized.contains("file://"))
        assertFalse(sanitized.contains("wss://"))
        assertTrue(sanitized.contains(DiagnosticSanitizer.REDACTED_URL))
    }

    @Test
    fun stripsIpv4AndIpv6WhilePreservingVersionAndTimestamps() {
        val raw = "App 1.11.0 at 2026-12-02T20:56:31Z failed connecting to 192.168.1.10:8787, 10.0.0.5, [fe80::1]:8080, 2001:db8:85a3:0:0:8a2e:370:7334, and ::1"
        val sanitized = DiagnosticSanitizer.sanitizeMessage(raw)

        assertTrue("App version must survive", sanitized.contains("1.11.0"))
        assertTrue("UTC timestamp must survive", sanitized.contains("2026-12-02T20:56:31Z"))
        assertFalse(sanitized.contains("192.168.1.10"))
        assertFalse(sanitized.contains("10.0.0.5"))
        assertFalse(sanitized.contains("fe80::1"))
        assertFalse(sanitized.contains("2001:db8"))
        assertFalse(sanitized.contains("::1"))
        assertTrue(sanitized.contains(DiagnosticSanitizer.REDACTED_IP))
    }

    @Test
    fun stripsEmails() {
        val raw = "Auth failed for you@example.com and user.name+tag@sub.domain.org"
        val sanitized = DiagnosticSanitizer.sanitizeMessage(raw)

        assertFalse(sanitized.contains("you@example.com"))
        assertFalse(sanitized.contains("user.name+tag@sub.domain.org"))
        assertTrue(sanitized.contains(DiagnosticSanitizer.REDACTED_EMAIL))
    }

    @Test
    fun stripsTokensAndDebridKeys() {
        val realDebridKey = "ABCD1234EFGH5678IJKL9012MNOP3456QRST7890UVWX1234YZ56"
        val torBoxKey = "550e8400-e29b-41d4-a716-446655440000"
        val allDebridKey = "aBcDeFgHiJkLmNoP1234"
        val premiumizeKey = "pm_1234567890abcdef"
        val jwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"
        val quernCode = "QUERN1:eyJhZGRvbnMiOlsiaHR0cHM6Ly9leGFtcGxlLmNvbSJdfQ=="
        val vaultEnc = "ENC:AAECAwQFBgcICQoLDA0ODw=="
        val shortCustomDebridKey = "my-custom-key"

        val raw = """
            Authorization: Bearer superSecretBearerToken999
            jwt=$jwt
            api_key=secret_key_value_42
            debrid_key=$shortCustomDebridKey
            rd=$realDebridKey
            tb=$torBoxKey
            ad=$allDebridKey
            pm=$premiumizeKey
            code=$quernCode
            vault=$vaultEnc
            custom=$shortCustomDebridKey
        """.trimIndent()

        val sanitized = DiagnosticSanitizer.sanitizeMessage(
            raw,
            knownSecrets = listOf(shortCustomDebridKey)
        )

        listOf(
            "superSecretBearerToken999",
            jwt,
            "secret_key_value_42",
            realDebridKey,
            torBoxKey,
            allDebridKey,
            premiumizeKey,
            quernCode,
            vaultEnc,
            shortCustomDebridKey
        ).forEach { secret ->
            assertFalse("Secret leaked: $secret\nOutput:\n$sanitized", sanitized.contains(secret))
        }
        assertTrue(sanitized.contains(DiagnosticSanitizer.REDACTED_TOKEN))
    }

    @Test
    fun stripsFilePaths() {
        val raw = "Failed reading /data/user/0/com.quern.app/files/quern.db and /storage/emulated/0/Download/movie.mkv and C:\\Users\\alice\\secret.txt"
        val sanitized = DiagnosticSanitizer.sanitizeMessage(raw)

        assertFalse(sanitized.contains("/data/user/0"))
        assertFalse(sanitized.contains("/storage/emulated"))
        assertFalse(sanitized.contains("C:\\Users\\alice"))
        assertTrue(sanitized.contains(DiagnosticSanitizer.REDACTED_PATH))
    }

    @Test
    fun preservesStackFramesWhileSanitizingExceptionMessages() {
        val cause = IllegalStateException("Token Bearer secretToken123456 rejected by https://api.example.com/v1 for you@example.com")
        val top = RuntimeException("Crash reading /data/data/com.quern.app/shared_prefs/s.xml from 192.168.1.10", cause)

        val trace = DiagnosticSanitizer.formatSanitizedStackTrace(top)

        assertTrue(trace.contains("java.lang.RuntimeException"))
        assertTrue(trace.contains("Caused by: java.lang.IllegalStateException"))
        assertTrue(trace.contains("at com.quern.app.data.stability.DiagnosticSanitizerTest"))
        assertFalse(trace.contains("secretToken123456"))
        assertFalse(trace.contains("api.example.com"))
        assertFalse(trace.contains("you@example.com"))
        assertFalse(trace.contains("192.168.1.10"))
        assertFalse(trace.contains("/data/data/com.quern.app"))
    }

    @Test
    fun fullDiagnosticReportLeavesNoSensitiveData() {
        val debridKey = "RDKEY1234567890ABCDEF1234567890ABCDEF1234567890ABCD"
        val email = "you@example.com"
        val url = "https://private.example.org/manifest.json"
        val ip = "192.168.1.44"

        val report = DiagnosticReportBuilder.build(
            DiagnosticReportInput(
                generatedAtMs = 1_764_669_391_000L,
                appVersionName = "1.11.0",
                appVersionCode = 20,
                deviceManufacturer = "Google",
                deviceModel = "TV Streamer",
                androidVersion = "14",
                androidSdkInt = 34,
                layoutClass = "TV",
                isTvHardware = true,
                themeName = "ONYX",
                amoledPureBlack = false,
                interfaceSizePercent = 90,
                safeModeActive = false,
                addonsCount = 3,
                pluginsCount = 1,
                serversCount = 1,
                profilesCount = 2,
                syncSignedIn = true,
                syncStateLabel = "synced",
                lastSyncedAtMs = 1_764_669_000_000L,
                roomVersion = 7,
                crashes = listOf(
                    CrashRecord(
                        timestampMs = 1_764_669_100_000L,
                        appVersionName = "1.11.0",
                        appVersionCode = 20,
                        threadName = "main",
                        exceptionClass = "java.io.IOException",
                        message = "Error from $url at $ip for $email key=$debridKey",
                        stackTrace = "java.io.IOException: $url $debridKey\n    at com.quern.app.Test.run(Test.kt:10)"
                    )
                ),
                metrics = MetricsSnapshot(
                    playbackStarts = 4,
                    playbackFailures = 1,
                    sourceSwitches = 2,
                    events = listOf(
                        MetricEvent(1_764_669_200_000L, MetricEventType.HOME_FIRST_ROW, durationMs = 420L),
                        MetricEvent(1_764_669_250_000L, MetricEventType.PLAYBACK_FIRST_FRAME, durationMs = 890L)
                    )
                ),
                knownSecrets = listOf(debridKey, email)
            )
        )

        assertTrue(report.contains("App version: 1.11.0 (20)"))
        assertTrue(report.contains("Room schema version: v7"))
        assertTrue(report.contains("Playback failure rate: 25.0% (1/4)"))
        assertTrue("Event names must stay readable", report.contains("HOME_FIRST_ROW"))
        assertTrue("Event names must stay readable", report.contains("PLAYBACK_FIRST_FRAME"))
        assertFalse(report.contains(debridKey))
        assertFalse(report.contains(email))
        assertFalse(report.contains("private.example.org"))
        assertFalse(report.contains(ip))
    }

    @Test
    fun preservesIdentifiersAndEventNamesWhileRedactingRealSecretsOnSameLine() {
        val raw = listOf(
            "- 2026-12-07T10:15:00Z PLAYBACK_FIRST_FRAME 890ms",
            "- 2026-12-07T10:15:05Z PLAYBACK_FAILURE ERROR_CODE_IO_NETWORK_CONNECTION_FAILED (attempt 2)",
            "IllegalStateException in MediaCodecVideoRenderer at line 42 for you@example.com",
            "SOURCE_SWITCHED from https://addon.example.org/stream on 192.168.1.10 with token aBcDeFgHiJkLmNoP1234",
            "api_key=my_real_secret_key_99 and RDKEY1234567890ABCDEF1234567890ABCDEF1234567890ABCD"
        ).joinToString("\n")

        val sanitized = DiagnosticSanitizer.sanitizeMultiline(raw)

        // Short identifiers, event names, class names, and enum values stay readable
        listOf(
            "PLAYBACK_FIRST_FRAME",
            "PLAYBACK_FAILURE",
            "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
            "IllegalStateException",
            "MediaCodecVideoRenderer",
            "SOURCE_SWITCHED"
        ).forEach { id ->
            assertTrue("Expected identifier to remain readable: $id\nOutput:\n$sanitized", sanitized.contains(id))
        }

        // Real secrets, URLs, IPs, and emails are still redacted
        listOf(
            "you@example.com",
            "addon.example.org",
            "192.168.1.10",
            "aBcDeFgHiJkLmNoP1234",
            "my_real_secret_key_99",
            "RDKEY1234567890ABCDEF1234567890ABCDEF1234567890ABCD"
        ).forEach { secret ->
            assertFalse("Expected secret to be redacted: $secret\nOutput:\n$sanitized", sanitized.contains(secret))
        }
    }
}
