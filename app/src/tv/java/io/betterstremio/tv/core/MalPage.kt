package io.betterstremio.tv.core

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// An anime's page on MyAnimeList, from the user's MAL add-on. AniList fills in the people, which MAL doesn't give out.

enum class MalStatus(val key: String, val label: String) {
    WATCHING("watching", "Watching"),
    COMPLETED("completed", "Completed"),
    ON_HOLD("on_hold", "On hold"),
    DROPPED("dropped", "Dropped"),
    PLAN_TO_WATCH("plan_to_watch", "Plan to watch"),
}

/** The user's own entry. A score of 0 is none. */
data class MalListEntry(val status: MalStatus, val score: Int, val watched: Int) {
    /** Changing one thing on MAL usually means another: these are the same as in MAL's own app. */
    fun withStatus(next: MalStatus, total: Int?) =
        copy(status = next, watched = if (next == MalStatus.COMPLETED && total != null) total else watched)

    fun withWatched(next: Int, total: Int?): MalListEntry {
        val count = next.coerceIn(0, total ?: 9999)
        return copy(
            watched = count,
            status = when {
                total != null && count == total -> MalStatus.COMPLETED
                count > 0 && status == MalStatus.PLAN_TO_WATCH -> MalStatus.WATCHING
                status == MalStatus.COMPLETED && total != null -> MalStatus.WATCHING
                else -> status
            },
        )
    }
}

data class MalVideo(val title: String, val url: String, val thumbnail: String?)
data class MalLink(val malId: Int, val title: String, val picture: String?, val note: String)
data class MalTopic(val id: Int, val title: String, val posts: Int, val lastPostAt: String?) {
    val url get() = "https://myanimelist.net/forum/?topicid=$id"
}

data class MalPage(
    val malId: Int,
    val url: String,
    val title: String,
    val english: String?,
    val pictures: List<String>,
    val synopsis: String?,
    val episodes: Int?,
    /** "TV, 2026", "Finished", "12 episodes, 23 min". */
    val facts: List<String>,
    val genres: List<String>,
    /** Label to value, like "Rank" to "#257". */
    val numbers: List<Pair<String, String>>,
    val information: List<Pair<String, String>>,
    val videos: List<MalVideo>,
    val related: List<MalLink>,
    val recommendations: List<MalLink>,
    val openings: List<String>,
    val endings: List<String>,
    val statistics: List<Pair<MalStatus, Int>>,
    val topics: List<MalTopic>,
    val entry: MalListEntry?,
)

data class Person(val name: String, val picture: String?)
data class Character(val character: Person, val actor: Person?)
data class StaffMember(val person: Person, val role: String)
data class People(val characters: List<Character>, val staff: List<StaffMember>)

object MalPages {
    private val pages = ConcurrentHashMap<Int, MalPage>()
    private val people = ConcurrentHashMap<Int, People>()

    // IMDb ID, season and episode to MAL ID. A season without an entry is remembered without its episode.
    private val found = ConcurrentHashMap<String, Int>()
    private val missing = ConcurrentHashMap.newKeySet<String>()

    fun cached(malId: Int): MalPage? = pages[malId]
    fun cachedPeople(malId: Int): People? = people[malId]

    fun cachedId(imdbId: String, season: Int?, episode: Int?): Int? = found["$imdbId:$season:$episode"]

    suspend fun load(source: String, malId: Int): Result<MalPage> = attempt {
        parsePage(request("$source/anime/$malId.json")).also { pages[malId] = it }
    }

    /** Only what changed, so that an edit made elsewhere since [before] was loaded isn't undone. */
    fun changes(before: MalListEntry?, entry: MalListEntry) = JSONObject().apply {
        if (entry.status != before?.status) put("status", entry.status.key)
        if (entry.score != (before?.score ?: 0)) put("score", entry.score)
        if (entry.watched != (before?.watched ?: 0)) put("watched", entry.watched)
    }

