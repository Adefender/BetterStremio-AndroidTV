package io.betterstremio.tv.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MalPageTest {
    private val full = """{"malId":61987,"url":"https://myanimelist.net/anime/61987","title":"Kusuriya no Hitorigoto 3rd Season",
        "english":"The Apothecary Diaries Season 3","pictures":["a.jpg","b.jpg"],"score":8.4,"rank":257,"popularity":1072,"members":273060,
        "favorites":1706,"synopsis":"Text","type":"tv","status":"finished_airing","episodes":12,"minutes":23,"genres":["Drama"],"studios":["OLM"],
        "source":"light_novel","rating":"pg_13","season":"fall","year":2026,"startDate":"2026-10-02","endDate":"2026-12-18",
        "videos":[{"title":"PV 2","url":"https://youtu.be/x","thumbnail":null}],"related":[{"malId":58514,"title":"2nd Season","picture":null,"relation":"Prequel"}],
        "recommendations":[{"malId":1,"title":"Other","picture":"c.jpg","votes":1}],"openings":["Song"],"endings":[],
        "statistics":{"watching":76832,"completed":81320,"on_hold":1992,"dropped":601,"plan_to_watch":112294},
        "discussions":[{"id":5,"title":"Episode 12 Discussion","posts":262,"lastPostAt":"2027-01-02T03:05:11+00:00"}],
        "list":{"status":"watching","score":9,"watched":10,"updatedAt":null}}"""

    @Test fun readsAPage() {
        val page = MalPages.parsePage(JSONObject(full))
        assertEquals(listOf("TV, 2026", "Finished", "12 episodes, 23 min"), page.facts)
        assertEquals(listOf("8.40", "#257", "#1,072", "273,060", "1,706"), page.numbers.map { it.second })
        assertEquals(
            mapOf("English" to "The Apothecary Diaries Season 3", "Season" to "Fall 2026", "Aired" to "Oct 2, 2026 to Dec 18, 2026", "Studio" to "OLM", "Source" to "Light novel", "Rating" to "PG-13"),
            page.information.toMap(),
        )
        assertEquals("Prequel", page.related.single().note)
        assertEquals("1 member", page.recommendations.single().note)
        assertEquals(MalStatus.PLAN_TO_WATCH to 112294, page.statistics.last())
        assertEquals("Jan 2, 2027", page.topics.single().lastPostAt)
        assertEquals(MalListEntry(MalStatus.WATCHING, 9, 10), page.entry)
    }

    @Test fun readsAPageWithLittleKnown() {
        val page = MalPages.parsePage(JSONObject("""{"malId":5,"url":"u","title":"New","english":null,"score":null,"rank":null,"status":"not_yet_aired","type":"movie","startDate":"2027-04","endDate":null,"episodes":null,"statistics":{},"list":null}"""))
        assertEquals(listOf("Movie, 2027", "Not yet aired"), page.facts)
        assertEquals(listOf("Score" to "N/A"), page.numbers)
        assertEquals(listOf("Aired" to "From Apr 2027"), page.information)
        assertNull(page.entry)
        assertTrue(page.pictures.isEmpty() && page.statistics.isEmpty() && page.topics.isEmpty())
    }

    @Test fun editsFollowEachOther() {
        val watching = MalListEntry(MalStatus.WATCHING, 0, 10)
        assertEquals(12, watching.withStatus(MalStatus.COMPLETED, 12).watched)
        assertEquals(10, watching.withStatus(MalStatus.COMPLETED, null).watched)
        assertEquals(MalStatus.COMPLETED, watching.withWatched(12, 12).status)
        assertEquals(12, watching.withWatched(20, 12).watched)
        assertEquals(0, watching.withWatched(-1, 12).watched)
        assertEquals(MalStatus.WATCHING, MalListEntry(MalStatus.PLAN_TO_WATCH, 0, 0).withWatched(1, null).status)
        assertEquals(MalStatus.WATCHING, MalListEntry(MalStatus.COMPLETED, 0, 12).withWatched(11, 12).status)
        assertEquals(MalStatus.DROPPED, MalListEntry(MalStatus.DROPPED, 0, 3).withWatched(4, 12).status)
    }

    @Test fun savesOnlyWhatChanged() {
        val before = MalListEntry(MalStatus.WATCHING, 9, 10)
        assertEquals("""{"watched":11}""", MalPages.changes(before, before.withWatched(11, 12)).toString())
        assertEquals(0, MalPages.changes(before, before).length())
        assertEquals("""{"status":"plan_to_watch"}""", MalPages.changes(null, MalListEntry(MalStatus.PLAN_TO_WATCH, 0, 0)).toString())
    }

    @Test fun findsYoutubeVideos() {
        for (url in listOf("https://youtu.be/dQw4w9WgXcQ?si=x", "https://www.youtube.com/watch?a=b&v=dQw4w9WgXcQ", "https://www.youtube.com/embed/dQw4w9WgXcQ?rel=0")) {
            assertEquals("dQw4w9WgXcQ", io.betterstremio.tv.ui.youtubeId(url))
        }
        assertNull(io.betterstremio.tv.ui.youtubeId("https://example.com/v.mp4"))
    }

    @Test fun readsPeople() {
        fun node(id: Int, name: String) = """{"id":$id,"name":{"full":"$name"},"image":{"large":"$id.jpg"}}"""
        val people = MalPages.parsePeople(JSONObject("""{"data":{"Media":{
            "characters":{"edges":[{"node":${node(1, "Maomao")},"voiceActors":[${node(2, "Aoi Yuuki")}]},{"node":${node(3, "Cat")},"voiceActors":[]}]},
            "staff":{"edges":[{"role":"Script","node":${node(4, "Yuuko")}},{"role":"Music ","node":${node(5, "Satoru")}},{"role":"Director","node":${node(4, "Yuuko")}}]}}}}"""))
        assertEquals("Aoi Yuuki", people.characters[0].actor?.name)
        assertNull(people.characters[1].actor)
        assertEquals(listOf("Script, Director", "Music"), people.staff.map { it.role })
    }
}
