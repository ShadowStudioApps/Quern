package com.quern.app.data.metadata

import com.quern.app.domain.model.MediaType
import com.quern.app.player.SkipSegmentPolicy
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList

class AutoSkipDetectionTest {

    // -------------------------------------------------------------------------
    // Minimal EBML binary builder for synthetic MKV test fixtures
    // -------------------------------------------------------------------------
    private fun encodeId(id: Int): ByteArray = when {
        id <= 0xFF -> byteArrayOf(id.toByte())
        id <= 0xFFFF -> byteArrayOf((id shr 8).toByte(), id.toByte())
        id <= 0xFFFFFF -> byteArrayOf((id shr 16).toByte(), (id shr 8).toByte(), id.toByte())
        else -> byteArrayOf((id shr 24).toByte(), (id shr 16).toByte(), (id shr 8).toByte(), id.toByte())
    }

    private fun encodeVintSize(size: Long): ByteArray = when {
        size < 0x7FL -> byteArrayOf((0x80 or size.toInt()).toByte())
        size < 0x3FFFL -> byteArrayOf(
            (0x40 or (size shr 8).toInt()).toByte(),
            (size and 0xFF).toByte()
        )
        size < 0x1FFFFFL -> byteArrayOf(
            (0x20 or (size shr 16).toInt()).toByte(),
            ((size shr 8) and 0xFF).toByte(),
            (size and 0xFF).toByte()
        )
        else -> byteArrayOf(
            (0x10 or (size shr 24).toInt()).toByte(),
            ((size shr 16) and 0xFF).toByte(),
            ((size shr 8) and 0xFF).toByte(),
            (size and 0xFF).toByte()
        )
    }

    private fun encodeUIntBytes(value: Long): ByteArray {
        if (value == 0L) return byteArrayOf(0)
        val tmp = ByteArray(8)
        var v = value
        var len = 0
        while (v > 0L) {
            tmp[7 - len] = (v and 0xFFL).toByte()
            v = v ushr 8
            len++
        }
        return tmp.copyOfRange(8 - len, 8)
    }

    private fun ebmlElement(id: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(encodeId(id))
        out.write(encodeVintSize(payload.size.toLong()))
        out.write(payload)
        return out.toByteArray()
    }

    private fun ebmlUInt(id: Int, value: Long): ByteArray = ebmlElement(id, encodeUIntBytes(value))

    private fun ebmlString(id: Int, value: String): ByteArray = ebmlElement(id, value.toByteArray(Charsets.UTF_8))

    private fun buildChapterAtom(
        startMs: Long,
        endMs: Long? = null,
        title: String? = null,
        hidden: Boolean = false,
        enabled: Boolean = true
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(ebmlUInt(MkvChapterReader.ID_CHAPTER_TIME_START, startMs * 1_000_000L))
        if (endMs != null) {
            out.write(ebmlUInt(MkvChapterReader.ID_CHAPTER_TIME_END, endMs * 1_000_000L))
        }
        if (hidden) {
            out.write(ebmlUInt(MkvChapterReader.ID_CHAPTER_FLAG_HIDDEN, 1L))
        }
        if (!enabled) {
            out.write(ebmlUInt(MkvChapterReader.ID_CHAPTER_FLAG_ENABLED, 0L))
        }
        if (title != null) {
            val disp = ebmlString(MkvChapterReader.ID_CHAP_STRING, title)
            out.write(ebmlElement(MkvChapterReader.ID_CHAPTER_DISPLAY, disp))
        }
        return ebmlElement(MkvChapterReader.ID_CHAPTER_ATOM, out.toByteArray())
    }

    private fun buildChaptersElement(vararg atoms: ByteArray, isDefault: Boolean = true): ByteArray {
        val editionPayload = ByteArrayOutputStream()
        if (isDefault) {
            editionPayload.write(ebmlUInt(MkvChapterReader.ID_EDITION_FLAG_DEFAULT, 1L))
        }
        for (a in atoms) editionPayload.write(a)
        val edition = ebmlElement(MkvChapterReader.ID_EDITION_ENTRY, editionPayload.toByteArray())
        return ebmlElement(MkvChapterReader.ID_CHAPTERS, edition)
    }

