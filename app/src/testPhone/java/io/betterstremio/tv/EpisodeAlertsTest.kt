package io.betterstremio.tv

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class EpisodeAlertsTest {
    private fun at(day: String) = Instant.parse("2026-12-${day}T12:00:00Z").toEpochMilli()
    private fun video(season: Int, episode: Int, day: String, name: String = "") =
        """{"id":"tt1:$season:$episode","season":$season,"episode":$episode,"name":"$name","released":"2026-12-${day}T09:00:00.000Z"}"""
    private fun find(vararg videos: String, told: Set<String> = emptySet()) = EpisodeAlerts.newEpisodes(JSONArray("[${videos.joinToString(",")}]"), at("20"), at("28"), told)

    @Test fun onlyWhatCameOutSince() {
        val found = find(video(1, 9, "20"), video(1, 11, "28"), video(1, 10, "27"), video(1, 12, "29"), video(0, 3, "27"), """{"id":"tt1:1:13","season":1,"episode":13}""")
        assertEquals(listOf(10, 11), found.map { it.episode })
    }

    @Test fun announcedOnce() = assertEquals(emptyList<NewEpisode>(), find(video(1, 10, "27"), told = setOf("tt1:1:10")))

    @Test fun texts() {
        assertEquals("S1 E10 · The End", EpisodeAlerts.describe(find(video(1, 10, "27", "The End"))))
        assertEquals("S1 E10", EpisodeAlerts.describe(find(video(1, 10, "27"))))
        assertEquals("3 new episodes: S2 E1–3", EpisodeAlerts.describe(find(video(2, 2, "27"), video(2, 1, "27"), video(2, 3, "27"))))
        assertEquals("2 new episodes", EpisodeAlerts.describe(find(video(1, 10, "26"), video(2, 1, "27"))))
    }
}
