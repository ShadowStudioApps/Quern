package com.quern.app.data.stability

/**
 * Strips URLs, IPs, emails, tokens, Debrid keys, and file paths from crash messages,
 * stack traces, and diagnostic reports so no sensitive or personal data leaves the device.
 */
object DiagnosticSanitizer {

    const val REDACTED_URL = "[REDACTED_URL]"
    const val REDACTED_IP = "[REDACTED_IP]"
    const val REDACTED_EMAIL = "[REDACTED_EMAIL]"
    const val REDACTED_TOKEN = "[REDACTED_TOKEN]"
    const val REDACTED_PATH = "[REDACTED_PATH]"

    private val urlRegex = Regex(
        """(?i)\b(?:https?|stremio|quern|wss?|ftps?|file|content)://[^\s"'<>)\]}]+|magnet:\?[^\s"'<>)\]}]+"""
    )

    private val emailRegex = Regex(
        """\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"""
    )

    // IPv4 (4 octets, optional :port) — does not match 3-part versions like 1.11.0
    private val ipv4Regex = Regex(
        """\b(?:(?:25[0-5]|2[0-4]\d|1?\d\d?)\.){3}(?:25[0-5]|2[0-4]\d|1?\d\d?)(?::\d{1,5})?\b"""
    )

    // Bracketed IPv6, compressed IPv6 (with ::), or 4+ group IPv6 (avoids HH:MM:SS timestamps)
    private val ipv6BracketRegex = Regex(
        """\[[0-9a-fA-F:]{2,}\](?::\d{1,5})?"""
    )
    private val ipv6CompressedRegex = Regex(
        """(?<![:\w])(?:[0-9a-fA-F]{1,4}:){1,7}:(?:[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4})*)?(?![:\w])|(?<![:\w])::(?:[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4})*)?(?![:\w])"""
    )
    private val ipv6FullRegex = Regex(
        """(?<![:\w])(?:[0-9a-fA-F]{1,4}:){3,7}[0-9a-fA-F]{1,4}(?![:\w])"""
    )

    // Auth headers (Bearer / Basic / Token)
    private val authHeaderRegex = Regex(
        """(?i)\b(Bearer|Basic|Token)\s+[A-Za-z0-9._~+/=-]{6,}"""
    )

    // JWT (three base64url segments starting with eyJ)
    private val jwtRegex = Regex(
        """\beyJ[A-Za-z0-9_-]{6,}\.[A-Za-z0-9_-]{6,}\.[A-Za-z0-9_-]{4,}\b"""
    )

    // Key/value pairs mentioning secret/token/key/debrid/auth/password/cookie/session
    private val serverSecretRegex = Regex(
        """(?i)\b(?:api_?key|x-(?:plex|emby)-token|token)\b["']?\s*[:=]\s*["']?[^\s"',;}&\]]+"""
    )
    private val keyValueSecretRegex = Regex(
        """(?i)\b(api[_-]?key|apikey|access[_-]?token|refresh[_-]?token|auth[_-]?token|id[_-]?token|token|secret|password|passwd|pwd|debrid[_-]?key|real[_-]?debrid|all[_-]?debrid|torbox|premiumize|x-api-key|authorization|session[_-]?id|cookie)\b(\s*[:=]\s*["']?)([^\s"',;}\])]{4,})(["']?)"""
    )

    // Quern portable sync codes and SecureVault prefixes
    private val quernSecretPrefixRegex = Regex(
        """\b(?:QUERN1|ENC|RAW):[A-Za-z0-9+/=_-]{6,}"""
    )

    // Common prefixed API keys (Supabase, GitHub, Stripe-like, etc.)
    private val prefixedKeyRegex = Regex(
        """\b(?:sb|sk|pk|ghp|gho|ghu|ghs|ghr|pat|rd|ad|tb|pm)_[A-Za-z0-9_-]{10,}\b"""
    )

    // UUIDs (e.g. TorBox API keys, Supabase user/session IDs)
    private val uuidRegex = Regex(
        """\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"""
    )

    // Real-Debrid (52-char uppercase alnum), AllDebrid / Premiumize / generic opaque tokens (>=16 chars with letters+digits, or >=24 hex)
    private val upperAlnumKeyRegex = Regex(
        """\b(?=[A-Z0-9]{16,}\b)(?:(?=[A-Z0-9]*\d)[A-Z0-9]{16,}|[A-Z0-9]{24,})\b"""
    )
    private val mixedAlnumTokenRegex = Regex(
        """\b(?=[A-Za-z0-9_-]{16,}\b)(?=[A-Za-z0-9_-]*\d)(?=[A-Za-z0-9_-]*[A-Za-z])[A-Za-z0-9_-]{16,}\b"""
    )
    private val longHexRegex = Regex(
        """\b[0-9a-fA-F]{24,}\b"""
    )