    suspend fun save(source: String, malId: Int, before: MalListEntry?, entry: MalListEntry): Result<MalListEntry> = attempt {
        val body = changes(before, entry)
        if (body.length() == 0) return@attempt entry
        val saved = parseEntry(request("$source/anime/$malId.json", body).optJSONObject("list")) ?: throw IOException("MyAnimeList gave no answer.")
        pages.computeIfPresent(malId) { _, page -> page.copy(entry = saved) }
        saved
    }

    /** The entry of an episode (or a film, without a season) that isn't on the user's list. */
    suspend fun find(source: String, imdbId: String, season: Int?, episode: Int?): Int? {
        if (!imdbId.startsWith("tt")) return null
        val key = "$imdbId:$season"
        if (key in missing) return null
        found["$key:$episode"]?.let { return it }
        val answer = attempt {
            request("$source/anime/lookup.json?imdb=$imdbId" + (season?.let { "&season=$it&episode=${episode ?: 1}" } ?: ""))
        }.getOrNull() ?: return null
        return (answer.opt("malId") as? Number)?.toInt().also { if (it == null) missing += key else found["$key:$episode"] = it }
    }

    suspend fun loadPeople(malId: Int): People? = attempt {
        val query = "query(\$id:Int){Media(idMal:\$id,type:ANIME){" +
            "characters(perPage:16,sort:[ROLE,RELEVANCE]){edges{node{name{full}image{large}}voiceActors(language:JAPANESE){name{full}image{large}}}}" +
            "staff(perPage:16){edges{role node{id name{full}image{large}}}}}}"
        parsePeople(request("https://graphql.anilist.co", JSONObject().put("query", query).put("variables", JSONObject().put("id", malId))))
            .also { people[malId] = it }
    }.getOrNull()

