package io.betterstremio.tv.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.OffsetDateTime

// How many episodes the user has watched according to MyAnimeList, from their MAL add-on.
// The web app has the same rules in src/common/malProgress.ts.

data class MalEntry(
    val malId: Int,
    val imdbId: String?,
    val title: String,
    /** Null when it isn't known. */
    val season: Int?,
    /** One entry for every season, like One Piece. */
    val allSeasons: Boolean,
    /** Episode N of the entry is episode N + offset of the season. */
    val offset: Int,
    val watched: Int,
    /** Null while MAL doesn't know it yet. */
    val total: Int?,
    val watching: Boolean,
    val updatedAt: Long,
) {
    val label get() = "$watched/${total ?: "?"}"
}

class MalList(entries: List<MalEntry>) {
    // Films have nothing to count.
    private val byId: Map<String, List<MalEntry>> = entries.filter { it.total != 1 }
        .flatMap { entry -> listOfNotNull(entry.imdbId, "mal:${entry.malId}").map { it to entry } }
        .groupBy({ it.first }, { it.second })

    /** A poster stands for a whole show, but MAL counts each season on its own. */
    fun ofTitle(id: String, name: String? = null, poster: String? = null): MalEntry? {
        val shows = byId[id] ?: return null
        if (shows.size < 2) return shows.first()

        // A title that names the season. Season 1 is mostly called like the show itself, so there
        // only the add-on's own posters count as naming it.
        val named = name?.let { wanted -> shows.filter { normalize(it.title) == normalize(wanted) } }?.singleOrNull()
        val fromMal = poster != null && MAL_POSTER.containsMatchIn(poster)
        if (named != null && (fromMal || named.season != 1 && !named.allSeasons)) return named

        // Otherwise the season being watched, then the newest. Spin-offs come last.
        return shows.maxWith(compareBy({ it.watching }, { it.season != null || it.allSeasons }, { it.updatedAt }))
    }

    /** The entry of a season; of the part being watched when MAL splits it. */
    fun ofSeason(id: String, season: Int?): MalEntry? {
        val shows = byId[id] ?: return null
        if (id.startsWith("mal:")) return shows.first()
        if (season == null || season < 1) return null
        val parts = shows.filter { it.season == season }.sortedBy { it.offset }
        return parts.firstOrNull { it.watching } ?: parts.firstOrNull() ?: shows.firstOrNull { it.allSeasons }
    }

    /** The entry that holds this very episode, or null when that isn't certain. */
    fun ofEpisode(id: String, season: Int?, episode: Int?): MalEntry? {
        val shows = byId[id] ?: return null
        if (id.startsWith("mal:")) return shows.first()
        if (season == null || episode == null || season < 1) return null

        val inSeason = shows.filter { it.season == season && it.offset < episode }
        if (inSeason.isEmpty()) return shows.firstOrNull { it.allSeasons }
        val offset = inSeason.maxOf { it.offset }
        val part = inSeason.singleOrNull { it.offset == offset } ?: return null
        return part.takeIf { it.total == null || episode <= it.offset + it.total }
    }

    companion object {
        private val MAL_POSTER = Regex("""^https?://[^/]*\bmyanimelist\.net/""")
        private val SEPARATORS = Regex("""[^\p{L}\p{N}]+""")
        private fun normalize(title: String) = title.lowercase().replace(SEPARATORS, " ").trim()

        fun parse(body: JSONObject): MalList {
            val list = body.getJSONArray("entries")
            return MalList((0 until list.length()).map { index ->
                val entry = list.getJSONObject(index)
                fun text(name: String) = if (entry.isNull(name)) null else entry.getString(name)
                MalEntry(
                    malId = entry.getInt("malId"),
                    imdbId = text("imdbId"),
                    title = text("title").orEmpty(),
                    season = (entry.opt("season") as? Number)?.toInt(),
                    allSeasons = entry.opt("season") == "all",
                    offset = entry.optInt("offset"),
                    watched = entry.optInt("watched"),
                    total = if (entry.isNull("total")) null else entry.getInt("total"),
                    watching = text("status") == "watching",
                    updatedAt = text("updatedAt")?.let { runCatching { OffsetDateTime.parse(it).toEpochSecond() }.getOrNull() } ?: 0,
                )
            })
        }
    }
}

object MalProgress {
    private const val ADDON_ID = "com.sagetendo.mal-stremio-addon"
    private const val MANIFEST = "/manifest.json"

    // The add-on looks up some IDs in the background; ask again for the rest.
    private const val PENDING_DELAY = 5_000L
    private const val PENDING_RETRIES = 6

    private val _list = MutableStateFlow(MalList(emptyList()))

    /** The whole list, loaded once and shared by every screen. */
    val list: StateFlow<MalList> = _list
    private val _source = MutableStateFlow<String?>(null)

    /** The address of the MAL add-on, or null without one. */
    val source: StateFlow<String?> = _source

    /** The address of the installed MAL add-on, without the manifest. */
    fun sourceOf(profile: JSONObject): String? {
        val addons = profile.optJSONArray("addons") ?: return null
        return (0 until addons.length()).mapNotNull { addons.optJSONObject(it) }
            .firstOrNull { it.optJSONObject("manifest")?.optString("id") == ADDON_ID }
            ?.optString("transportUrl")?.takeIf { it.endsWith(MANIFEST) }?.removeSuffix(MANIFEST)
    }

    /** From the core's storage, as its protobuf profile leaves the add-ons out. Read-only: the core owns the file. */
    suspend fun installedSource(context: Context): String? = withContext(Dispatchers.IO) {
        runCatching { sourceOf(JSONObject(File(File(context.filesDir, "core-storage"), "profile").readText())) }.getOrNull()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** After an edit, also when its page is closed meanwhile. */
    fun refresh() {
        scope.launch { load(source.value) }
    }

    suspend fun load(from: String?) {
        if (from != _source.value) {
            _source.value = from
            _list.value = MalList(emptyList())
        }
        if (from == null) return
        repeat(PENDING_RETRIES + 1) {
            val pending = try {
                withContext(Dispatchers.IO) {
                    val body = Cinemeta.getJson("$from/progress.json")
                    val loaded = MalList.parse(body)
                    withContext(Dispatchers.Main) { _list.value = loaded }
                    body.optInt("pending")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Offline, or an add-on without progress: keep what is there. The address is personal, so it isn't logged.
                Log.w("MalProgress", "Not loaded: ${e.javaClass.simpleName}")
                return
            }
            if (pending == 0) return
            delay(PENDING_DELAY)
        }
    }
}
