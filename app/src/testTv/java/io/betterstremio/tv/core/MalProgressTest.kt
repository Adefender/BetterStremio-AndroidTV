package io.betterstremio.tv.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The same cases as tests/malProgress.test.js of the web app. */
class MalProgressTest {
    private val first = entry(1, "Blue Box", 1, total = 25, updatedAt = 30)
    private val second = entry(2, "Blue Box Season 2", 2, watching = true)
    private val spinOff = entry(3, "Blue Box Mini", null, updatedAt = 40)

    private fun entry(
        malId: Int, title: String, season: Int?, imdbId: String? = "tt1", allSeasons: Boolean = false, offset: Int = 0,
        total: Int? = 12, watching: Boolean = false, updatedAt: Long = 10,
    ) = MalEntry(malId, imdbId, title, season, allSeasons, offset, 1, total, watching, updatedAt)

    private val list = MalList(listOf(first, second, spinOff, entry(4, "Other", 1, "tt2"), entry(5, "Film", null, "tt3", total = 1)))

    @Test fun posterShowsTheSeasonBeingWatched() {
        assertEquals(second, list.ofTitle("tt1", "Blue Box", "https://images.metahub.space/poster/medium/tt1/img"))
    }

    @Test fun posterShowsTheSeasonItsTitleNames() {
        assertEquals(second, MalList(listOf(first.copy(watching = true), second)).ofTitle("tt1", "Blue Box: Season 2"))
        assertEquals(first, list.ofTitle("tt1", "Blue Box", "https://cdn.myanimelist.net/images/anime/1.jpg"))
    }

    @Test fun otherwiseTheNewestSeasonBeforeSpinOffs() {
        assertEquals(first, MalList(listOf(second.copy(watching = false), first, spinOff)).ofTitle("tt1"))
    }

    @Test fun nothingForFilmsAndUnlistedTitles() {
        assertNull(list.ofTitle("tt3"))
        assertNull(list.ofTitle("tt9"))
        assertNull(list.ofTitle("kitsu:1"))
        assertEquals(7, MalList(listOf(entry(7, "New", 1, imdbId = null))).ofTitle("mal:7")?.malId)
    }

    @Test fun episodeUsesItsSeason() {
        assertEquals(first, list.ofEpisode("tt1", 1, 3))
        assertEquals(second, list.ofEpisode("tt1", 2, 3))
        assertNull(list.ofEpisode("tt1", 3, 1))
        assertNull(list.ofEpisode("tt1", 0, 1))
        assertNull(MalList(listOf(first, first.copy(malId = 9))).ofEpisode("tt1", 1, 1))
    }

    @Test fun splitSeasons() {
        val parts = listOf(entry(1, "Part 1", 1), entry(2, "Part 2", 1, offset = 12))
        assertEquals(1, MalList(parts).ofEpisode("tt1", 1, 12)?.malId)
        assertEquals(2, MalList(parts).ofEpisode("tt1", 1, 13)?.malId)
        // Part 2 isn't on the list.
        assertNull(MalList(parts.take(1)).ofEpisode("tt1", 1, 13))
    }

    @Test fun seasonShowsThePartBeingWatched() {
        val parts = listOf(entry(2, "Part 2", 1, offset = 12), entry(1, "Part 1", 1))
        assertEquals(1, MalList(parts.map { it.copy(watching = false) }).ofSeason("tt1", 1)?.malId)
        assertEquals(2, MalList(parts.map { it.copy(watching = it.malId == 2) }).ofSeason("tt1", 1)?.malId)
        assertNull(MalList(parts).ofSeason("tt1", 2))
        assertNull(MalList(parts).ofSeason("tt1", 0))
    }

    @Test fun readsTheAddonsAnswer() {
        val answer = """{"pending":0,"entries":[
            {"malId":21,"imdbId":"tt0388629","title":"One Piece","season":"all","offset":0,"watched":1100,"total":null,"status":"watching","updatedAt":"2026-12-30T10:00:00+00:00"},
            {"malId":5,"imdbId":null,"title":"New","season":null,"offset":0,"watched":3,"total":12,"status":"completed","updatedAt":null}]}"""
        val parsed = MalList.parse(JSONObject(answer))
        assertEquals("1100/?", parsed.ofEpisode("tt0388629", 22, 5)?.label)
        assertEquals("3/12", parsed.ofTitle("mal:5")?.label)
    }

    @Test fun findsTheAddon() {
        fun addon(id: String, url: String) = """{"manifest":{"id":"$id"},"transportUrl":"$url"}"""
        val mal = addon("com.sagetendo.mal-stremio-addon", "https://example.com/123/manifest.json")
        val other = addon("com.linvo.cinemeta", "https://v3-cinemeta.strem.io/manifest.json")
        assertEquals("https://example.com/123", MalProgress.sourceOf(JSONObject("""{"addons":[$other,$mal]}""")))
        assertNull(MalProgress.sourceOf(JSONObject("""{"addons":[$other]}""")))
    }
}
