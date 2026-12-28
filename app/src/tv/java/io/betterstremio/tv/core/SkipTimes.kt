package io.betterstremio.tv.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class SkipKind { RECAP, INTRO, ENDING }

data class SkipPart(val kind: SkipKind, val startMs: Long, val endMs: Long)

/** What one source knows of an episode; [without] are kinds that it says the episode doesn't have. */
data class SkipAnswer(val parts: List<SkipPart> = emptyList(), val without: Set<SkipKind> = emptySet())

enum class SkipSource { INTRODB, ANISKIP }

enum class SkipOrder(val label: String, val sources: List<SkipSource>) {
    INTRODB_FIRST("IntroDB, then AniSkip", listOf(SkipSource.INTRODB, SkipSource.ANISKIP)),
    ANISKIP_FIRST("AniSkip, then IntroDB", listOf(SkipSource.ANISKIP, SkipSource.INTRODB)),
    INTRODB_ONLY("Only IntroDB", listOf(SkipSource.INTRODB)),
    ANISKIP_ONLY("Only AniSkip (anime)", listOf(SkipSource.ANISKIP)),
    OFF("Off", emptyList()),
}

/** Follows the account like the other settings. Also kept on the device, for older versions of the web app drop it there. */
data class SkipSettings(val order: SkipOrder = SkipOrder.INTRODB_FIRST, val automatic: Boolean = false) {
    fun save(context: Context) {
        prefs(context).edit().putString("order", order.name).putBoolean("automatic", automatic).apply()
        AccountSync.editSetting(STORAGE_KEY) { JSONObject().put("order", order.name).put("automatic", automatic).toString() }
    }

    companion object {
        const val STORAGE_KEY = "betterstremio.skip"

        private fun prefs(context: Context) = context.getSharedPreferences("skip", Context.MODE_PRIVATE)

        fun load(context: Context) = parse(AccountSync.prefs.value.betterStremio[STORAGE_KEY]) ?: prefs(context).let { prefs ->
            SkipSettings(SkipOrder.entries.firstOrNull { it.name == prefs.getString("order", null) } ?: SkipOrder.INTRODB_FIRST, prefs.getBoolean("automatic", false))
        }

        /** As the web app stores them. */
        internal fun parse(json: String?): SkipSettings? = runCatching {
            val value = JSONObject(json ?: return null)
            SkipSettings(SkipOrder.valueOf(value.getString("order")), value.optBoolean("automatic"))
        }.getOrNull()
    }
}

/** When an episode's recap, opening and ending are, from people who submit them to IntroDB and AniSkip. */
object SkipTimes {
    private const val TAG = "SkipTimes"
    /** With less left there's nothing to skip any more. */
    private const val MIN_LEFT_MS = 3_000L

    suspend fun load(context: Context, videoId: String?, durationMs: Long, order: SkipOrder, episodes: List<Pair<Int, Int>>): List<SkipPart> = withContext(Dispatchers.IO) {
        val id = EpisodeId.parse(videoId) ?: return@withContext emptyList()
        val map = AnimeMap { context.assets.open("anime-map.tsv").bufferedReader().use { it.readLines() }.asSequence() }
        combine(order.sources, durationMs) { source ->
            runCatching {
                when (source) {
                    SkipSource.INTRODB -> map.toImdb(id)?.let {
                        readIntroDb(Cinemeta.getJson("https://api.introdb.app/segments?imdb_id=${it.id}&season=${it.season}&episode=${it.episode}"), durationMs)
                    }
                    // It leaves out times made for a video of another length.
                    SkipSource.ANISKIP -> map.toMal(id, episodes)?.let {
                        readAniSkip(Cinemeta.getJson("https://api.aniskip.com/v2/skip-times/${it.malId}/${it.episode}?types=op&types=mixed-op&types=ed&types=mixed-ed&types=recap&episodeLength=${durationMs / 1000.0}"))
                    }
                }
            }.onFailure { Log.i(TAG, "$source: ${it.javaClass.simpleName}") }.getOrNull() ?: SkipAnswer()
        }.also { Log.i(TAG, "${it.size} parts: ${it.joinToString { part -> "${part.kind} ${part.startMs / 1000}-${part.endMs / 1000}" }}") }
    }

    /** Asks the next source only for an opening or ending that the ones before don't know. */
    internal inline fun combine(sources: List<SkipSource>, durationMs: Long, ask: (SkipSource) -> SkipAnswer): List<SkipPart> {
        val parts = mutableListOf<SkipPart>()
        val settled = mutableSetOf<SkipKind>()
        for (source in sources) {
            if (SkipKind.INTRO in settled && SkipKind.ENDING in settled) break
            val answer = ask(source)
            val usable = answer.parts.filter { it.kind !in settled }.mapNotNull { plausible(it, durationMs) }
            parts += usable
            settled += usable.map { it.kind } + answer.without
        }
        return parts.sortedBy { it.startMs }
    }

    /** Drops what can't be right for this video, such as times from a longer cut. */
    internal fun plausible(part: SkipPart, durationMs: Long): SkipPart? {
        val length = part.endMs - part.startMs
        return part.copy(endMs = minOf(part.endMs, durationMs)).takeIf {
            part.startMs >= 0 && length in 4_000..600_000 && part.endMs <= durationMs + 5_000 &&
                if (part.kind == SkipKind.ENDING) part.startMs > durationMs / 2 else part.startMs < durationMs * 6 / 10
        }
    }

    internal fun readIntroDb(json: JSONObject, durationMs: Long): SkipAnswer {
        val names = mapOf("recap" to SkipKind.RECAP, "intro" to SkipKind.INTRO, "outro" to SkipKind.ENDING)
        return SkipAnswer(
            names.mapNotNull { (name, kind) -> json.optJSONObject(name)?.let { SkipPart(kind, it.optLong("start_ms", 0), it.optLong("end_ms", durationMs)) } },
            names.filterKeys { json.optBoolean("no_$it") }.values.toSet(),
        )
    }

    internal fun readAniSkip(json: JSONObject): SkipAnswer {
        val results = json.optJSONArray("results") ?: return SkipAnswer()
        val parts = (0 until results.length()).map { results.getJSONObject(it) }.mapNotNull { result ->
            val kind = when (result.optString("skipType")) {
                "op", "mixed-op" -> SkipKind.INTRO
                "ed", "mixed-ed" -> SkipKind.ENDING
                "recap" -> SkipKind.RECAP
                else -> return@mapNotNull null
            }
            val interval = result.getJSONObject("interval")
            SkipPart(kind, (interval.getDouble("startTime") * 1000).toLong(), (interval.getDouble("endTime") * 1000).toLong())
        }
        return SkipAnswer(parts.distinctBy { it.kind })
    }

    fun partAt(parts: List<SkipPart>, positionMs: Long): SkipPart? =
        parts.filter { positionMs >= it.startMs && positionMs < it.endMs - MIN_LEFT_MS }.maxByOrNull { it.startMs }
}
