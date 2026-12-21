package io.betterstremio.tv.ui

import android.content.Context
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.stremio.core.Field
import com.stremio.core.models.CatalogWithFilters
import com.stremio.core.models.CatalogsWithExtra
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.HomeRows
import io.betterstremio.tv.core.RowShape
import io.betterstremio.tv.core.RowSize
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.rememberCoreState
import org.json.JSONArray

private const val HISTORY_KEY = "history"

private fun searchPrefs(context: Context) = context.getSharedPreferences("search", Context.MODE_PRIVATE)

private fun readHistory(context: Context): List<String> = runCatching {
    val array = JSONArray(searchPrefs(context).getString(HISTORY_KEY, "[]"))
    (0 until array.length()).map { array.optString(it) }
}.getOrDefault(emptyList())

private fun addHistory(context: Context, query: String) {
    val next = (listOf(query) + readHistory(context).filter { !it.equals(query, ignoreCase = true) }).take(20)
    searchPrefs(context).edit().putString(HISTORY_KEY, JSONArray(next).toString()).apply()
}

@Composable
fun SearchScreen() {
    val context = LocalContext.current
    val nav = navigator()
    var query by rememberSaveable { mutableStateOf("") }
    var typing by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(readHistory(context)) }
    val search by rememberCoreState(Field.SEARCH, keep = true) { StremioCore.get(it, CatalogsWithExtra) }
    val boxFocus = remember { FocusRequester() }

    fun run(text: String) {
        query = text
        if (text.isBlank()) return
        addHistory(context, text)
        history = readHistory(context)
        Actions.search(text)
        Actions.loadSearchRange(0, 30)
    }

    Column(Modifier.fillMaxSize().padding(start = 48.dp, top = 24.dp)) {
        ChipButton(
            if (query.isBlank()) "You can search anything…" else query,
            onClick = { typing = true },
            icon = Icons.Outlined.Search,
            modifier = Modifier.width(620.dp).focusRequester(boxFocus),
        )
        Spacer(Modifier.height(18.dp))
        val catalogs = search?.catalogs.orEmpty().takeIf { query.isNotBlank() && search?.selected?.extra?.firstOrNull()?.value == query }
        if (catalogs == null) {
            if (history.isNotEmpty()) {
                Text("History", style = Type.label.copy(color = Palette.textDim))
                Spacer(Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                    items(history) { entry -> ChipButton(entry, onClick = { run(entry) }, icon = Icons.Outlined.History) }
                    item {
                        Spacer(Modifier.height(8.dp))
                        ChipButton("Clear history", onClick = {
                            searchPrefs(context).edit().remove(HISTORY_KEY).apply()
                            history = emptyList()
                        })
                    }
                }
            }
        } else {
            val rows = catalogs.mapNotNull { catalog ->
                val first = catalog.pages.firstOrNull() ?: return@mapNotNull null
                val items = catalog.pages.flatMap { it.ready?.metaItems.orEmpty() }
                if (first.ready != null && items.isEmpty()) return@mapNotNull null
                if (first.error != null) return@mapNotNull null
                Triple(HomeRows.defaultTitle(first.catalogName.orEmpty(), first.catalogType.orEmpty()), items.map { it.toTile() }, first.loading != null)
            }
            if (rows.isEmpty()) CenteredMessage("Searching…")
            val density = LocalDensity.current
            CompositionLocalProvider(LocalBringIntoViewSpec provides remember { StartAlignedBringIntoView(0f) }) {
                LazyColumn(contentPadding = PaddingValues(bottom = 200.dp)) {
                    itemsIndexed(rows) { _, (title, tiles, loading) ->
                        Text(title, style = Type.rowTitle, modifier = Modifier.padding(bottom = 10.dp))
                        if (loading && tiles.isEmpty()) {
                            Text("Loading…", style = Type.meta, modifier = Modifier.padding(bottom = 24.dp))
                        } else {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides remember { StartAlignedBringIntoView(with(density) { 8.dp.toPx() }) }) {
                                LazyRow(
                                    modifier = Modifier.focusRestorer(),
                                    contentPadding = PaddingValues(end = 48.dp, top = 8.dp, bottom = 20.dp, start = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    items(tiles, key = { it.id }) { tile ->
                                        TileCard(tile, cardWidth(RowSize.MEDIUM, RowShape.POSTER), RowShape.AUTO, onClick = { nav.push(Screen.Details(tile.type, tile.id)) }, showTitle = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (typing) {
        TextEntryDialog("Search", query, placeholder = "Movie, series, actor…", onDone = { typing = false; run(it) }, onDismiss = { typing = false })
    }
    LaunchedEffect(Unit) { runCatching { boxFocus.requestFocus() } }
}

@Composable
fun DiscoverScreen() {
    val nav = navigator()
    val discover by rememberCoreState(Field.DISCOVER, keep = true) { StremioCore.get(it, CatalogWithFilters) }
    var menu by remember { mutableStateOf<String?>(null) }
    val focusMemory = rememberFocusMemory()
    LaunchedEffect(Unit) {
        if (StremioCore.get(Field.DISCOVER, CatalogWithFilters).selected == null) Actions.loadDiscover(Actions.DEFAULT_DISCOVER)
    }

    val selectable = discover?.selectable
    val types = selectable?.types.orEmpty()
    val catalogs = selectable?.catalogs.orEmpty()
    val extra = selectable?.extra.orEmpty().firstOrNull { it.name == "genre" } ?: selectable?.extra.orEmpty().firstOrNull { it.name != "skip" && it.name != "search" }
    val items = discover?.catalog?.pages.orEmpty().flatMap { it.ready?.metaItems.orEmpty() }.map { it.toTile() }
    val loading = discover?.catalog?.pages?.lastOrNull()?.loading != null
    focusMemory.Restore(items.isNotEmpty())

    Column(Modifier.fillMaxSize().padding(start = 48.dp, top = 24.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PageTitle("Discover")
            Spacer(Modifier.width(12.dp))
            ChipButton(types.firstOrNull { it.selected }?.type?.let { HomeRows.defaultTitle("", it) } ?: "Type", onClick = { menu = "type" })
            ChipButton(catalogs.firstOrNull { it.selected }?.name ?: "Catalog", onClick = { menu = "catalog" })
            if (extra != null) {
                ChipButton(extra.options.firstOrNull { it.selected }?.value ?: extra.name.replaceFirstChar { it.uppercase() }, onClick = { menu = "extra" })
            }
        }
        Spacer(Modifier.height(16.dp))
        when {
            discover == null || (items.isEmpty() && loading) -> CenteredMessage("Loading…")
            items.isEmpty() -> CenteredMessage(discover?.catalog?.pages?.firstOrNull()?.error?.message ?: "Nothing here.")
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(126.dp),
                modifier = Modifier.focusRestorer(),
                contentPadding = PaddingValues(top = 10.dp, end = 48.dp, bottom = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                itemsIndexed(items, key = { index, tile -> "$index:${tile.id}" }) { index, tile ->
                    if (index >= items.size - 12 && selectable?.nextPage != null && !loading) {
                        LaunchedEffect(items.size) { Actions.discoverNextPage() }
                    }
                    TileCard(
                        tile, 126.dp, RowShape.AUTO, onClick = { nav.push(Screen.Details(tile.type, tile.id)) }, showTitle = true,
                        modifier = Modifier.focusMemory(focusMemory, "$index:${tile.id}", index == 0),
                    )
                }
            }
        }
    }

    when (menu) {
        "type" -> OptionsDialog("Type", types.map { it.type to HomeRows.defaultTitle("", it.type) }, types.firstOrNull { it.selected }?.type ?: "", onPick = { pick ->
            types.firstOrNull { it.type == pick }?.let { Actions.loadDiscover(it.request) }
            menu = null
        }, onDismiss = { menu = null })
        "catalog" -> OptionsDialog("Catalog", catalogs.mapIndexed { i, c -> "$i" to c.name }, "${catalogs.indexOfFirst { it.selected }}", onPick = { pick ->
            catalogs.getOrNull(pick.toInt())?.let { Actions.loadDiscover(it.request) }
            menu = null
        }, onDismiss = { menu = null })
        "extra" -> if (extra != null) {
            OptionsDialog(extra.name.replaceFirstChar { it.uppercase() }, extra.options.mapIndexed { i, o -> "$i" to (o.value ?: "None") }, "${extra.options.indexOfFirst { it.selected }}", onPick = { pick ->
                extra.options.getOrNull(pick.toInt())?.let { Actions.loadDiscover(it.request) }
                menu = null
            }, onDismiss = { menu = null })
        }
    }
}