    private fun buildSeekHeadToChapters(chaptersRelPos: Long): ByteArray {
        val seekPayload = ByteArrayOutputStream()
        seekPayload.write(ebmlElement(MkvChapterReader.ID_SEEK_ID, encodeId(MkvChapterReader.ID_CHAPTERS)))
        seekPayload.write(ebmlUInt(MkvChapterReader.ID_SEEK_POSITION, chaptersRelPos))
        val seek = ebmlElement(MkvChapterReader.ID_SEEK, seekPayload.toByteArray())
        return ebmlElement(MkvChapterReader.ID_SEEK_HEAD, seek)
    }

    private fun buildSyntheticMkv(chaptersRelOffset: Long, chaptersElem: ByteArray): Pair<ByteArray, Long> {
        val ebmlHeader = ebmlElement(MkvChapterReader.ID_EBML, byteArrayOf(0x42, 0x86.toByte(), 0x81.toByte(), 0x01))
        val seekHead = buildSeekHeadToChapters(chaptersRelOffset)

        val segPayload = ByteArrayOutputStream()
        segPayload.write(seekHead)
        val padSize = (chaptersRelOffset - seekHead.size).toInt().coerceAtLeast(0)
        if (padSize > 0 && padSize <= 4096) {
            // Inline padding inside first chunk
            segPayload.write(ByteArray(padSize))
            segPayload.write(chaptersElem)
        }
        val segmentHeader = ByteArrayOutputStream().apply {
            write(encodeId(MkvChapterReader.ID_SEGMENT))
            // Unknown-size Segment VINT (8 bytes: 01 FF FF FF FF FF FF FF)
            write(byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        }.toByteArray()

        val segmentDataOffset = ebmlHeader.size.toLong() + segmentHeader.size.toLong()
        val firstBytes = ByteArrayOutputStream().apply {
            write(ebmlHeader)
            write(segmentHeader)
            write(segPayload.toByteArray())
        }.toByteArray()
        return firstBytes to (segmentDataOffset + chaptersRelOffset)
    }

    // -------------------------------------------------------------------------
    // 1. EBML VINT decode
    // -------------------------------------------------------------------------
    @Test
    fun ebmlVintDecodeHandlesIdsSizesAndUnknownSize() {
        // 1-byte ID (0xB6 = ChapterAtom)
        val id1 = MkvChapterReader.readElementId(byteArrayOf(0xB6.toByte()), 0)
        assertEquals(0xB6 to 1, id1)

        // 4-byte ID (0x1043A770 = Chapters)
        val id4 = MkvChapterReader.readElementId(byteArrayOf(0x10, 0x43, 0xA7.toByte(), 0x70), 0)
        assertEquals(MkvChapterReader.ID_CHAPTERS to 4, id4)

        // 1-byte size: 0x85 -> 5
        assertEquals(5L to 1, MkvChapterReader.readVintSize(byteArrayOf(0x85.toByte()), 0))

        // 2-byte size: 0x41 0x00 -> 256
        assertEquals(256L to 2, MkvChapterReader.readVintSize(byteArrayOf(0x41, 0x00), 0))

        // Unknown size (0xFF -> -1L; 8-byte 0x01FFFFFFFFFFFFFF -> -1L)
        assertEquals(-1L to 1, MkvChapterReader.readVintSize(byteArrayOf(0xFF.toByte()), 0))
        assertEquals(
            -1L to 8,
            MkvChapterReader.readVintSize(
                byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()),
                0
            )
        )

        // Zero leading byte / truncated -> null
        assertNull(MkvChapterReader.readElementId(byteArrayOf(0x00), 0))
        assertNull(MkvChapterReader.readVintSize(byteArrayOf(0x40), 0))
    }

