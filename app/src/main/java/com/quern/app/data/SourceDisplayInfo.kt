package com.quern.app.data

import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import java.util.Locale

enum class SourceSecondaryChip {
    NONE,
    MAY_NOT_PLAY,
    FILTERED_OUT,
    SAME_AS_LAST_EPISODE,
    RECOMMENDED,
    RESOLVE_VIA_DEBRID
}

data class SourceDisplayInfo(
    val resolution: String?,
    val line1Meta: List<String>,
    val sourceType: String?,
    val codec: String?,
    val languages: List<String>,
    val overflowLanguageCount: Int,
    val providerName: String?,
    val fileName: String?,
    val fallbackTitle: String,
    val fallbackLine: String?,
    val useFallback: Boolean
) {
    /** Formatted language summary: up to 3 explicit languages, then `+N`. */
    val languageTokens: List<String>
        get() = if (overflowLanguageCount > 0) languages + "+$overflowLanguageCount" else languages
}

/**
 * Pure parser for the compact 3-line [StreamSource] row layout.
 * Shows only attributes the source explicitly states; falls back to the title plus one
 * original line when the source is suspect or carries no structured metadata.
 */
object SourceDisplayParser {
    private val remuxPattern = Regex("""\bremux\b""", RegexOption.IGNORE_CASE)
    private val bluRayPattern = Regex("""\b(?:blu[\s._-]?ray|bdrip|brrip)\b""", RegexOption.IGNORE_CASE)
    private val webDlPattern = Regex("""\bweb[\s._-]?dl\b""", RegexOption.IGNORE_CASE)
    private val webRipPattern = Regex("""\bweb[\s._-]?rip\b""", RegexOption.IGNORE_CASE)
    private val hdtvPattern = Regex("""\bhdtv\b""", RegexOption.IGNORE_CASE)
    private val camPattern = Regex("""\b(?:hdcam|cam|hdts)\b""", RegexOption.IGNORE_CASE)

    // A dot may precede the layout (DDP.5.1), but a size or bitrate ("5.1 GB") is not a layout.
    private fun channelPattern(layout: String) = Regex(
        """(?<![\dv])$layout(?!\d|\s*(?:[kmgt]i?b|[km]bps|[km]b/s)\b)""",
        RegexOption.IGNORE_CASE
    )

    private val channels71Pattern = channelPattern("""7\.1""")
    private val channels51Pattern = channelPattern("""5\.1""")
    private val channels20Pattern = channelPattern("""2\.0""")
    private val atmosPattern = Regex("""\batmos\b""", RegexOption.IGNORE_CASE)
    private val trueHdPattern = Regex("""\btruehd\b""", RegexOption.IGNORE_CASE)
    private val dtsHdPattern = Regex("""\bdts[\s._-]*(?:hd|ma|x)\b""", RegexOption.IGNORE_CASE)
    private val dtsPattern = Regex("""\bdts\b""", RegexOption.IGNORE_CASE)
    private val eac3Pattern = Regex("""(?<![A-Za-z0-9])(?:dd\+|ddp|e-?ac-?3)(?=[.\s_-]?(?:[257]\.[01])?(?:[^A-Za-z]|$))""", RegexOption.IGNORE_CASE)
    private val ac3Pattern = Regex("""(?<![A-Za-z0-9])(?:ac-?3|dd)(?=[.\s_-]?(?:[257]\.[01])?(?:[^A-Za-z]|$))""", RegexOption.IGNORE_CASE)
    private val aacPattern = Regex("""(?<![A-Za-z0-9])aac(?=[.\s_-]?(?:[257]\.[01])?(?:[^A-Za-z]|$))""", RegexOption.IGNORE_CASE)
    private val flacPattern = Regex("""\bflac\b""", RegexOption.IGNORE_CASE)
    private val opusPattern = Regex("""\bopus\b""", RegexOption.IGNORE_CASE)

