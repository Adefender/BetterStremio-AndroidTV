package io.betterstremio.tv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.stremio.core.Field
import com.stremio.core.models.CatalogsWithExtra
import com.stremio.core.models.ContinueWatchingPreview
import com.stremio.core.models.LoadablePage
import io.betterstremio.tv.core.AccountSync
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.CalendarSources
import io.betterstremio.tv.core.Cinemeta
import io.betterstremio.tv.core.CoreBoardCatalog
import io.betterstremio.tv.core.HomeLayoutState
import io.betterstremio.tv.core.HomeRowSpec
import io.betterstremio.tv.core.HomeRows
import io.betterstremio.tv.core.RowShape
import io.betterstremio.tv.core.RowView
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.rememberCoreState
import kotlinx.coroutines.delay

/** Items a row shows, or null while its catalog loads. */
private data class RowContent(val tiles: List<Tile>?, val failed: Boolean)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen() {
    val nav = navigator()
    val board by rememberCoreState(Field.BOARD) { StremioCore.get(it, CatalogsWithExtra) }
    val continueWatching by rememberCoreState(Field.CONTINUE_WATCHING_PREVIEW) { StremioCore.get(it, ContinueWatchingPreview) }
    val prefs by AccountSync.prefs.collectAsState()

    LaunchedEffect(Unit) { Actions.loadBoard() }

    val layout = remember(prefs) { HomeLayoutState.parse(prefs.betterStremio[HomeLayoutState.STORAGE_KEY]) }
    val catalogs = board?.catalogs.orEmpty()
    val coreCatalogs = remember(catalogs) {
        catalogs.mapIndexedNotNull { index, catalog ->
            val page = catalog.pages.firstOrNull() ?: return@mapIndexedNotNull null
            CoreBoardCatalog(index, page.request?.base.orEmpty(), page.addonId.orEmpty(), page.catalogType.orEmpty(), page.catalogId.orEmpty(), page.catalogName.orEmpty())
        }
    }
    val cwItems = continueWatching?.libraryItems.orEmpty()
    val rows = remember(layout, prefs, coreCatalogs, cwItems.isNotEmpty()) {
        HomeRows.build(layout, prefs, coreCatalogs, cwItems.isNotEmpty(), "Continue Watching")
    }

    // Home rows chosen for Calendar: remember the titles they list.
    LaunchedEffect(rows, catalogs) {
        val loaded = rows.filterIsInstance<HomeRowSpec.Catalog>().filter { it.inCalendar }.mapNotNull { row ->
            val pages = catalogs.getOrNull(row.boardIndex)?.pages ?: return@mapNotNull null
            val ids = pages.flatMap { it.ready?.metaItems.orEmpty() }.map { it.id }.filter { it.startsWith("tt") }
            if (ids.isEmpty()) null else row.key to (row.title to ids)
        }.toMap()
        CalendarSources.sync(rows.filterIsInstance<HomeRowSpec.Catalog>().filter { it.inCalendar }.map { it.key }, loaded)
    }

    var focused by remember { mutableStateOf<Tile?>(null) }
    var hero by remember { mutableStateOf<Tile?>(null) }
    LaunchedEffect(focused) {
        val tile = focused ?: return@LaunchedEffect
        delay(250)
        hero = tile
        if (tile.description == null) {
            Cinemeta.summary(tile.type, tile.id)?.let { meta ->
                if (hero?.id == tile.id) {
                    hero = tile.copy(
                        description = meta.description,
                        releaseInfo = tile.releaseInfo ?: meta.releaseInfo,
                        runtime = tile.runtime ?: meta.runtime,
                        rating = tile.rating ?: meta.rating,
                        genres = tile.genres.ifEmpty { meta.genres },
                        cast = tile.cast.ifEmpty { meta.cast },
                        background = meta.background ?: tile.background,
                    )
                }
            }
        }
    }

    val open: (Tile) -> Unit = { tile -> nav.push(Screen.Details(tile.type, tile.id, tile.videoId)) }

    Box(Modifier.fillMaxSize()) {
        Backdrop(
            hero?.background,
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.62f),
        )
        HeroInfo(hero, Modifier.padding(start = 48.dp, top = 28.dp, end = 400.dp))

        if (board == null) {
            CenteredMessage("Loading…")
        } else if (rows.isEmpty()) {
            CenteredMessage("No catalogs yet. Install add-ons with catalogs, or check your connection.")
        }

        val listState = rememberLazyListState()
        val density = LocalDensity.current
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember { StartAlignedBringIntoView(with(density) { 0.dp.toPx() }) }) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 212.dp),
                contentPadding = PaddingValues(bottom = 260.dp),
            ) {
                itemsIndexed(rows, key = { _, row -> row.key }) { _, row ->
                    val content = when (row) {
                        is HomeRowSpec.ContinueWatching -> RowContent(cwItems.map { it.toTile() }, false)
                        is HomeRowSpec.Catalog -> {
                            val pages = catalogs.getOrNull(row.boardIndex)?.pages.orEmpty()
                            LaunchedEffect(row.boardIndex, pages.firstOrNull()?.content == null) {
                                if (pages.firstOrNull()?.content == null) Actions.loadBoardRange(row.boardIndex, row.boardIndex)
                            }
                            pageContent(pages)
                        }
                    }
                    HomeRow(row, content, onFocused = { focused = it }, onOpen = open)
                }
            }
        }
    }
}

private fun pageContent(pages: List<LoadablePage>): RowContent {
    val first = pages.firstOrNull() ?: return RowContent(null, true)
    if (first.error != null) return RowContent(null, true)
    if (first.ready == null) return RowContent(null, false)
    return RowContent(pages.flatMap { it.ready?.metaItems.orEmpty() }.map { it.toTile() }, false)
}

@Composable
private fun HomeRow(row: HomeRowSpec, content: RowContent, onFocused: (Tile) -> Unit, onOpen: (Tile) -> Unit) {
    val layout = row.layout
    if (content.failed) return
    val tiles = content.tiles
    if (tiles != null && tiles.isEmpty()) return
    val shape = if (layout.view == RowView.FEATURED) RowShape.LANDSCAPE else layout.shape
    val width: Dp = cardWidth(layout.size, if (shape == RowShape.AUTO) (tiles?.firstOrNull()?.shape ?: RowShape.POSTER) else shape)

    Column(Modifier.padding(bottom = 18.dp)) {
        Text(row.title, style = Type.rowTitle, modifier = Modifier.padding(start = 48.dp, bottom = 12.dp))
        if (tiles == null) {
            PlaceholderRow(width, shape)
            return@Column
        }
        if (layout.view == RowView.GRID) {
            val perLine = 6
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                tiles.take(perLine * layout.lines).chunked(perLine).forEach { line ->
                    Row(Modifier.padding(start = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        line.forEach { tile ->
                            TileCard(tile, width, shape, onClick = { onOpen(tile) }, onFocused = { onFocused(tile) })
                        }
                    }
                }
            }
        } else {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalBringIntoViewSpec provides remember { StartAlignedBringIntoView(with(density) { 48.dp.toPx() }) }) {
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(tiles, key = { it.id }) { tile ->
                        TileCard(tile, width, shape, onClick = { onOpen(tile) }, onFocused = { onFocused(tile) })
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceholderRow(width: Dp, shape: RowShape) {
    Row(Modifier.padding(start = 48.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(6) {
            Box(
                Modifier
                    .width(width)
                    .height(width / (if (shape == RowShape.AUTO) RowShape.POSTER else shape).aspect())
                    .background(Palette.surface, CardShape),
            )
        }
    }
    Spacer(Modifier.height(0.dp))
}
