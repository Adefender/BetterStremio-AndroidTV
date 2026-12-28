package io.betterstremio.tv.core

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.stremio.core.Field
import com.stremio.core.models.ContinueWatchingPreview
import com.stremio.core.types.library.LibraryItem
import io.betterstremio.tv.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a card on the TV's home screen opens. */
data class OpenRequest(val type: String, val id: String, val videoId: String?)

/** Keeps the "Watch Next" (Continue Watching) row of the TV's own home screen the same as the app's. */
object WatchNext {
    private const val TAG = "WatchNext"
    private const val MAX = 10
    private const val SCHEME = "lumiere"

    fun start(context: Context, scope: CoroutineScope) {
        if (Build.VERSION.SDK_INT < 26 || !context.packageManager.hasSystemFeature("android.software.leanback")) return
        scope.launch(Dispatchers.IO) {
            StremioCore.version(Field.CONTINUE_WATCHING_PREVIEW).collect {
                if (StremioCore.ready.value) {
                    runCatching {
                        val items = StremioCore.get(Field.CONTINUE_WATCHING_PREVIEW, ContinueWatchingPreview)?.libraryItems ?: return@runCatching
                        val watched = LibraryStore.readAll(context).associate { it.id to it.lastWatched }
                        sync(context, items.take(MAX), watched)
                    }.onFailure { Log.w(TAG, "Row not updated", it) }
                }
                // It changes all the time while a video plays.
                delay(5_000)
            }
        }
    }

    fun read(intent: Intent?): OpenRequest? {
        val uri = intent?.data?.takeIf { it.scheme == SCHEME && it.isHierarchical } ?: return null
        return OpenRequest(uri.getQueryParameter("type") ?: return null, uri.getQueryParameter("id") ?: return null, uri.getQueryParameter("video"))
    }

    private fun intentFor(context: Context, item: LibraryItem, videoId: String?): Intent {
        val uri = Uri.Builder().scheme(SCHEME).authority("open").appendQueryParameter("type", item.type).appendQueryParameter("id", item.id)
        if (videoId != null) uri.appendQueryParameter("video", videoId)
        return Intent(Intent.ACTION_VIEW, uri.build(), context, MainActivity::class.java)
    }

    private class Row(val rowId: Long, val shown: Boolean, val watchedAt: Long, val position: Long, val intent: String?)

    @RequiresApi(26)
    private fun sync(context: Context, items: List<LibraryItem>, watched: Map<String, Long>) {
        val table = TvContract.WatchNextPrograms.CONTENT_URI
        val rows = HashMap<String, Row>()
        val columns = arrayOf(
            TvContract.WatchNextPrograms._ID, TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, TvContract.WatchNextPrograms.COLUMN_BROWSABLE,
            TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, TvContract.WatchNextPrograms.COLUMN_INTENT_URI,
        )
        // Android only shows an app its own.
        context.contentResolver.query(table, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val key = cursor.getString(1) ?: ""
                rows[key] = Row(cursor.getLong(0), cursor.getInt(2) != 0, cursor.getLong(3), cursor.getLong(4), cursor.getString(5))
            }
        } ?: return

        var changed = 0
        items.forEach { item ->
            val values = values(context, item, watched[item.id] ?: 0)
            val watchedAt = values.getAsLong(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS)
            val row = rows.remove(item.id)
            when {
                row == null -> context.contentResolver.insert(table, values)
                // Taken off the row by the viewer; back once it is watched again.
                !row.shown && row.watchedAt >= watchedAt -> return@forEach
                !row.shown -> {
                    context.contentResolver.delete(ContentUris.withAppendedId(table, row.rowId), null, null)
                    context.contentResolver.insert(table, values)
                }
                row.watchedAt == watchedAt && row.position == values.getAsLong(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS) &&
                    row.intent == values.getAsString(TvContract.WatchNextPrograms.COLUMN_INTENT_URI) -> return@forEach
                else -> context.contentResolver.update(ContentUris.withAppendedId(table, row.rowId), values, null, null)
            }
            changed++
        }
        rows.values.forEach { context.contentResolver.delete(ContentUris.withAppendedId(table, it.rowId), null, null) }
        if (changed + rows.size > 0) Log.i(TAG, "$changed set, ${rows.size} removed")
    }

    @RequiresApi(26)
    private fun values(context: Context, item: LibraryItem, watchedAt: Long) = ContentValues().apply {
        val videoId = item.state.videoId?.takeIf { it.isNotBlank() }
        val position = item.state.timeOffset
        val movie = item.type == "movie"
        // The core starts the next episode at 1 ms.
        val begun = position > 1_000
        put(
            TvContract.WatchNextPrograms.COLUMN_TYPE,
            when {
                movie -> TvContract.WatchNextPrograms.TYPE_MOVIE
                item.type == "series" -> TvContract.WatchNextPrograms.TYPE_TV_EPISODE
                else -> TvContract.WatchNextPrograms.TYPE_CLIP
            },
        )
        put(
            TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
            when {
                begun -> TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                item.notifications.toInt() > 0 -> TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEW
                else -> TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
            },
        )
        put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, watchedAt)
        put(TvContract.WatchNextPrograms.COLUMN_TITLE, item.name)
        put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, item.id)
        put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, intentFor(context, item, videoId).toUri(Intent.URI_INTENT_SCHEME))
        put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, if (begun) position.toInt() else 0)
        put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, if (begun) item.state.duration.toInt() else 0)
        EpisodeId.parse(videoId)?.let { episode ->
            episode.season?.let { put(TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, it.toString()) }
            put(TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, episode.episode.toString())
        }
        val wide = if (item.id.startsWith("tt")) "https://images.metahub.space/background/medium/${item.id}/img" else null
        put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, wide ?: item.poster.orEmpty())
        put(
            TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
            if (wide != null) TvContract.WatchNextPrograms.ASPECT_RATIO_16_9 else TvContract.WatchNextPrograms.ASPECT_RATIO_2_3,
        )
    }
}