    private suspend fun <T> attempt(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The address is personal, so it isn't logged.
            Log.w("MalPage", "Failed: ${e.javaClass.simpleName}")
            Result.failure(if (e is MalError) e else IOException("Check the TV's internet connection.", e))
        }
    }

    class MalError(message: String) : IOException(message)

    private fun request(url: String, body: JSONObject? = null): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 25_000
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            if (code in 200..299) return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val message = runCatching { JSONObject(conn.errorStream.bufferedReader().use { it.readText() }).getString("message") }.getOrNull()
            throw MalError(message?.takeIf { it.isNotBlank() } ?: if (code == 404 || code == 405) "Your MAL add-on is too old for this page." else "The MAL add-on answered with error $code.")
        } finally {
            conn.disconnect()
        }
    }

    // Reading the answers

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }
    private fun JSONObject.int(name: String): Int? = (opt(name) as? Number)?.toInt()
    private fun <T> JSONArray?.map(read: (JSONObject) -> T): List<T> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }.map(read)
    private fun JSONObject.texts(name: String): List<String> = optJSONArray(name)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

    fun parseEntry(entry: JSONObject?): MalListEntry? {
        val status = MalStatus.entries.firstOrNull { it.key == entry?.text("status") } ?: return null
        return MalListEntry(status, entry!!.optInt("score"), entry.optInt("watched"))
    }

    fun parsePage(page: JSONObject): MalPage {
        fun links(name: String, note: (JSONObject) -> String) = page.optJSONArray(name).map { MalLink(it.getInt("malId"), it.getString("title"), it.text("picture"), note(it)) }
        val episodes = page.int("episodes")
        val minutes = page.int("minutes")
        val year = page.int("year") ?: page.text("startDate")?.take(4)?.toIntOrNull()
        val statistics = page.optJSONObject("statistics")
        return MalPage(
            malId = page.getInt("malId"),
            url = page.getString("url"),
            title = page.getString("title"),
            english = page.text("english")?.takeIf { it != page.getString("title") },
            pictures = page.texts("pictures"),
            synopsis = page.text("synopsis"),
            episodes = episodes,
            facts = listOfNotNull(
                listOfNotNull(page.text("type")?.let(::typeName), year?.toString()).joinToString(", ").takeIf { it.isNotEmpty() },
                when (page.text("status")) {
                    "finished_airing" -> "Finished"
                    "currently_airing" -> "Airing"
                    "not_yet_aired" -> "Not yet aired"
                    else -> null
                },
                listOfNotNull(episodes?.let { if (it == 1) "1 episode" else "$it episodes" }, minutes?.let { "$it min" }).joinToString(", ").takeIf { it.isNotEmpty() },
            ),
            genres = page.texts("genres"),
            numbers = listOfNotNull(
                "Score" to ((page.opt("score") as? Number)?.let { String.format(Locale.US, "%.2f", it.toDouble()) } ?: "N/A"),
                page.int("rank")?.let { "Rank" to "#${grouped(it)}" },
                page.int("popularity")?.let { "Popularity" to "#${grouped(it)}" },
                page.int("members")?.let { "Members" to grouped(it) },
                page.int("favorites")?.let { "Favorites" to grouped(it) },
            ),
            information = listOfNotNull(
                page.text("english")?.let { "English" to it },
                page.text("season")?.let { "Season" to "${capital(it)} ${year ?: ""}".trim() },
                aired(page.text("startDate"), page.text("endDate"))?.let { "Aired" to it },
                page.texts("studios").takeIf { it.isNotEmpty() }?.let { "Studio" to it.joinToString(", ") },
                page.text("source")?.let { "Source" to capital(it.replace('_', ' ')) },
                page.text("rating")?.let { "Rating" to ratingName(it) },
            ),
            videos = page.optJSONArray("videos").map { MalVideo(it.text("title") ?: "Video", it.getString("url"), it.text("thumbnail")) },
            related = links("related") { it.text("relation") ?: "Related" },
            recommendations = links("recommendations") { val votes = it.optInt("votes"); if (votes == 1) "1 member" else "$votes members" },
            openings = page.texts("openings"),
            endings = page.texts("endings"),
            statistics = if (statistics == null || statistics.length() == 0) emptyList() else MalStatus.entries.map { it to statistics.optInt(it.key) },
            topics = page.optJSONArray("discussions").map { MalTopic(it.getInt("id"), it.getString("title"), it.optInt("posts"), it.text("lastPostAt")?.let { at -> day(at.take(10)) }) },
            entry = parseEntry(page.optJSONObject("list")),
        )
    }

    fun parsePeople(answer: JSONObject): People {
        val media = answer.getJSONObject("data").getJSONObject("Media")
        fun person(node: JSONObject) = Person(node.getJSONObject("name").text("full") ?: "Unknown", node.optJSONObject("image")?.text("large"))
        return People(
            characters = media.optJSONObject("characters")?.optJSONArray("edges").map { edge ->
                Character(person(edge.getJSONObject("node")), edge.optJSONArray("voiceActors")?.optJSONObject(0)?.let(::person))
            },
            // One card per person, with all they did.
            staff = media.optJSONObject("staff")?.optJSONArray("edges").map { it }.groupBy { it.getJSONObject("node").getInt("id") }.values.map { jobs ->
                StaffMember(person(jobs.first().getJSONObject("node")), jobs.mapNotNull { it.text("role")?.trim() }.distinct().joinToString(", "))
            },
        )
    }

    fun grouped(number: Int): String = String.format(Locale.US, "%,d", number)
    private fun capital(text: String) = text.replaceFirstChar { it.uppercase() }

    private fun typeName(type: String) = when (type) {
        "tv", "ova", "ona", "cm", "pv" -> type.uppercase()
        "tv_special" -> "TV special"
        else -> capital(type.replace('_', ' '))
    }

    private fun ratingName(rating: String) = when (rating) {
        "pg_13" -> "PG-13"
        "r" -> "R-17+"
        else -> rating.replaceFirstChar { it.uppercase() }.let { if (it == "Pg") "PG" else it }
    }

    private val fullDay = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
    private val month = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

    /** MAL leaves out the day, or the month too, when it isn't known. */
    private fun day(date: String): String = runCatching {
        when (date.length) {
            10 -> LocalDate.parse(date).format(fullDay)
            7 -> YearMonth.parse(date).format(month)
            else -> date
        }
    }.getOrDefault(date)

    private fun aired(start: String?, end: String?): String? = when {
        start == null -> null
        end == null -> "From ${day(start)}"
        start == end -> day(start)
        else -> "${day(start)} to ${day(end)}"
    }
}