    private val flagLanguages: List<Pair<String, String>> = listOf(
        "🇬🇧" to "EN", "🇺🇸" to "EN", "🇨🇦" to "EN", "🇦🇺" to "EN",
        "🇸🇦" to "AR", "🇪🇬" to "AR", "🇮🇶" to "AR", "🇦🇪" to "AR", "🇲🇦" to "AR", "🇯🇴" to "AR",
        "🇪🇸" to "ES", "🇲🇽" to "ES",
        "🇫🇷" to "FR",
        "🇩🇪" to "DE",
        "🇮🇹" to "IT",
        "🇵🇹" to "PT", "🇧🇷" to "PT",
        "🇷🇺" to "RU",
        "🇹🇷" to "TR",
        "🇯🇵" to "JA",
        "🇰🇷" to "KO",
        "🇨🇳" to "ZH", "🇹🇼" to "ZH", "🇭🇰" to "ZH",
        "🇮🇳" to "HI",
        "🇮🇷" to "FA",
        "🇳🇱" to "NL",
        "🇵🇱" to "PL",
        "🇸🇪" to "SV",
        "🇬🇷" to "EL",
        "🇮🇱" to "HE",
        "🇹🇭" to "TH",
        "🇻🇳" to "VI",
        "🇮🇩" to "ID",
        "🇺🇦" to "UK",
        "🇨🇿" to "CS",
        "🇷🇴" to "RO",
        "🇭🇺" to "HU",
        "🇫🇮" to "FI",
        "🇩🇰" to "DA",
        "🇳🇴" to "NO"
    )

    private val namedLanguages: List<Pair<Regex, String>> = listOf(
        Regex("""\benglish\b""", RegexOption.IGNORE_CASE) to "EN",
        Regex("""\barabic\b|العربية|عربي""", RegexOption.IGNORE_CASE) to "AR",
        Regex("""\bspanish\b|\bespañol\b|\bcastellano\b|\blatino\b""", RegexOption.IGNORE_CASE) to "ES",
        Regex("""\bfrench\b|\bfrançais\b|\btruefrench\b|\bvff\b|\bvfq\b""", RegexOption.IGNORE_CASE) to "FR",
        Regex("""\bgerman\b|\bdeutsch\b""", RegexOption.IGNORE_CASE) to "DE",
        Regex("""\bitalian\b|\bitaliano\b""", RegexOption.IGNORE_CASE) to "IT",
        Regex("""\bportuguese\b|\bportuguês\b""", RegexOption.IGNORE_CASE) to "PT",
        Regex("""\brussian\b|русский""", RegexOption.IGNORE_CASE) to "RU",
        Regex("""\bturkish\b|\btürkçe\b""", RegexOption.IGNORE_CASE) to "TR",
        Regex("""\bjapanese\b|日本語""", RegexOption.IGNORE_CASE) to "JA",
        Regex("""\bkorean\b|한국어""", RegexOption.IGNORE_CASE) to "KO",
        Regex("""\bchinese\b|\bmandarin\b|中文""", RegexOption.IGNORE_CASE) to "ZH",
        Regex("""\bhindi\b|हिन्दी""", RegexOption.IGNORE_CASE) to "HI",
        Regex("""\bpersian\b|\bfarsi\b|فارسی""", RegexOption.IGNORE_CASE) to "FA",
        Regex("""\bdutch\b|\bnederlands\b""", RegexOption.IGNORE_CASE) to "NL",
        Regex("""\bpolish\b|\bpolski\b""", RegexOption.IGNORE_CASE) to "PL",
        Regex("""\bswedish\b|\bsvenska\b""", RegexOption.IGNORE_CASE) to "SV",
        Regex("""\bgreek\b|ελληνικά""", RegexOption.IGNORE_CASE) to "EL",
        Regex("""\bhebrew\b|עברית""", RegexOption.IGNORE_CASE) to "HE",
        Regex("""\bthai\b|ไทย""", RegexOption.IGNORE_CASE) to "TH",
        Regex("""\bvietnamese\b""", RegexOption.IGNORE_CASE) to "VI",
        Regex("""\bindonesian\b""", RegexOption.IGNORE_CASE) to "ID",
        Regex("""\bukrainian\b|українська""", RegexOption.IGNORE_CASE) to "UK",
        Regex("""\bczech\b|\bčeština\b""", RegexOption.IGNORE_CASE) to "CS",
        Regex("""\bromanian\b|\bromână\b""", RegexOption.IGNORE_CASE) to "RO",
        Regex("""\bhungarian\b|\bmagyar\b""", RegexOption.IGNORE_CASE) to "HU",
        Regex("""\bfinnish\b|\bsuomi\b""", RegexOption.IGNORE_CASE) to "FI",
        Regex("""\bdanish\b|\bdansk\b""", RegexOption.IGNORE_CASE) to "DA",
        Regex("""\bnorwegian\b|\bnorsk\b""", RegexOption.IGNORE_CASE) to "NO",
        Regex("""\bdual[\s._-]?audio\b""", RegexOption.IGNORE_CASE) to "Dual",
        Regex("""\bmulti\b""", RegexOption.IGNORE_CASE) to "Multi"
    )