    // -------------------------------------------------------------------------
    // 2. MKV SeekHead + Chapters in range (1 req) & out of range (2 reqs)
    // -------------------------------------------------------------------------
    @Test
    fun mkvReaderParsesInRangeAndOutOfRangeChaptersSkipsHiddenDisabledAndFillsMissingEnds() = runBlocking {
        val chaptersElem = buildChaptersElement(
            buildChapterAtom(startMs = 0L, endMs = null, title = "Recap"),
            buildChapterAtom(startMs = 30_000L, endMs = null, title = "Opening"),
            buildChapterAtom(startMs = 60_000L, endMs = 70_000L, title = "Hidden Chapter", hidden = true),
            buildChapterAtom(startMs = 75_000L, endMs = 80_000L, title = "Disabled Chapter", enabled = false),
            buildChapterAtom(startMs = 120_000L, endMs = null, title = "The Great Escape"),
            buildChapterAtom(startMs = 2_300_000L, endMs = null, title = "Credits")
        )

        // A) Chapters IN first 512 KB range -> only 1 HTTP request
        val (inRangeBytes, _) = buildSyntheticMkv(chaptersRelOffset = 64L, chaptersElem = chaptersElem)
        val inRangeReqs = CopyOnWriteArrayList<String>()
        val inRangeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                inRangeReqs += chain.request().header("Range").orEmpty()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Type", "video/x-matroska")
                    .body(inRangeBytes.toResponseBody("video/x-matroska".toMediaType()))
                    .build()
            }
            .build()

        val inRangeResult = MkvChapterReader(inRangeClient).readChapters("https://example.invalid/ep1.mkv")
        assertNotNull(inRangeResult)
        assertEquals(1, inRangeReqs.size)
        // Hidden & disabled atoms skipped -> 4 visible chapters
        assertEquals(4, inRangeResult!!.chapters.size)
        // Missing ends filled from next chapter start
        assertEquals(30_000L, inRangeResult.chapters[0].endMs)
        assertEquals(120_000L, inRangeResult.chapters[1].endMs)
        assertEquals(2_300_000L, inRangeResult.chapters[2].endMs)
        assertNull(inRangeResult.chapters[3].endMs)
        // Classified segments
        assertEquals(0L, inRangeResult.segments?.recapStartMs)
        assertEquals(30_000L, inRangeResult.segments?.recapEndMs)
        assertEquals(30_000L, inRangeResult.segments?.introStartMs)
        assertEquals(120_000L, inRangeResult.segments?.introEndMs)
        assertEquals(2_300_000L, inRangeResult.segments?.outroStartMs)

        // B) Chapters OUT of first 512 KB range (e.g. at offset 10_000_000) -> 2 HTTP requests
        val (outOfRangeFirstBytes, expectedChaptersAbsOffset) = buildSyntheticMkv(
            chaptersRelOffset = 10_000_000L,
            chaptersElem = chaptersElem
        )
        val outOfRangeReqs = CopyOnWriteArrayList<String>()
        val outOfRangeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val range = chain.request().header("Range").orEmpty()
                outOfRangeReqs += range
                val bodyBytes = if (range.startsWith("bytes=0-")) {
                    outOfRangeFirstBytes
                } else {
                    assertTrue("Expected second range at $expectedChaptersAbsOffset, got $range", range.startsWith("bytes=$expectedChaptersAbsOffset-"))
                    chaptersElem
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Type", "video/x-matroska")
                    .body(bodyBytes.toResponseBody("video/x-matroska".toMediaType()))
                    .build()
            }
            .build()

        val outOfRangeResult = MkvChapterReader(outOfRangeClient).readChapters("https://example.invalid/ep2.mkv")
        assertNotNull(outOfRangeResult)
        assertEquals(2, outOfRangeReqs.size)
        assertEquals(4, outOfRangeResult!!.chapters.size)
        assertEquals(30_000L, outOfRangeResult.segments?.introStartMs)
        assertEquals(120_000L, outOfRangeResult.segments?.introEndMs)

