package io.betterstremio.tv.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class SkipTimesTest {
    @Test fun settingsFromTheWebApp() {
        assertEquals(SkipSettings(SkipOrder.ANISKIP_ONLY, true), SkipSettings.parse("""{"order":"ANISKIP_ONLY","automatic":true}"""))
        assertNull(SkipSettings.parse("""{"order":"NEW_ONE"}"""))
        assertNull(SkipSettings.parse(null))
    }

    /** The real list. */
    private val map = AnimeMap { File("src/tv/assets/anime-map.tsv").readLines().asSequence() }
    private fun mal(videoId: String, episodes: List<Pair<Int, Int>> = emptyList()) = map.toMal(EpisodeId.parse(videoId)!!, episodes)

    @Test fun seasonsAndSplitSeasons() {
        assertEquals(MalEpisode("35760", 12), mal("tt2560140:3:12"))
        assertEquals(MalEpisode("38524", 3), mal("tt2560140:3:15"))
        assertEquals(MalEpisode("50602", 1), mal("tt13706018:1:13"))
        assertEquals(MalEpisode("51009", 10), mal("tt12343534:2:10"))
    }

    @Test fun numberedAcrossSeasons() {
        val shippuden = (1..32).map { 1 to it } + (1..21).map { 2 to it } + (1..5).map { 0 to it }
        assertEquals(MalEpisode("1735", 35), mal("tt0988824:2:3", shippuden))
        // Cinemeta has no episode 590 of One Piece.
        val onePiece = (1..600).map { 1 to it } + (1..5).map { 2 to it }
        assertEquals(MalEpisode("21", 589), mal("tt0388629:1:589", onePiece))
        assertEquals(MalEpisode("21", 591), mal("tt0388629:1:590", onePiece))
        assertEquals(MalEpisode("21", 602), mal("tt0388629:2:1", onePiece))
        assertNull(mal("tt0388629:9:1", onePiece))
    }

    @Test fun otherIds() {
        assertEquals(MalEpisode("38524", 3), mal("kitsu:41982:3"))
        assertEquals(MalEpisode("5", 7), mal("mal:5:7"))
        assertEquals(EpisodeId("imdb", "tt2560140", 3, 15), map.toImdb(EpisodeId.parse("kitsu:41982:3")!!))
        assertNull("not anime", mal("tt0903747:1:2"))
        listOf(null, "", "tt0133093", "tt1:x:2", "yt_id:abc:def", "tt1:1:0").forEach { assertNull(EpisodeId.parse(it)) }
    }

    private val introDb = """{"intro":{"start_ms":314500,"end_ms":331000},"recap":null,"outro":{"start_ms":2843000,"end_ms":null},"no_recap":true,"no_intro":false}"""
    private val aniSkip = """{"results":[{"interval":{"startTime":153.346,"endTime":243.346},"skipType":"op"},{"interval":{"startTime":1370,"endTime":1460},"skipType":"mixed-ed"}]}"""

    @Test fun readsTheAnswers() {
        assertEquals(
            SkipAnswer(listOf(SkipPart(SkipKind.INTRO, 314_500, 331_000), SkipPart(SkipKind.ENDING, 2_843_000, 2_900_000)), setOf(SkipKind.RECAP)),
            SkipTimes.readIntroDb(JSONObject(introDb), 2_900_000),
        )
        assertEquals(listOf(SkipPart(SkipKind.INTRO, 153_346, 243_346), SkipPart(SkipKind.ENDING, 1_370_000, 1_460_000)), SkipTimes.readAniSkip(JSONObject(aniSkip)).parts)
    }

    private val opening = SkipPart(SkipKind.INTRO, 60_000, 150_000)
    private val opening2 = SkipPart(SkipKind.INTRO, 70_000, 160_000)
    private val ending = SkipPart(SkipKind.ENDING, 1_300_000, 1_390_000)

    private fun combine(vararg answers: SkipAnswer, asked: MutableList<SkipSource> = mutableListOf()) =
        SkipTimes.combine(SkipOrder.INTRODB_FIRST.sources, 1_420_000) { asked += it; answers[it.ordinal] }

    @Test fun fallsBackPartByPart() {
        val asked = mutableListOf<SkipSource>()
        assertEquals(listOf(opening, ending), combine(SkipAnswer(listOf(opening, ending)), SkipAnswer(listOf(opening2)), asked = asked))
        assertEquals("the second isn't asked", listOf(SkipSource.INTRODB), asked)
        assertEquals(listOf(opening, ending), combine(SkipAnswer(listOf(opening)), SkipAnswer(listOf(opening2, ending))))
        assertEquals(listOf(opening2), combine(SkipAnswer(), SkipAnswer(listOf(opening2))))
        assertEquals("known to have none", listOf(ending), combine(SkipAnswer(without = setOf(SkipKind.INTRO)), SkipAnswer(listOf(opening2, ending))))
        assertEquals("an impossible one doesn't count", listOf(opening2), combine(SkipAnswer(listOf(SkipPart(SkipKind.INTRO, 1_400_000, 1_490_000))), SkipAnswer(listOf(opening2))))
        assertEquals(emptyList<SkipPart>(), SkipTimes.combine(SkipOrder.OFF.sources, 1_420_000) { error("asked") })
    }

    @Test fun whatIsOnNow() {
        val parts = listOf(opening, ending)
        assertNull(SkipTimes.partAt(parts, 59_999))
        assertEquals(opening, SkipTimes.partAt(parts, 60_000))
        assertNull("about to end", SkipTimes.partAt(parts, 148_000))
        assertEquals(ending, SkipTimes.partAt(parts, 1_350_000))
    }
}
