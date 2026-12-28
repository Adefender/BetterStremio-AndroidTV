package io.betterstremio.tv.core

import com.stremio.core.models.Player
import com.stremio.core.types.resource.Stream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * What the core needs before it asks any add-on for subtitles: the file's hash, size and name.
 * Add-ons that track watching (MyAnimeList, Trakt…) rely on that request too, so it is sent
 * with whatever could be found out, even nothing.
 */
suspend fun videoParams(server: String, stream: Stream, url: String, infoHash: String?, fileIdx: Int?): Player.VideoParams = coroutineScope {
    val hints = stream.behaviorHints
    val hashed = async {
        if (hints.videoHash != null && hints.videoSize != null) null
        else getJson("$server/opensubHash?videoUrl=${URLEncoder.encode(url, "UTF-8")}")?.optJSONObject("result")
    }
    val filename = async {
        hints.filename ?: if (infoHash != null) torrentFilename(server, infoHash, fileIdx) else filenameOf(url)
    }
    Player.VideoParams(
        hash = hints.videoHash ?: hashed.await()?.optString("hash")?.takeIf { it.isNotBlank() },
        size = hints.videoSize ?: hashed.await()?.optLong("size")?.takeIf { it > 0 },
        filename = filename.await(),
    )
}

private suspend fun torrentFilename(server: String, infoHash: String, fileIdx: Int?): String? {
    if (fileIdx != null && fileIdx >= 0) {
        return getJson("$server/$infoHash/$fileIdx/stats.json")?.optString("streamName")?.takeIf { it.isNotBlank() }
    }
    val stats = getJson("$server/$infoHash/stats.json") ?: return null
    return stats.optJSONArray("files")?.optJSONObject(stats.optInt("guessedFileIdx", -1))?.optString("name")?.takeIf { it.isNotBlank() }
}

/** The last part of the address, without its query. */
internal fun filenameOf(url: String): String? {
    val path = url.substringBefore('#').substringBefore('?').substringAfter("://", "").substringAfter('/', "")
    val name = path.substringAfterLast('/')
    return runCatching { URLDecoder.decode(name.replace("+", "%2B"), "UTF-8") }.getOrDefault(name)
        .substringAfterLast('/').takeIf { it.isNotBlank() }
}

private suspend fun getJson(url: String): JSONObject? = withContext(Dispatchers.IO) {
    runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 2_000
        conn.readTimeout = 5_000
        try { JSONObject(conn.inputStream.bufferedReader().use { it.readText() }) } finally { conn.disconnect() }
    }.getOrNull()
}
