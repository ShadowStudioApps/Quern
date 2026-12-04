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
    fun parsesSeasonAndEpisodeFromIdsAndSubtitleFallback() {
        assertEquals(1 to 3, IntroDbClient.parseSeasonEpisode("tt7631058:1:3", "tt7631058:1:3"))
        assertEquals(2 to 10, IntroDbClient.parseSeasonEpisode(null, "tmdb:tv:84773:2:10"))
        assertEquals(1 to 2, IntroDbClient.parseSeasonEpisode("jellyfin:item42", "jellyfin:item42", "S1 E2 • Cat's in the Bag"))
        assertEquals(3 to 9, IntroDbClient.parseSeasonEpisode("show_S03E09", "show_S03E09"))
        assertNull(IntroDbClient.parseSeasonEpisode(null, "tmdb:movie:12345", "2024"))
    }

    @Test
    fun extractsImdbIdFromFallbackFields() {
        assertEquals("tt0903747", IntroDbClient.extractImdbId(null, "tt0903747", "tt0903747:1:2"))
        assertEquals("tt0944947", IntroDbClient.extractImdbId(null, "tmdb:tv:1399", "tt0944947:1:2"))
        assertNull(IntroDbClient.extractImdbId(null, "tmdb:tv:1399", "tmdb:tv:1399:1:2"))
    }

    @Test
    fun parsesFloatingPointMillisecondValuesFromIntroDb() {
        val raw = """{"intro":{"start_ms":314500.0,"end_ms":331000.5,"start_sec":314.5,"end_sec":331}}"""
        val parsed = IntroDbClient.parseIntroDbSegments(raw)
        assertNotNull(parsed)
        assertEquals(314_500L, parsed!!.introStartMs)
        assertEquals(331_001L, parsed.introEndMs)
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
