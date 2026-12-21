package io.betterstremio.tv.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// BetterStremio's Calendar (src/routes/Calendar/useAllShowsCalendar.ts): every show in the
// library, shows watched without adding them, and titles from Home rows chosen for Calendar,
// 100 per Cinemeta request.

data class Episode(
    val key: String,
    val showId: String,
    val show: String,
    val type: String,
    val poster: String?,
    val background: String?,
    val logo: String?,
    val title: String,
    val season: Int?,
    val episode: Int?,
    val videoId: String,
    val released: Instant,
    /** "Library", or the title of the Home row the show came from. */
    val source: String,
    val fromLibrary: Boolean,
) {
    val day: LocalDate get() = released.atZone(ZoneId.systemDefault()).toLocalDate()
    val label: String get() = if (season != null && episode != null) "S$season · E$episode" else title
}

data class CalendarResult(val episodes: List<Episode>, val shows: Int, val failedBatches: Int)

object CalendarData {
    private const val IDS_PER_REQUEST = 100
    private val imdbId = Regex("^tt\\d+$")

    suspend fun load(context: Context): CalendarResult = withContext(Dispatchers.IO) {
        val sources = LinkedHashMap<String, String>()
        LibraryStore.readAll(context)
            .filter { it.type == "series" && imdbId.matches(it.id) }
            .filter { !it.removed || (it.temp && it.hasWatched) }
            .forEach { sources[it.id] = "Library" }
        val fromRows = CalendarSources.titlesById()
        fromRows.forEach { (id, title) -> if (imdbId.matches(id) && id !in sources) sources[id] = title }

        val batches = sources.keys.chunked(IDS_PER_REQUEST)
        val results = coroutineScope {
            batches.map { ids -> async { runCatching { fetchBatch(ids) }.getOrNull() } }.awaitAll()
        }
        val episodes = results.filterNotNull().flatten().flatMap { meta -> toEpisodes(meta, sources) }.sortedBy { it.released }
        CalendarResult(episodes, sources.size, results.count { it == null })
    }

    private fun fetchBatch(ids: List<String>): List<org.json.JSONObject> {
        val key = URLEncoder.encode(ids.joinToString(","), "UTF-8")
        val body = Cinemeta.getJson("${Cinemeta.BASE}/catalog/series/calendar-videos/calendarVideosIds=$key.json")
        val metas = body.optJSONArray("metasDetailed") ?: return emptyList()
        return (0 until metas.length()).mapNotNull { metas.optJSONObject(it) }.filter { it.optString("id").isNotEmpty() }
    }

    private fun toEpisodes(meta: org.json.JSONObject, sources: Map<String, String>): List<Episode> {
        val id = meta.optString("id")
        val videos = meta.optJSONArray("videos") ?: return emptyList()
        val source = sources[id] ?: "Library"
        return (0 until videos.length()).mapNotNull { index ->
            val video = videos.optJSONObject(index) ?: return@mapNotNull null
            val released = video.optString("released").takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it) }.getOrNull() }
                ?: return@mapNotNull null
            Episode(
                key = "$id:${video.optString("id")}",
                showId = id,
                show = meta.optString("name"),
                type = meta.optString("type", "series"),
                poster = meta.optString("poster").takeIf { it.isNotBlank() } ?: "https://images.metahub.space/poster/medium/$id/img",
                background = meta.optString("background").takeIf { it.isNotBlank() } ?: "https://images.metahub.space/background/medium/$id/img",
                logo = meta.optString("logo").takeIf { it.isNotBlank() },
                title = video.optString("title").ifBlank { video.optString("name") },
                season = if (video.has("season")) video.optInt("season") else null,
                episode = if (video.has("episode")) video.optInt("episode") else null,
                videoId = video.optString("id"),
                released = released,
                source = source,
                fromLibrary = source == "Library",
            )
        }
    }
}
