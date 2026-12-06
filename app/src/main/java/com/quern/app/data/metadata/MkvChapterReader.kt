package com.quern.app.data.metadata

import com.quern.app.data.runSuspendCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class MediaChapter(
    val startMs: Long,
    val endMs: Long? = null,
    val title: String? = null
)

data class MkvChapterResult(
    val chapters: List<MediaChapter>,
    val segments: DetectedSkipSegments?
)

/**
 * Minimal EBML / Matroska chapter reader (RFC 8794 & Matroska spec) for http(s) streams.
 * - Fetches at most 2 HTTP Range requests (512 KB initial + optional 256 KB SeekHead target = 768 KB max).
 * - Bounded by a 5-second total timeout and cancelled cleanly with the caller coroutine.
 * - Any error, non-Matroska payload, or malformed EBML returns null silently without delaying playback.
 * - Caches results in session memory keyed by SHA-256 hash of the stream URL; never logs URLs.
 */
class MkvChapterReader(
    baseClient: OkHttpClient
) {
    private val httpClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    // URL SHA-256 -> result (EMPTY_SENTINEL cached for streams with no chapters so we don't re-fetch)
    private val cache = ConcurrentHashMap<String, MkvChapterResult>()

    suspend fun readChapters(
        url: String?,
        headers: Map<String, String> = emptyMap()
    ): MkvChapterResult? {
        val cleanUrl = url?.trim()?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: return null
        if (isObviouslyNonMatroskaUrl(cleanUrl)) return null

        val urlHash = sha256Hex(cleanUrl)
        cache[urlHash]?.let { cached ->
            return cached.takeUnless { it.chapters.isEmpty() }
        }

        val result = withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                runSuspendCatching {
                    fetchAndParse(cleanUrl, headers)
                }.getOrNull()
            }
        }

        if (cache.size > MAX_CACHE_ENTRIES) cache.clear()
        cache[urlHash] = result ?: EMPTY_RESULT
        return result?.takeUnless { it.chapters.isEmpty() }
    }

    private fun fetchAndParse(url: String, headers: Map<String, String>): MkvChapterResult? {
        val first = fetchRange(url, headers, startByte = 0L, maxBytes = FIRST_CHUNK_BYTES) ?: return null
        val firstBytes = first.bytes
        if (firstBytes.size < 4) return null

        val looksMatroska = hasEbmlMagic(firstBytes) ||
            first.contentType?.contains("matroska", ignoreCase = true) == true ||
            urlLooksLikeMkv(url)
        if (!looksMatroska || !hasEbmlMagic(firstBytes)) return null

        val probe = probeSegment(firstBytes) ?: return null

        val rawChapters: List<MediaChapter> = when {
            probe.inlineChapters != null -> probe.inlineChapters
            probe.chaptersAbsOffset != null -> {
                val absOffset = probe.chaptersAbsOffset
                if (absOffset < 0L) return null
                // If Chapters start lies inside the first chunk, parse from firstBytes if complete
                if (absOffset < firstBytes.size) {
                    parseChaptersElement(firstBytes, absOffset.toInt(), firstBytes.size)
                        ?: fetchChaptersAtOffset(url, headers, absOffset)
                } else {
                    fetchChaptersAtOffset(url, headers, absOffset)
                }
            }
            else -> emptyList()
        } ?: emptyList()

        if (rawChapters.isEmpty()) return null
        val normalized = normalizeChapters(rawChapters)
        val segments = classifyChaptersToSegments(normalized)
        return MkvChapterResult(chapters = normalized, segments = segments)
    }

    private fun fetchChaptersAtOffset(
        url: String,
        headers: Map<String, String>,
        absOffset: Long
    ): List<MediaChapter>? {
        val second = fetchRange(url, headers, startByte = absOffset, maxBytes = SECOND_CHUNK_BYTES)
            ?: return null
        if (second.bytes.isEmpty()) return null
        // Verify we actually received the requested offset (HTTP 206 Partial Content)
        if (!second.isPartial && absOffset > 0L) return null
        return parseChaptersElement(second.bytes, 0, second.bytes.size)
    }

    private data class RangeResponse(
        val bytes: ByteArray,
        val contentType: String?,
        val isPartial: Boolean
    )

    private fun fetchRange(
        url: String,
        headers: Map<String, String>,
        startByte: Long,
        maxBytes: Int
    ): RangeResponse? {
        val endByte = startByte + maxBytes - 1L
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Range", "bytes=$startByte-$endByte")
        for ((k, v) in headers) {
            if (!k.equals("Range", ignoreCase = true)) {
                reqBuilder.header(k, v)
            }
        }
        return httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body ?: return@use null
            val contentType = resp.header("Content-Type")
            val isPartial = resp.code == 206
            val stream = body.byteStream()
            val out = ByteArrayOutputStream(minOf(maxBytes, 65_536))
            val buf = ByteArray(16_384)
            var total = 0
            while (total < maxBytes) {
                val toRead = minOf(buf.size, maxBytes - total)
                val n = stream.read(buf, 0, toRead)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            RangeResponse(
                bytes = out.toByteArray(),
                contentType = contentType,
                isPartial = isPartial
            )
        }
    }

    companion object {
        internal const val FIRST_CHUNK_BYTES = 512 * 1024
        internal const val SECOND_CHUNK_BYTES = 256 * 1024
        private const val TOTAL_TIMEOUT_MS = 5_000L
        private const val MAX_CACHE_ENTRIES = 64

        // EBML / Matroska Element IDs (RFC 8794 & Matroska Spec)
        internal const val ID_EBML = 0x1A45DFA3
        internal const val ID_SEGMENT = 0x18538067
        internal const val ID_SEEK_HEAD = 0x114D9B74
        internal const val ID_SEEK = 0x4DBB
        internal const val ID_SEEK_ID = 0x53AB
        internal const val ID_SEEK_POSITION = 0x53AC
        internal const val ID_CHAPTERS = 0x1043A770
        internal const val ID_EDITION_ENTRY = 0x45B9
        internal const val ID_EDITION_FLAG_HIDDEN = 0x45BD
        internal const val ID_EDITION_FLAG_DEFAULT = 0x45DB
        internal const val ID_CHAPTER_ATOM = 0xB6
        internal const val ID_CHAPTER_TIME_START = 0x91
        internal const val ID_CHAPTER_TIME_END = 0x92
        internal const val ID_CHAPTER_FLAG_HIDDEN = 0x98
        internal const val ID_CHAPTER_FLAG_ENABLED = 0x4598
        internal const val ID_CHAPTER_DISPLAY = 0x80
        internal const val ID_CHAP_STRING = 0x85

        private val EMPTY_RESULT = MkvChapterResult(emptyList(), null)

        internal fun hasEbmlMagic(bytes: ByteArray): Boolean =
            bytes.size >= 4 &&
                (bytes[0].toInt() and 0xFF) == 0x1A &&
                (bytes[1].toInt() and 0xFF) == 0x45 &&
                (bytes[2].toInt() and 0xFF) == 0xDF &&
                (bytes[3].toInt() and 0xFF) == 0xA3

        internal fun urlLooksLikeMkv(url: String): Boolean {
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return path.endsWith(".mkv") || path.contains(".mkv/") || path.contains("matroska")
        }

        private fun isObviouslyNonMatroskaUrl(url: String): Boolean {
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return path.endsWith(".m3u8") || path.endsWith(".mpd") || path.endsWith(".ts")
        }

        private fun sha256Hex(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(String.format("%02x", b.toInt() and 0xFF))
            }
            return sb.toString()
        }

        /**
         * Decodes an EBML Element ID (1..4 bytes, keeping the leading VINT marker bit).
         * Returns `(elementId, nextOffset)` or `null` if truncated/invalid.
         */
        internal fun readElementId(data: ByteArray, offset: Int, limit: Int = data.size): Pair<Int, Int>? {
            if (offset < 0 || offset >= limit) return null
            val first = data[offset].toInt() and 0xFF
            if (first == 0) return null
            val len = vintLength(first)
            if (len !in 1..4 || offset + len > limit) return null
            var id = first
            for (i in 1 until len) {
                id = (id shl 8) or (data[offset + i].toInt() and 0xFF)
            }
            return id to (offset + len)
        }

        /**
         * Decodes an EBML VINT data size (1..8 bytes, stripping the leading VINT marker bit).
         * Returns `(size, nextOffset)` where `size == -1L` denotes EBML unknown size (all data bits 1),
         * or `null` if truncated/invalid.
         */
        internal fun readVintSize(data: ByteArray, offset: Int, limit: Int = data.size): Pair<Long, Int>? {
            if (offset < 0 || offset >= limit) return null
            val first = data[offset].toInt() and 0xFF
            if (first == 0) return null
            val len = vintLength(first)
            if (len !in 1..8 || offset + len > limit) return null
            val mask = (1 shl (8 - len)) - 1
            var value = (first and mask).toLong()
            for (i in 1 until len) {
                value = (value shl 8) or (data[offset + i].toLong() and 0xFFL)
            }
            val allOnes = (1L shl (7 * len)) - 1L
            return (if (value == allOnes) -1L else value) to (offset + len)
        }

        private fun vintLength(firstByte: Int): Int {
            var mask = 0x80
            var len = 1
            while (len <= 8 && (firstByte and mask) == 0) {
                mask = mask shr 1
                len++
            }
            return len
        }

        internal fun readUInt(data: ByteArray, offset: Int, length: Int): Long {
            if (length <= 0 || length > 8 || offset < 0 || offset + length > data.size) return 0L
            var value = 0L
            for (i in 0 until length) {
                value = (value shl 8) or (data[offset + i].toLong() and 0xFFL)
            }
            return value
        }

        internal data class SegmentProbe(
            val segmentDataOffset: Long,
            val chaptersAbsOffset: Long?,
            val inlineChapters: List<MediaChapter>?
        )

        /**
         * Scans the EBML header and top-level Segment children inside [bytes] for either an inline
         * `Chapters` element or a `SeekHead` entry pointing to `Chapters` (`0x1043A770`).
         */
        internal fun probeSegment(bytes: ByteArray): SegmentProbe? {
            if (!hasEbmlMagic(bytes)) return null
            var pos = 0
            val limit = bytes.size

            // 1. Read EBML header
            val (ebmlId, afterEbmlId) = readElementId(bytes, pos, limit) ?: return null
            if (ebmlId != ID_EBML) return null
            val (ebmlSize, ebmlDataStart) = readVintSize(bytes, afterEbmlId, limit) ?: return null
            if (ebmlSize < 0L) return null
            val nextTop = ebmlDataStart + ebmlSize
            if (nextTop > limit) return null
            pos = nextTop.toInt()

            // 2. Find Segment element
            var segmentDataStart = -1
            var segmentEnd = limit
            while (pos < limit) {
                val (id, afterId) = readElementId(bytes, pos, limit) ?: break
                val (size, dataStart) = readVintSize(bytes, afterId, limit) ?: break
                if (id == ID_SEGMENT) {
                    segmentDataStart = dataStart
                    segmentEnd = if (size >= 0L && dataStart + size <= limit) {
                        (dataStart + size).toInt()
                    } else {
                        limit
                    }
                    break
                }
                if (size < 0L || dataStart + size > limit) break
                pos = (dataStart + size).toInt()
            }
            if (segmentDataStart < 0) return null

            // 3. Scan top-level children inside Segment for SeekHead and/or inline Chapters
            var chaptersRelPos: Long? = null
            var inlineChapters: List<MediaChapter>? = null
            var cursor = segmentDataStart
            while (cursor < segmentEnd) {
                val (id, afterId) = readElementId(bytes, cursor, segmentEnd) ?: break
                val (size, dataStart) = readVintSize(bytes, afterId, segmentEnd) ?: break
                val childEnd = if (size >= 0L && dataStart + size <= segmentEnd) {
                    (dataStart + size).toInt()
                } else {
                    -1
                }
                when (id) {
                    ID_SEEK_HEAD -> {
                        if (childEnd > dataStart && chaptersRelPos == null) {
                            chaptersRelPos = findChaptersSeekPosition(bytes, dataStart, childEnd)
                        }
                    }
                    ID_CHAPTERS -> {
                        if (childEnd > dataStart) {
                            inlineChapters = parseChaptersPayload(bytes, dataStart, childEnd)
                            break
                        } else {
                            // Chapters starts here but is truncated in the first chunk
                            chaptersRelPos = (cursor - segmentDataStart).toLong()
                            break
                        }
                    }
                }
                if (childEnd < 0 || childEnd <= cursor) break
                cursor = childEnd
            }

            val absOffset = chaptersRelPos?.let { segmentDataStart.toLong() + it }
            return SegmentProbe(
                segmentDataOffset = segmentDataStart.toLong(),
                chaptersAbsOffset = absOffset,
                inlineChapters = inlineChapters
            )
        }

        private fun findChaptersSeekPosition(bytes: ByteArray, start: Int, end: Int): Long? {
            var pos = start
            while (pos < end) {
                val (id, afterId) = readElementId(bytes, pos, end) ?: break
                val (size, dataStart) = readVintSize(bytes, afterId, end) ?: break
                if (size < 0L || dataStart + size > end) break
                val elemEnd = (dataStart + size).toInt()
                if (id == ID_SEEK) {
                    var seekId: Int? = null
                    var seekPos: Long? = null
                    var sub = dataStart
                    while (sub < elemEnd) {
                        val (sId, afterSId) = readElementId(bytes, sub, elemEnd) ?: break
                        val (sSize, sDataStart) = readVintSize(bytes, afterSId, elemEnd) ?: break
                        if (sSize < 0L || sDataStart + sSize > elemEnd) break
                        val sEnd = (sDataStart + sSize).toInt()
                        when (sId) {
                            ID_SEEK_ID -> {
                                val len = sEnd - sDataStart
                                if (len in 1..4) {
                                    seekId = readUInt(bytes, sDataStart, len).toInt()
                                }
                            }
                            ID_SEEK_POSITION -> {
                                val len = sEnd - sDataStart
                                if (len in 1..8) {
                                    seekPos = readUInt(bytes, sDataStart, len)
                                }
                            }
                        }
                        sub = sEnd
                    }
                    if (seekId == ID_CHAPTERS && seekPos != null) {
                        return seekPos
                    }
                }
                pos = elemEnd
            }
            return null
        }

        internal fun parseChaptersElement(bytes: ByteArray, offset: Int, limit: Int): List<MediaChapter>? {
            val (id, afterId) = readElementId(bytes, offset, limit) ?: return null
            if (id != ID_CHAPTERS) return null
            val (size, dataStart) = readVintSize(bytes, afterId, limit) ?: return null
            val end = if (size >= 0L && dataStart + size <= limit) {
                (dataStart + size).toInt()
            } else {
                limit
            }
            return parseChaptersPayload(bytes, dataStart, end)
        }

        private data class ParsedEdition(
            val isDefault: Boolean,
            val isHidden: Boolean,
            val chapters: List<MediaChapter>
        )

        private fun parseChaptersPayload(bytes: ByteArray, start: Int, end: Int): List<MediaChapter>? {
            val editions = mutableListOf<ParsedEdition>()
            var pos = start
            while (pos < end) {
                val (id, afterId) = readElementId(bytes, pos, end) ?: break
                val (size, dataStart) = readVintSize(bytes, afterId, end) ?: break
                if (size < 0L || dataStart + size > end) break
                val elemEnd = (dataStart + size).toInt()
                if (id == ID_EDITION_ENTRY) {
                    editions += parseEditionEntry(bytes, dataStart, elemEnd)
                }
                pos = elemEnd
            }
            if (editions.isEmpty()) return null
            val visibleEditions = editions.filterNot { it.isHidden }.ifEmpty { editions }
            val chosen = visibleEditions.firstOrNull { it.isDefault && it.chapters.isNotEmpty() }
                ?: visibleEditions.firstOrNull { it.chapters.isNotEmpty() }
                ?: return null
            return chosen.chapters
        }

        private fun parseEditionEntry(bytes: ByteArray, start: Int, end: Int): ParsedEdition {
            var isDefault = false
            var isHidden = false
            val chapters = mutableListOf<MediaChapter>()
            var pos = start
            while (pos < end) {
                val (id, afterId) = readElementId(bytes, pos, end) ?: break
                val (size, dataStart) = readVintSize(bytes, afterId, end) ?: break
                if (size < 0L || dataStart + size > end) break
                val elemEnd = (dataStart + size).toInt()
                val len = elemEnd - dataStart
                when (id) {
                    ID_EDITION_FLAG_DEFAULT -> isDefault = readUInt(bytes, dataStart, len) != 0L
                    ID_EDITION_FLAG_HIDDEN -> isHidden = readUInt(bytes, dataStart, len) != 0L
                    ID_CHAPTER_ATOM -> parseChapterAtom(bytes, dataStart, elemEnd)?.let { chapters += it }
                }
                pos = elemEnd
            }
            return ParsedEdition(isDefault = isDefault, isHidden = isHidden, chapters = chapters)
        }

        private fun parseChapterAtom(bytes: ByteArray, start: Int, end: Int): MediaChapter? {
            var startNs: Long? = null
            var endNs: Long? = null
            var hidden = false
            var enabled = true
            var title: String? = null
            var pos = start
            while (pos < end) {
                val (id, afterId) = readElementId(bytes, pos, end) ?: break
                val (size, dataStart) = readVintSize(bytes, afterId, end) ?: break
                if (size < 0L || dataStart + size > end) break
                val elemEnd = (dataStart + size).toInt()
                val len = elemEnd - dataStart
                when (id) {
                    ID_CHAPTER_TIME_START -> startNs = readUInt(bytes, dataStart, len)
                    ID_CHAPTER_TIME_END -> endNs = readUInt(bytes, dataStart, len)
                    ID_CHAPTER_FLAG_HIDDEN -> hidden = readUInt(bytes, dataStart, len) != 0L
                    ID_CHAPTER_FLAG_ENABLED -> enabled = readUInt(bytes, dataStart, len) != 0L
                    ID_CHAPTER_DISPLAY -> {
                        if (title == null) {
                            title = parseChapterDisplay(bytes, dataStart, elemEnd)
                        }
                    }
                }
                pos = elemEnd
            }
            if (hidden || !enabled) return null
            val validStartNs = startNs ?: return null
            val startMs = validStartNs / 1_000_000L
            val endMs = endNs?.let { it / 1_000_000L }?.takeIf { it > startMs }
            return MediaChapter(startMs = startMs, endMs = endMs, title = title)
        }

        private fun parseChapterDisplay(bytes: ByteArray, start: Int, end: Int): String? {
            var pos = start
            while (pos < end) {
                val (id, afterId) = readElementId(bytes, pos, end) ?: break
                val (size, dataStart) = readVintSize(bytes, afterId, end) ?: break
                if (size < 0L || dataStart + size > end) break
                val elemEnd = (dataStart + size).toInt()
                if (id == ID_CHAP_STRING) {
                    val str = String(bytes, dataStart, elemEnd - dataStart, Charsets.UTF_8)
                        .trimEnd('\u0000')
                        .trim()
                    if (str.isNotEmpty()) return str
                }
                pos = elemEnd
            }
            return null
        }

        /**
         * Sorts chapters by start timestamp and fills missing `endMs` with the next chapter's `startMs`.
         */
        internal fun normalizeChapters(chapters: List<MediaChapter>): List<MediaChapter> {
            val sorted = chapters.filter { it.startMs >= 0L }.sortedBy { it.startMs }
            return sorted.mapIndexed { idx, ch ->
                val filledEnd = ch.endMs?.takeIf { it > ch.startMs }
                    ?: sorted.getOrNull(idx + 1)?.startMs?.takeIf { it > ch.startMs }
                ch.copy(endMs = filledEnd)
            }
        }

        internal fun classifyChaptersToSegments(chapters: List<MediaChapter>): DetectedSkipSegments? {
            var recapStart: Long? = null
            var recapEnd: Long? = null
            var introStart: Long? = null
            var introEnd: Long? = null
            var outroStart: Long? = null
            var outroEnd: Long? = null

            for (ch in chapters) {
                when (IntroDbClient.classifyChapterTitle(ch.title)) {
                    ChapterSegmentKind.RECAP -> {
                        if (recapStart == null && ch.endMs != null && ch.endMs > ch.startMs) {
                            recapStart = ch.startMs
                            recapEnd = ch.endMs
                        }
                    }
                    ChapterSegmentKind.INTRO -> {
                        if (introStart == null && ch.endMs != null && ch.endMs > ch.startMs) {
                            introStart = ch.startMs
                            introEnd = ch.endMs
                        }
                    }
                    ChapterSegmentKind.OUTRO -> {
                        if (outroStart == null && (ch.endMs == null || ch.endMs > ch.startMs)) {
                            outroStart = ch.startMs
                            outroEnd = ch.endMs
                        }
                    }
                    null -> Unit
                }
            }
            return DetectedSkipSegments(
                recapStartMs = recapStart,
                recapEndMs = recapEnd,
                introStartMs = introStart,
                introEndMs = introEnd,
                outroStartMs = outroStart,
                outroEndMs = outroEnd
            ).takeUnless { it.isEmpty }
        }
    }
}
