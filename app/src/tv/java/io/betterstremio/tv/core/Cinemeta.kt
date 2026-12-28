package io.betterstremio.tv.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** Small reads from Cinemeta, for details the core's library items don't carry. */
object Cinemeta {
    const val BASE = "https://v3-cinemeta.strem.io"

    data class MetaSummary(
        val description: String?,
        val releaseInfo: String?,
        val runtime: String?,
        val rating: String?,
        val genres: List<String>,
        val cast: List<String>,
        val background: String?,
        val logo: String?,
    )

    private val metas = ConcurrentHashMap<String, MetaSummary>()

    /** What [summary] already fetched. */
    fun cached(type: String, id: String): MetaSummary? = metas["$type/$id"]

    suspend fun summary(type: String, id: String): MetaSummary? {
        if (!id.startsWith("tt")) return null
        val key = "$type/$id"
        metas[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val meta = getJson("$BASE/meta/$type/$id.json").optJSONObject("meta") ?: return@runCatching null
                fun list(name: String) = meta.optJSONArray(name)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
                MetaSummary(
                    description = meta.optString("description").takeIf { it.isNotBlank() },
                    releaseInfo = meta.optString("releaseInfo").takeIf { it.isNotBlank() },
                    runtime = meta.optString("runtime").takeIf { it.isNotBlank() },
                    rating = meta.optString("imdbRating").takeIf { it.isNotBlank() },
                    genres = list("genres").ifEmpty { list("genre") },
                    cast = list("cast"),
                    background = meta.optString("background").takeIf { it.isNotBlank() },
                    logo = meta.optString("logo").takeIf { it.isNotBlank() },
                )
            }.getOrNull()?.also { metas[key] = it }
        }
    }

    fun getJson(url: String): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
