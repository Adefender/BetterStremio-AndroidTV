package io.betterstremio.tv.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.stremio.core.Field
import io.betterstremio.tv.core.AccountSync
import io.betterstremio.tv.core.LibItem
import io.betterstremio.tv.core.LibraryStore
import io.betterstremio.tv.core.RowShape
import io.betterstremio.tv.core.StremioCore
import java.text.Normalizer

// Search, sort and filter as BetterStremio's web Library (src/routes/Library/useLibraryView.ts).

private val SORTS = listOf(
    "lastwatched" to "Last watched",
    "added" to "Recently added",
    "newepisode" to "Newest episode",
    "name" to "A–Z",
    "namedesc" to "Z–A",
    "timeswatched" to "Times watched",
    "progress" to "Progress",
)

private val FILTERS = listOf(
    "all" to "All",
    "newvideos" to "New episodes",
    "inprogress" to "In progress",
    "unwatched" to "Not watched",
    "watched" to "Watched",
)

private val TYPES = listOf(null to "All types", "movie" to "Movies", "series" to "Series", "anime" to "Anime", "other" to "Other")

private const val SORT_KEY = "betterstremio.librarySort"
private const val FILTER_KEY = "betterstremio.libraryFilter"

private fun localPrefs(context: Context) = context.getSharedPreferences("library-view", Context.MODE_PRIVATE)

private fun normalize(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "")
    .lowercase()
    .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
    .trim()

private val nameOrder = compareBy<LibItem, String>(String.CASE_INSENSITIVE_ORDER) { it.name }

@Composable
fun LibraryScreen() {
    val nav = navigator()
    val context = LocalContext.current
    val prefs by AccountSync.prefs.collectAsState()
    val libraryVersion by StremioCore.libraryStamp.collectAsState()

    val stored = localPrefs(context)
    var sort by rememberSaveable { mutableStateOf(stored.getString(SORT_KEY, null) ?: prefs.betterStremio[SORT_KEY] ?: "lastwatched") }
    var filter by rememberSaveable { mutableStateOf(stored.getString(FILTER_KEY, null) ?: prefs.betterStremio[FILTER_KEY] ?: "all") }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<String?>(null) }

    val focusMemory = rememberFocusMemory()
    var items by remember { mutableStateOf<List<LibItem>?>(null) }
    var notifications by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(libraryVersion) {
        items = LibraryStore.readAll(context).filter { !it.removed && !it.temp }
        notifications = LibraryStore.readNotifications(context)
    }

    val shown = remember(items, sort, filter, type, query, notifications) {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        (items ?: emptyList())
            .filter { type == null || it.type == type || (type == "other" && it.type !in listOf("movie", "series", "anime")) }
            .filter {
                when (filter) {
                    "newvideos" -> (notifications[it.id] ?: 0) > 0
                    "inprogress" -> it.inProgress
                    "unwatched" -> !it.hasWatched && !it.inProgress
                    "watched" -> it.hasWatched
                    else -> true
                }
            }
            .filter { item -> words.isEmpty() || normalize(item.name).let { name -> words.all { it in name } } }
            .sortedWith(
                when (sort) {
                    "added" -> compareByDescending { it.ctime }
                    "newepisode" -> compareByDescending { it.lastVidReleased }
                    "name" -> nameOrder
                    "namedesc" -> nameOrder.reversed()
                    "timeswatched" -> compareByDescending { it.timesWatched }
                    "progress" -> compareByDescending { it.progress }
                    else -> compareByDescending { it.lastWatched }
                },
            )
    }

    focusMemory.Restore(shown.isNotEmpty())
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(start = 48.dp, top = 28.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PageTitle("Library")
                Spacer(Modifier.width(12.dp))
                ChipButton(if (query.isBlank()) "Search" else "“$query”", onClick = { searching = true }, icon = Icons.Outlined.Search)
                ChipButton(TYPES.first { it.first == type }.second, onClick = { menu = "type" }, icon = Icons.Outlined.FilterList)
                ChipButton(SORTS.first { it.first == sort }.second, onClick = { menu = "sort" }, icon = Icons.Outlined.Sort)
                ChipButton(FILTERS.first { it.first == filter }.second, onClick = { menu = "filter" })
                Text("${shown.size} of ${items?.size ?: 0}", style = Type.meta, modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
            when {
                items == null -> CenteredMessage("Loading…")
                shown.isEmpty() -> CenteredMessage(if (items!!.isEmpty()) "Your library is empty. Add titles from their details page." else "Nothing matches.")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(126.dp),
                    modifier = Modifier.fillMaxSize().focusRestorer(),
                    contentPadding = PaddingValues(top = 12.dp, end = 48.dp, bottom = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(shown, key = { it.id }) { item ->
                        val tile = Tile(
                            id = item.id,
                            type = item.type,
                            name = item.name,
                            poster = item.poster ?: metahubPoster(item.id),
                            background = metahubBackground(item.id),
                            progress = item.progress.takeIf { it > 0f && it < 1f },
                            watched = item.hasWatched && item.type == "movie",
                            newVideos = notifications[item.id] ?: 0,
                            videoId = item.videoId,
                        )
                        TileCard(
                            tile, 126.dp, RowShape.POSTER, onClick = { nav.push(Screen.Details(item.type, item.id, item.videoId)) }, showTitle = true,
                            modifier = Modifier.focusMemory(focusMemory, item.id, item == shown.first()),
                        )
                    }
                }
            }
        }

        if (searching) {
            TextEntryDialog(
                title = "Search your library",
                initial = query,
                onDone = { query = it; searching = false },
                onDismiss = { searching = false },
            )
        }
        when (menu) {
            "sort" -> OptionsDialog("Sort by", SORTS, sort, onPick = {
                sort = it
                localPrefs(context).edit().putString(SORT_KEY, it).apply()
                menu = null
            }, onDismiss = { menu = null })
            "filter" -> OptionsDialog("Show", FILTERS, filter, onPick = {
                filter = it
                localPrefs(context).edit().putString(FILTER_KEY, it).apply()
                menu = null
            }, onDismiss = { menu = null })
            "type" -> OptionsDialog("Type", TYPES.map { (it.first ?: "") to it.second }, type ?: "", onPick = {
                type = it.ifEmpty { null }
                menu = null
            }, onDismiss = { menu = null })
        }
    }
}