    // File paths: Windows paths and Unix/Android paths (2+ segments or known root dirs)
    private val windowsPathRegex = Regex(
        """\b[A-Za-z]:\\[^\s"'<>)\],;]+"""
    )
    private val unixKnownRootPathRegex = Regex(
        """(?<![A-Za-z0-9_])/(?:data|storage|sdcard|mnt|proc|sys|system|vendor|apex|cache|tmp|var|etc|home|Users|root|android_asset|emulated)(?:/[^\s"'<>)\],;:]*)+"""
    )
    private val unixGenericPathRegex = Regex(
        """(?<![A-Za-z0-9_:/])(?:/[A-Za-z0-9._-]+){2,}/?"""
    )

    // Matches standard Java/Kotlin stack trace frame lines like "\tat com.quern.app.Foo.bar(Foo.kt:42)"
    private val stackFrameLineRegex = Regex(
        """^\s*at\s+[A-Za-z0-9_.$<>]+\([^)]*\)\s*$"""
    )

    /**
     * Sanitizes a single message or free-form text block.
     * Any literal secrets passed in [knownSecrets] (length >= 4) are stripped first.
     */
    fun sanitizeMessage(text: String, knownSecrets: Collection<String> = emptyList()): String {
        if (text.isEmpty()) return text
        var out = text

        for (secret in knownSecrets) {
            val trimmed = secret.trim()
            if (trimmed.length >= 4 && out.contains(trimmed)) {
                out = out.replace(trimmed, REDACTED_TOKEN)
            }
        }

        out = urlRegex.replace(out, REDACTED_URL)
        out = emailRegex.replace(out, REDACTED_EMAIL)
        out = authHeaderRegex.replace(out) { m -> "${m.groupValues[1]} $REDACTED_TOKEN" }
        out = jwtRegex.replace(out, REDACTED_TOKEN)
        out = quernSecretPrefixRegex.replace(out, REDACTED_TOKEN)
        out = serverSecretRegex.replace(out, REDACTED_TOKEN)
        out = keyValueSecretRegex.replace(out) { m ->
            "${m.groupValues[1]}${m.groupValues[2]}$REDACTED_TOKEN${m.groupValues[4]}"
        }
        out = prefixedKeyRegex.replace(out, REDACTED_TOKEN)
        out = uuidRegex.replace(out, REDACTED_TOKEN)
        out = ipv4Regex.replace(out, REDACTED_IP)
        out = ipv6BracketRegex.replace(out, REDACTED_IP)
        out = ipv6CompressedRegex.replace(out, REDACTED_IP)
        out = ipv6FullRegex.replace(out, REDACTED_IP)
        out = windowsPathRegex.replace(out, REDACTED_PATH)
        out = unixKnownRootPathRegex.replace(out, REDACTED_PATH)
        out = unixGenericPathRegex.replace(out, REDACTED_PATH)
        out = upperAlnumKeyRegex.replace(out, REDACTED_TOKEN)
        out = mixedAlnumTokenRegex.replace(out, REDACTED_TOKEN)
        out = longHexRegex.replace(out, REDACTED_TOKEN)
        return out
    }

    /**
     * Sanitizes a multi-line stack trace or diagnostic report while preserving
     * standard `at pkg.Class.method(File.kt:123)` stack frames.
     */
    fun sanitizeMultiline(text: String, knownSecrets: Collection<String> = emptyList()): String {
        if (text.isEmpty()) return text
        return text.lineSequence().joinToString("\n") { line ->
            if (stackFrameLineRegex.matches(line)) {
                // Keep class/method/file:line intact, only scrub literal known secrets if ever present
                var frame = serverSecretRegex.replace(line, REDACTED_TOKEN)
                for (secret in knownSecrets) {
                    val trimmed = secret.trim()
                    if (trimmed.length >= 4 && frame.contains(trimmed)) {
                        frame = frame.replace(trimmed, REDACTED_TOKEN)
                    }
                }
                frame
            } else {
                sanitizeMessage(line, knownSecrets)
            }
        }
    }

    /**
     * Formats and sanitizes a [Throwable] (including causes up to [maxCauseDepth]),
     * capping frames per cause so crash files stay compact.
     */
    fun formatSanitizedStackTrace(
        throwable: Throwable,
        maxFramesPerCause: Int = 35,
        maxCauseDepth: Int = 4,
        knownSecrets: Collection<String> = emptyList()
    ): String {
        val sb = StringBuilder()
        var current: Throwable? = throwable
        var depth = 0
        val seen = HashSet<Throwable>()

        while (current != null && depth <= maxCauseDepth && seen.add(current)) {
            if (depth > 0) sb.append("\nCaused by: ")
            sb.append(current.javaClass.name)
            val msg = current.message
            if (!msg.isNullOrBlank()) {
                sb.append(": ")
                sb.append(sanitizeMessage(msg, knownSecrets))
            }
            val frames = current.stackTrace
            val limit = minOf(frames.size, maxFramesPerCause)
            for (i in 0 until limit) {
                sb.append("\n    at ").append(frames[i].toString())
            }
            if (frames.size > limit) {
                sb.append("\n    ... ").append(frames.size - limit).append(" more")
            }
            current = current.cause
            depth++
        }
        return sb.toString()
    }
}
