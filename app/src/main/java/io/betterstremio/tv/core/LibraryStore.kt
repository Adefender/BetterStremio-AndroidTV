package io.betterstremio.tv.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.Instant

/** A library item with the fields the web app sorts and filters by (the core's protobuf leaves some out). */
data class LibItem(
    val id: String,
    val type: String,
    val name: String,
    val poster: String?,
    val posterShape: String?,
    val removed: Boolean,
    val temp: Boolean,
    val ctime: Long,
    val lastWatched: Long,
    val lastVidReleased: Long,
    val timesWatched: Int,
    val flaggedWatched: Int,
    val timeOffset: Long,
    val duration: Long,
    val videoId: String?,
    /** Episodes watched, as the core's bit field (non-empty when any episode was watched). */
    val watchedField: String?,
) {
    val progress: Float get() = if (duration > 0) (timeOffset.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val hasWatched get() = timesWatched > 0 || flaggedWatched > 0
    val inProgress get() = progress > 0f && progress < 1f
}

/**
 * Reads the library the core keeps in its storage, as the web app reads it from localStorage.
 * Read-only: the core owns these files.
 */
object LibraryStore {
    private fun parseTime(value: Any?): Long = when (value) {
        is String -> runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)
        is Number -> value.toLong()
        else -> 0L
    }

    private fun readBucket(file: File, into: MutableMap<String, LibItem>) {
        if (!file.exists()) return
        val items = runCatching { JSONObject(file.readText()).optJSONObject("items") }.getOrNull() ?: return
        items.keys().forEach { key ->
            val item = items.optJSONObject(key) ?: return@forEach
            val state = item.optJSONObject("state") ?: JSONObject()
            val parsed = LibItem(
                id = item.optString("_id", key),
                type = item.optString("type"),
                name = item.optString("name"),
                poster = item.optString("poster").takeIf { it.isNotBlank() && it != "null" },
                posterShape = item.optString("posterShape").takeIf { it.isNotBlank() },
                removed = item.optBoolean("removed"),
                temp = item.optBoolean("temp"),
                ctime = parseTime(item.opt("_ctime")),
                lastWatched = parseTime(state.opt("lastWatched")),
                lastVidReleased = parseTime(state.opt("lastVidReleased")),
                timesWatched = state.optInt("timesWatched"),
                flaggedWatched = state.optInt("flaggedWatched"),
                timeOffset = state.optLong("timeOffset"),
                duration = state.optLong("duration"),
                videoId = state.optString("video_id").takeIf { it.isNotBlank() && it != "null" },
                watchedField = state.optString("watched").takeIf { it.isNotBlank() && it != "null" },
            )
            val existing = into[parsed.id]
            if (existing == null || parsed.lastWatched >= existing.lastWatched) into[parsed.id] = parsed
        }
    }

    /** Every item, including removed ones (the caller filters). */
    suspend fun readAll(context: Context): List<LibItem> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "core-storage")
        val items = LinkedHashMap<String, LibItem>()
        readBucket(File(dir, "library"), items)
        readBucket(File(dir, "library_recent"), items)
        items.values.filter { !it.id.startsWith("betterstremio:") }
    }

    /** Count of new videos per library item, from the core's notifications. */
    suspend fun readNotifications(context: Context): Map<String, Int> = withContext(Dispatchers.IO) {
        val file = File(File(context.filesDir, "core-storage"), "notifications")
        if (!file.exists()) return@withContext emptyMap()
        val items = runCatching { JSONObject(file.readText()).optJSONObject("items") }.getOrNull() ?: return@withContext emptyMap()
        items.keys().asSequence().associateWith { key -> items.optJSONObject(key)?.length() ?: 0 }.filterValues { it > 0 }
    }
}

/** Home rows chosen to appear in Calendar, with the IMDb IDs they listed. Kept on this device. */
object CalendarSources {
    private var file: File? = null
    private var cache: JSONObject = JSONObject()

    fun init(context: Context) {
        file = File(context.filesDir, "calendar-sources.json")
        cache = runCatching { JSONObject(file!!.readText()) }.getOrDefault(JSONObject())
    }

    @Synchronized
    fun sync(chosenKeys: List<String>, loaded: Map<String, Pair<String, List<String>>>) {
        val next = JSONObject()
        chosenKeys.forEach { key ->
            val fresh = loaded[key]
            when {
                fresh != null -> next.put(key, JSONObject().put("title", fresh.first).put("ids", org.json.JSONArray(fresh.second)))
                cache.has(key) -> next.put(key, cache.get(key))
            }
        }
        if (next.toString() != cache.toString()) {
            cache = next
            runCatching { file?.writeText(next.toString()) }
        }
    }

    /** IMDb ID to the title of the row it came from (the first, if several). */
    @Synchronized
    fun titlesById(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        cache.keys().forEach { key ->
            val source = cache.optJSONObject(key) ?: return@forEach
            val ids = source.optJSONArray("ids") ?: return@forEach
            for (i in 0 until ids.length()) result.putIfAbsent(ids.optString(i), source.optString("title"))
        }
        return result
    }
}