    private val isoCodeToLabel: Map<String, String> = mapOf(
        "en" to "EN", "eng" to "EN",
        "ar" to "AR", "ara" to "AR",
        "es" to "ES", "spa" to "ES",
        "fr" to "FR", "fra" to "FR", "fre" to "FR",
        "de" to "DE", "deu" to "DE", "ger" to "DE",
        "it" to "IT", "ita" to "IT",
        "pt" to "PT", "por" to "PT", "pt-br" to "PT",
        "ru" to "RU", "rus" to "RU",
        "tr" to "TR", "tur" to "TR",
        "ja" to "JA", "jpn" to "JA",
        "ko" to "KO", "kor" to "KO",
        "zh" to "ZH", "zho" to "ZH", "chi" to "ZH",
        "hi" to "HI", "hin" to "HI",
        "fa" to "FA", "fas" to "FA", "per" to "FA",
        "nl" to "NL", "nld" to "NL", "dut" to "NL",
        "pl" to "PL", "pol" to "PL",
        "sv" to "SV", "swe" to "SV",
        "el" to "EL", "ell" to "EL", "gre" to "EL",
        "he" to "HE", "heb" to "HE",
        "th" to "TH", "tha" to "TH",
        "vi" to "VI", "vie" to "VI",
        "id" to "ID", "ind" to "ID",
        "uk" to "UK", "ukr" to "UK",
        "cs" to "CS", "ces" to "CS", "cze" to "CS",
        "ro" to "RO", "ron" to "RO", "rum" to "RO",
        "hu" to "HU", "hun" to "HU",
        "fi" to "FI", "fin" to "FI",
        "da" to "DA", "dan" to "DA",
        "no" to "NO", "nor" to "NO"
    )

