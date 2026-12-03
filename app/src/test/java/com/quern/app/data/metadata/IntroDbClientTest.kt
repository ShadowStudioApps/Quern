package com.quern.app.data.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class IntroDbClientTest {

    @Test
    fun parsesRecapIntroAndOutroFromIntroDbJson() {
        val raw = """
            {
              "imdb_id": "tt0903747",
              "media_type": "tv",
              "season": 1,
              "episode": 2,
              "recap": { "start_ms": 0, "end_ms": 38000 },
              "intro": { "start_sec": 42.5, "end_sec": 105.0 },
              "outro": { "start_ms": 2650000, "end_ms": 2740000 }
            }
        """.trimIndent()

        val parsed = IntroDbClient.parseIntroDbSegments(raw)
        assertNotNull(parsed)
        assertEquals(0L, parsed!!.recapStartMs)
        assertEquals(38_000L, parsed.recapEndMs)
        assertEquals(42_500L, parsed.introStartMs)
        assertEquals(105_000L, parsed.introEndMs)
        assertEquals(2_650_000L, parsed.outroStartMs)
        assertEquals(2_740_000L, parsed.outroEndMs)
    }

    @Test
    fun returnsNullWhenAllSegmentsMissingOrInvalid() {
        val empty = """{"imdb_id":"tt0903747","recap":null,"intro":null,"outro":null}"""
        assertNull(IntroDbClient.parseIntroDbSegments(empty))

        val reversed = """{"intro":{"start_ms":60000,"end_ms":10000}}"""
        assertNull(IntroDbClient.parseIntroDbSegments(reversed))
        assertNull(IntroDbClient.parseIntroDbSegments("not json"))
    }

    @Test
    fun parsesSeasonAndEpisodeFromIds() {
        assertEquals(1 to 3, IntroDbClient.parseSeasonEpisode("tt7631058:1:3", "tt7631058:1:3"))
        assertEquals(2 to 10, IntroDbClient.parseSeasonEpisode(null, "tmdb:tv:84773:2:10"))
        assertNull(IntroDbClient.parseSeasonEpisode(null, "tmdb:movie:12345"))
    }

    @Test
    fun classifiesMkvChapterTitles() {
        assertEquals(ChapterSegmentKind.RECAP, IntroDbClient.classifyChapterTitle("Previously On..."))
        assertEquals(ChapterSegmentKind.RECAP, IntroDbClient.classifyChapterTitle("Recap"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("Opening Credits"))
        assertEquals(ChapterSegmentKind.INTRO, IntroDbClient.classifyChapterTitle("OP"))
        assertEquals(ChapterSegmentKind.OUTRO, IntroDbClient.classifyChapterTitle("End Credits"))
        assertEquals(ChapterSegmentKind.OUTRO, IntroDbClient.classifyChapterTitle("ED"))
        assertNull(IntroDbClient.classifyChapterTitle("Chapter 03"))
    }
}
