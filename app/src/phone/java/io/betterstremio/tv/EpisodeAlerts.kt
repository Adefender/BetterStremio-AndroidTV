package io.betterstremio.tv

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import kotlin.concurrent.thread

/** A show in the library, as the page lists it. */
data class FollowedShow(val id: String, val name: String, val poster: String?, val lastWatched: Long)

data class NewEpisode(val videoId: String, val season: Int, val episode: Int, val title: String, val released: Long)

/** Notifications when an episode of a show in the library comes out. The phone looks for them itself, every couple of hours. */
object EpisodeAlerts {
    private const val TAG = "EpisodeAlerts"
    private const val CHANNEL = "episodes"
    private const val JOB_ID = 1
    private const val EVERY_MS = 2 * 60 * 60_000L
    /** Older news isn't news, such as after the phone was off for weeks. */
    private const val MAX_AGE_MS = 7 * 24 * 60 * 60_000L
    /** How many shows Cinemeta takes in one request. */
    private const val CHUNK = 100

    private fun prefs(context: Context) = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun isWanted(context: Context) = prefs(context).getBoolean("wanted", true)
    fun isAllowed(context: Context): Boolean {
        val manager = manager(context)
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun setWanted(context: Context, wanted: Boolean) {
        val edit = prefs(context).edit().putBoolean("wanted", wanted)
        // What came out while they were off isn't announced.
        if (wanted && !isWanted(context)) edit.putLong("since", System.currentTimeMillis())
        edit.apply()
        schedule(context)
    }

    /** Whether to ask for Android's permission now: once, when there is something to announce. */
    fun shouldAsk(context: Context): Boolean {
        if (!isWanted(context) || prefs(context).getBoolean("asked", false) || shows(context).isEmpty()) return false
        prefs(context).edit().putBoolean("asked", true).apply()
        return true
    }

    /** The page's list of shows; [json] is `[{id, name, poster, lastWatched}]`. */
    fun follow(context: Context, json: JSONArray) {
        val prefs = prefs(context)
        val edit = prefs.edit().putString("shows", json.toString())
        if (!prefs.contains("since")) edit.putLong("since", System.currentTimeMillis())
        edit.apply()
        // Watched in the meantime.
        val told = told(context)
        parseShows(json).forEach { show ->
            if (told.any { (videoId, released) -> videoId.startsWith("${show.id}:") && released < show.lastWatched }) manager(context).cancel(show.id, 0)
        }
        schedule(context)
    }

    internal fun setSince(context: Context, since: Long) = prefs(context).edit().putLong("since", since).apply()

    private fun shows(context: Context) = parseShows(runCatching { JSONArray(prefs(context).getString("shows", "[]")) }.getOrDefault(JSONArray()))

    private fun parseShows(json: JSONArray) = (0 until json.length()).mapNotNull { json.optJSONObject(it) }.map {
        FollowedShow(it.optString("id"), it.optString("name"), if (it.isNull("poster")) null else it.optString("poster"), it.optLong("lastWatched"))
    }

    /** Announced episodes and when they came out. */
    private fun told(context: Context): Map<String, Long> {
        val json = runCatching { JSONObject(prefs(context).getString("told", "{}")!!) }.getOrDefault(JSONObject())
        return json.keys().asSequence().associateWith { json.optLong(it) }
    }

    private fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!isWanted(context) || shows(context).isEmpty()) return scheduler.cancel(JOB_ID)
        // Setting it again would start the wait over.
        if (scheduler.getPendingJob(JOB_ID) != null) return
        scheduler.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, EpisodeCheck::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(EVERY_MS)
                .setPersisted(true)
                .build(),
        )
    }

    /** Blocks; call from a thread of its own. */
    fun check(context: Context) {
        if (!isWanted(context) || !isAllowed(context)) return
        val now = System.currentTimeMillis()
        val since = maxOf(prefs(context).getLong("since", now), now - MAX_AGE_MS)
        val told = told(context).toMutableMap()
        var announced = 0
        shows(context).chunked(CHUNK).forEach { shows ->
            val ids = shows.joinToString(",") { it.id }
            val json = JSONObject(open("https://v3-cinemeta.strem.io/catalog/series/last-videos/lastVideosIds=$ids.json") { it.readBytes().decodeToString() })
            val metas = json.optJSONArray("metasDetailed") ?: json.optJSONArray("metas") ?: return@forEach
            val videos = (0 until metas.length()).map { metas.getJSONObject(it) }.associate { it.optString("id") to (it.optJSONArray("videos") ?: JSONArray()) }
            shows.forEach { show ->
                val episodes = newEpisodes(videos[show.id] ?: return@forEach, maxOf(since, show.lastWatched), now, told.keys)
                if (episodes.isEmpty()) return@forEach
                announce(context, show, episodes)
                episodes.forEach { told[it.videoId] = it.released }
                announced++
            }
        }
        val kept = told.filterValues { it > now - 2 * MAX_AGE_MS }
        prefs(context).edit().putString("told", JSONObject(kept).toString()).apply()
        Log.i(TAG, "Checked, $announced shows with new episodes")
    }

    internal fun newEpisodes(videos: JSONArray, after: Long, now: Long, told: Set<String>): List<NewEpisode> =
        (0 until videos.length()).map { videos.getJSONObject(it) }.mapNotNull { video ->
            val released = runCatching { Instant.parse(video.optString("released")).toEpochMilli() }.getOrNull() ?: return@mapNotNull null
            val season = video.optInt("season")
            val id = video.optString("id")
            // Season 0 is specials.
            if (season < 1 || released <= after || released > now || id in told) return@mapNotNull null
            NewEpisode(id, season, video.optInt("episode", video.optInt("number")), video.optString("name").ifBlank { video.optString("title") }, released)
        }.sortedWith(compareBy({ it.season }, { it.episode }))

    internal fun describe(episodes: List<NewEpisode>): String {
        val first = episodes.first()
        val last = episodes.last()
        return when {
            episodes.size == 1 -> "S${first.season} E${first.episode}" + if (first.title.isBlank()) "" else " · ${first.title}"
            first.season == last.season -> "${episodes.size} new episodes: S${first.season} E${first.episode}–${last.episode}"
            else -> "${episodes.size} new episodes"
        }
    }

    fun createChannel(context: Context) = manager(context).createNotificationChannel(
        NotificationChannel(CHANNEL, "New episodes", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When an episode of a show in your library comes out" },
    )

    private fun announce(context: Context, show: FollowedShow, episodes: List<NewEpisode>) {
        createChannel(context)
        // The page opens these like Stremio's own links; several episodes open the show.
        val uri = Uri.Builder().scheme("stremio").authority("").appendPath("detail").appendPath("series").appendPath(show.id)
        if (episodes.size == 1) uri.appendPath(episodes.first().videoId)
        val intent = Intent(Intent.ACTION_VIEW, uri.build(), context, PhoneActivity::class.java)
        val poster = runCatching { open("https://images.metahub.space/poster/small/${show.id}/img", BitmapFactory::decodeStream) }.getOrNull()
        val text = describe(episodes)
        manager(context).notify(
            show.id, 0,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_episode)
                .setColor(0xFF7B5BF5.toInt())
                .setContentTitle(show.name)
                .setContentText(text)
                .setLargeIcon(poster?.let(::square))
                .setWhen(episodes.last().released)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .setContentIntent(PendingIntent.getActivity(context, show.id.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                .build(),
        )
    }

    /** Android cuts the picture square; the upper part of a poster says more than its middle. */
    private fun square(poster: Bitmap): Bitmap {
        val side = minOf(poster.width, poster.height)
        return Bitmap.createBitmap(poster, (poster.width - side) / 2, (poster.height - side) / 4, side, side)
    }

    private fun <T> open(url: String, read: (java.io.InputStream) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        try {
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }
}

/** Android runs this now and then, also when the app is closed. */
class EpisodeCheck : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "episode-check") {
            val result = runCatching { EpisodeAlerts.check(applicationContext) }.onFailure { Log.w("EpisodeAlerts", "Check failed", it) }
            jobFinished(params, result.isFailure)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