    // Match 3-letter ISO codes inside standard delimiters/dots/brackets (e.g. .ENG., [ARA], (SPA)).
    private val iso3TokenPattern = Regex(
        """(?<![A-Za-z0-9])(eng|ara|spa|fra|fre|deu|ger|ita|por|rus|tur|jpn|kor|zho|chi|hin|fas|per|nld|dut|pol|swe|ell|gre|heb|tha|vie|ind|ukr|ces|cze|ron|rum|hun|fin|dan|nor)(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE
    )
    // Match 2-letter codes only when explicitly bracketed (e.g. [EN], (AR)) or after audio/sub labels.
    private val bracketedIso2Pattern = Regex(
        """[\[(]\s*(en|ar|es|fr|de|it|pt|ru|tr|ja|ko|zh|hi|fa|nl|pl|sv|el|he|th|vi|id|uk|cs|ro|hu|fi|da|no)(?:\s*[/,|]\s*(en|ar|es|fr|de|it|pt|ru|tr|ja|ko|zh|hi|fa|nl|pl|sv|el|he|th|vi|id|uk|cs|ro|hu|fi|da|no))*\s*[\])]""",
        RegexOption.IGNORE_CASE
    )
    private val labeledLangLinePattern = Regex(
        """(?:^|[\s|•·])(?:audio|lang(?:uage)?s?|sub(?:title)?s?)\s*[:=]\s*([^\n|•]+)""",
        RegexOption.IGNORE_CASE
    )
    private val isoTokenSplitPattern = Regex("""[\s,/|;+]+""")

    private val whitespaceCollapse = Regex("""\s+""")

    // In a release name, everything before the year or episode tag is the title.
    private val videoExtensionPattern = Regex("""\.(?:mkv|mp4|avi|m4v|mov|ts|webm)\s*$""", RegexOption.IGNORE_CASE)
    private val titleEndPattern = Regex(
        """(?<![A-Za-z0-9])(?:(?:19|20)\d{2}|s\d{1,2}(?:e\d{1,3})?)(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    fun parse(source: StreamSource, isSuspect: Boolean = false): SourceDisplayInfo {
        val combined = buildString {
            append(source.qualityBadges.joinToString(" "))
            append(' ')
            append(source.title)
            if (!source.subtitle.isNullOrBlank()) {
                append(' ')
                append(source.subtitle)
            }
            if (!source.fileName.isNullOrBlank()) {
                append(' ')
                append(source.fileName)
            }
        }
        val badges = HonestSourceInfo.extractBadges(source)
        val audio = extractAudioWithChannels(combined)
        val line1Meta = listOfNotNull(badges.hdr, audio, badges.sizeLabel)

        val sourceType = extractSourceType(combined)
        val allLanguages = extractExplicitLanguages(source, languageText(source))
        val shownLanguages = allLanguages.take(3)
        val overflow = (allLanguages.size - shownLanguages.size).coerceAtLeast(0)

        val providerName = source.providerName.trim().takeIf { it.isNotEmpty() }
        val fileName = SeriesSourceMatcher.displayFileName(source)

        val hasStructuredInfo = badges.resolution != null ||
            line1Meta.isNotEmpty() ||
            sourceType != null ||
            badges.codec != null ||
            allLanguages.isNotEmpty()

        val fallbackLine = source.subtitle
            ?.replace('\n', ' ')
            ?.replace(whitespaceCollapse, " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        return SourceDisplayInfo(
            resolution = badges.resolution,
            line1Meta = line1Meta,
            sourceType = sourceType,
            codec = badges.codec,
            languages = shownLanguages,
            overflowLanguageCount = overflow,
            providerName = providerName,
            fileName = fileName,
            fallbackTitle = source.title.trim(),
            fallbackLine = fallbackLine,
            useFallback = isSuspect || !hasStructuredInfo
        )
    }

    /**
     * Picks at most one secondary chip by priority. Ready (`Cached`) and plugin markers are
     * displayed independently.
     */
    fun pickSecondaryChip(
        isSuspect: Boolean,
        matchesDeviceFilter: Boolean,
        isSameAsLastEpisode: Boolean,
        isRecommended: Boolean,
        needsDebridResolution: Boolean
    ): SourceSecondaryChip = when {
        isSuspect -> SourceSecondaryChip.MAY_NOT_PLAY
        !matchesDeviceFilter -> SourceSecondaryChip.FILTERED_OUT
        isSameAsLastEpisode -> SourceSecondaryChip.SAME_AS_LAST_EPISODE
        isRecommended -> SourceSecondaryChip.RECOMMENDED
        needsDebridResolution -> SourceSecondaryChip.RESOLVE_VIA_DEBRID
        else -> SourceSecondaryChip.NONE
    }

    fun showReadyChip(source: StreamSource, isSuspect: Boolean): Boolean =
        !isSuspect && HonestSourceInfo.isReady(source)

    fun showPluginChip(source: StreamSource): Boolean =
        source.origin == SourceOrigin.PLUGIN

    internal fun extractSourceType(text: String): String? = when {
        remuxPattern.containsMatchIn(text) -> "REMUX"
        bluRayPattern.containsMatchIn(text) -> "BluRay"
        webDlPattern.containsMatchIn(text) -> "WEB-DL"
        webRipPattern.containsMatchIn(text) -> "WEBRip"
        hdtvPattern.containsMatchIn(text) -> "HDTV"
        camPattern.containsMatchIn(text) -> "CAM"
        else -> null
    }

    internal fun extractAudioWithChannels(text: String): String? {
        val channels = when {
            channels71Pattern.containsMatchIn(text) -> "7.1"
            channels51Pattern.containsMatchIn(text) -> "5.1"
            channels20Pattern.containsMatchIn(text) -> "2.0"
            else -> null
        }
        val format = when {
            atmosPattern.containsMatchIn(text) -> "Atmos"
            trueHdPattern.containsMatchIn(text) -> "TrueHD"
            dtsHdPattern.containsMatchIn(text) -> "DTS-HD"
            dtsPattern.containsMatchIn(text) -> "DTS"
            eac3Pattern.containsMatchIn(text) -> "DD+"
            ac3Pattern.containsMatchIn(text) -> "DD"
            flacPattern.containsMatchIn(text) -> "FLAC"
            opusPattern.containsMatchIn(text) -> "Opus"
            aacPattern.containsMatchIn(text) -> "AAC"
            else -> null
        }
        return when {
            format != null && channels != null -> "$format $channels"
            format != null -> format
            channels != null -> channels
            else -> null
        }
    }

    /** The source's text without the title part of release names, so title words aren't languages. */
    private fun languageText(source: StreamSource): String {
        val lines = listOfNotNull(source.title, source.subtitle, source.fileName).flatMap { it.lines() }
        return (source.qualityBadges + lines.map(::withoutReleaseTitle)).joinToString(" ")
    }

    private fun withoutReleaseTitle(line: String): String {
        fun cut(name: String) = titleEndPattern.find(name)?.let { name.substring(it.range.first) } ?: name
        return if (videoExtensionPattern.containsMatchIn(line)) {
            cut(line)
        } else {
            line.split(' ').joinToString(" ") { token -> if (token.count { it == '.' } >= 3) cut(token) else token }
        }
    }

    internal fun extractExplicitLanguages(source: StreamSource, combined: String): List<String> {
        val found = LinkedHashSet<String>()

        // 1. Flag emojis.
        for ((flag, code) in flagLanguages) {
            if (combined.contains(flag)) found.add(code)
        }

        // 2. Explicit language words.
        for ((pattern, code) in namedLanguages) {
            if (pattern.containsMatchIn(combined)) found.add(code)
        }

        // 3. Explicit audio:/lang:/sub: lines.
        for (match in labeledLangLinePattern.findAll(combined)) {
            val parts = match.groupValues[1].trim().split(isoTokenSplitPattern)
            for (part in parts) {
                val key = part.trim('.', '-', ':', '[', ']', '(', ')').lowercase(Locale.ROOT)
                isoCodeToLabel[key]?.let(found::add)
            }
        }

        // 4. Bracketed 2-letter codes like [EN] or (AR/EN).
        for (match in bracketedIso2Pattern.findAll(combined)) {
            val inner = match.value.trim('[', ']', '(', ')')
            for (part in inner.split(isoTokenSplitPattern)) {
                val key = part.trim().lowercase(Locale.ROOT)
                isoCodeToLabel[key]?.let(found::add)
            }
        }

        // 5. Standalone 3-letter ISO codes.
        for (match in iso3TokenPattern.findAll(combined)) {
            val token = match.groupValues[1]
            // A capitalised word is a name ("Dan", "Chi"), not a language tag.
            if (token[0].isUpperCase() && token.drop(1).all { it.isLowerCase() }) continue
            val key = token.lowercase(Locale.ROOT)
            isoCodeToLabel[key]?.let(found::add)
        }

        // 6. Embedded subtitle track languages explicitly attached by the addon.
        for (sub in source.subtitles) {
            val raw = sub.language.trim().lowercase(Locale.ROOT)
            val label = isoCodeToLabel[raw] ?: isoCodeToLabel[raw.substringBefore('-')]
            if (label != null) found.add(label)
        }

        return found.toList()
    }
}