        // C) Garbage payload -> null silently
        val garbageClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x55, 0xAA.toByte()).toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()
        assertNull(MkvChapterReader(garbageClient).readChapters("https://example.invalid/garbage.mkv"))
    }

    // -------------------------------------------------------------------------
    // 3. Chapter title classification (English + Arabic)
    // -------------------------------------------------------------------------
    @Test
    fun chapterTitleClassificationSupportsEnglishAndArabicTokens() {
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("Opening"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("OP"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("OP 1"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("Intro"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("مقدمة"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("المقدمة"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("تتر البداية"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("تتر"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("شارة البداية"))

        assertEquals(ChapterSegmentKind.RECAP, IntroDbClient.classifyChapterTitle("Recap"))
        assertEquals(ChapterSegmentKind.RECAP, IntroDbClient.classifyChapterTitle("Previously On"))
        assertEquals(ChapterSegmentKind.RECAP, IntroDbClient.classifyChapterTitle("ملخص"))
        assertEquals(ChapterSegmentKind.RECAP, IntroDbClient.classifyChapterTitle("الملخص"))

        assertEquals(ChapterSegmentKind.OUTRO, IntroDbClient.classifyChapterTitle("Ending"))
        assertEquals(ChapterSegmentKind.OUTRO, IntroDbClient.classifyChapterTitle("ED"))
        assertEquals(ChapterSegmentKind.OUTRO, IntroDbClient.classifyChapterTitle("Credits"))
        assertEquals(ChapterSegmentKind.OUTRO, IntroDbClient.classifyChapterTitle("Outro"))
        assertEquals(ChapterSegmentKind.OUTRO, IntroDbClient.classifyChapterTitle("Preview"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("شارة"))
        assertEquals(ChapterSegmentKind.OUTRO, IntroDbClient.classifyChapterTitle("شارة النهاية"))
        assertEquals(ChapterSegmentKind.OUTRO, IntroDbClient.classifyChapterTitle("تتر النهاية"))

        // Non-matching words (must NOT false-positive on "Stop" or "Red")
        assertNull(IntroDbClient.classifyChapterTitle("Stop the Train"))
        assertNull(IntroDbClient.classifyChapterTitle("Red Sky"))
        assertNull(IntroDbClient.classifyChapterTitle("Chapter 01"))
    }

    // -------------------------------------------------------------------------
    // 4. IntroDB no_intro / no_outro suppresses skip and fallback
    // -------------------------------------------------------------------------
    @Test
    fun introDbNoFlagsSuppressSkipAndFallback() {
        val parsed = IntroDbClient.parseIntroDbSegments(
            """{"no_intro":true,"no_outro":true,"intro":{"start_sec":10,"end_sec":90},"outro":{"start_sec":2200,"end_sec":2400}}"""
        )
        assertNotNull(parsed)
        assertTrue(parsed!!.noIntro)
        assertTrue(parsed.noOutro)
        assertNull(parsed.introStartMs)
        assertNull(parsed.outroStartMs)

        val resolved = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = parsed,
            mediaType = MediaType.SERIES,
            durationMs = 2_400_000L,
            hasNextEpisode = true
        )
        assertNull(resolved.introStartMs)
        assertNull(resolved.outroStartMs)
        assertEquals(emptyList<Float>(), SkipSegmentPolicy.computeSegmentMarkerFractions(2_400_000L, resolved))
    }

    // -------------------------------------------------------------------------
    // 5. Sibling borrowing (2 agree -> median; 1 or disagreeing -> nothing; never recap/outro)
    // -------------------------------------------------------------------------
    @Test
    fun siblingBorrowingComputesMedianOnAgreementAndNeverBorrowsRecapOrOutro() = runBlocking {
        // Pure consensus unit checks
        // 2 agree within +/-3s -> median (average of 2)
        assertEquals(
            11_000L to 91_000L,
            IntroDbClient.computeBorrowedIntro(listOf(10_000L to 90_000L, 12_000L to 92_000L))
        )
        // 3 agree -> middle median
        assertEquals(
            11_000L to 91_000L,
            IntroDbClient.computeBorrowedIntro(listOf(10_000L to 90_000L, 11_000L to 91_000L, 12_500L to 92_500L))
        )
        // Only 1 sibling -> null
        assertNull(IntroDbClient.computeBorrowedIntro(listOf(10_000L to 90_000L)))
        // Disagreeing (> 3s apart) -> null
        assertNull(IntroDbClient.computeBorrowedIntro(listOf(10_000L to 90_000L, 20_000L to 100_000L)))

        // End-to-end IntroDbClient sibling borrow test:
        // E5 has no intro; E4 & E6 agree within +/-2s (also have recap/outro which must NOT be borrowed)
        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                requestedUrls += url
                val (code, body) = when {
                    url.contains("episode=5") -> 404 to "{}"
                    url.contains("episode=4") -> 200 to
                        """{"recap":{"start_sec":0,"end_sec":30},"intro":{"start_sec":10,"end_sec":90},"outro":{"start_sec":2200,"end_sec":2400}}"""
                    url.contains("episode=6") -> 200 to
                        """{"recap":{"start_sec":0,"end_sec":30},"intro":{"start_sec":12,"end_sec":92},"outro":{"start_sec":2200,"end_sec":2400}}"""
                    url.contains("episode=1") -> 404 to "{}"
                    else -> 404 to "{}"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Not Found")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val introDb = IntroDbClient(client)
        val borrowed = introDb.fetchSegments("tt1234567", MediaType.SERIES, season = 1, episode = 5)
        assertNotNull(borrowed)
        assertEquals(11_000L, borrowed!!.introStartMs)
        assertEquals(91_000L, borrowed.introEndMs)
        // Recap and outro must NEVER be borrowed from siblings
        assertNull(borrowed.recapStartMs)
        assertNull(borrowed.outroStartMs)
    }

    // -------------------------------------------------------------------------
    // 6. Named chapters on seek bar (ticks + trimmed 24-char label + generic fallback)
    // -------------------------------------------------------------------------
    @Test
    fun namedChaptersProduceTicksAndFormattedLabelsWithGenericFallback() {
        val chapters = listOf(
            MediaChapter(startMs = 0L, endMs = 60_000L, title = "Chapter 01"),
            MediaChapter(startMs = 60_000L, endMs = 150_000L, title = "Opening"),
            MediaChapter(startMs = 150_000L, endMs = 1_000_000L, title = "A Very Long Chapter Name Exceeding Limit")
        )
        val segments = MkvChapterReader.classifyChaptersToSegments(chapters)!!

        // Ticks include every chapter start (skipping 0) and intro end
        val ticks = SkipSegmentPolicy.computeSegmentMarkerFractions(1_000_000L, segments, chapters)
        assertEquals(listOf(0.06f, 0.15f), ticks)

        // Generic "Chapter 01" falls back to MAIN
        val atStart = SkipSegmentPolicy.resolveChapterOrSegmentDisplay(10_000L, segments, chapters)
        assertNull(atStart?.customChapterName)
        assertEquals(SkipSegmentPolicy.PlayerSegmentLabel.MAIN, atStart?.label)

        // Named chapter "Opening" shows its own name
        val atOpening = SkipSegmentPolicy.resolveChapterOrSegmentDisplay(90_000L, segments, chapters)
        assertEquals("Opening", atOpening?.customChapterName)

        // Long chapter name trimmed to <= 24 chars
        val atLong = SkipSegmentPolicy.resolveChapterOrSegmentDisplay(300_000L, segments, chapters)
        assertNotNull(atLong?.customChapterName)
        assertTrue(atLong!!.customChapterName!!.length <= 24)
        assertEquals("A Very Long Chapter Name", atLong.customChapterName)
    }
}
