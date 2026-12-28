package io.betterstremio.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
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
import io.betterstremio.tv.core.HomeLayoutState
import io.betterstremio.tv.core.HomeRowSpec
import io.betterstremio.tv.core.RowShape
import io.betterstremio.tv.core.RowView
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.rememberCoreState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Items a row shows, or null while its catalog loads. */
private data class RowContent(val tiles: List<Tile>?, val failed: Boolean)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen() {
    val nav = navigator()
    val board by rememberCoreState(Field.BOARD, keep = true) { StremioCore.get(it, CatalogsWithExtra) }
    val continueWatching by rememberCoreState(Field.CONTINUE_WATCHING_PREVIEW, keep = true) { StremioCore.get(it, ContinueWatchingPreview) }
    val prefs by AccountSync.prefs.collectAsState()

    LaunchedEffect(Unit) { Actions.loadBoard() }

    val layout = remember(prefs) { HomeLayoutState.parse(prefs.betterStremio[HomeLayoutState.STORAGE_KEY]) }
    val catalogs = board?.catalogs.orEmpty()
    val coreCatalogs = remember(catalogs) { board.coreCatalogs() }
    val cwItems = continueWatching?.libraryItems.orEmpty()
    val allRows = rememberHomeRows(layout, prefs, coreCatalogs, cwItems.isNotEmpty())
    val rows = remember(allRows) { allRows.filter { !it.hidden && (it.boardIndex != null || cwItems.isNotEmpty()) }.map { it.spec } }

    // Home rows chosen for Calendar: remember the titles they list.
    LaunchedEffect(rows, catalogs) {
        // Nothing is known yet while the board loads; syncing then would clear the saved titles.
        if (rows.none { it is HomeRowSpec.Catalog }) return@LaunchedEffect
        rows.filterIsInstance<HomeRowSpec.Catalog>()
            .filter { it.inCalendar && catalogs.getOrNull(it.boardIndex)?.pages?.firstOrNull()?.content == null }
            .forEach { Actions.loadBoardRange(it.boardIndex, it.boardIndex) }
        val loaded = rows.filterIsInstance<HomeRowSpec.Catalog>().filter { it.inCalendar }.mapNotNull { row ->
            val pages = catalogs.getOrNull(row.boardIndex)?.pages ?: return@mapNotNull null
            val ids = pages.flatMap { it.ready?.metaItems.orEmpty() }.map { it.id }.filter { it.startsWith("tt") }
            if (ids.isEmpty()) null else row.key to (row.title to ids)
        }.toMap()
        CalendarSources.sync(rows.filterIsInstance<HomeRowSpec.Catalog>().filter { it.inCalendar }.map { it.key }, loaded)
    }

    val focusMemory = rememberFocusMemory()
    // Only Hero reads this, so moving focus doesn't recompose the rows.
    val focused = remember { mutableStateOf<Tile?>(null) }
    val onFocused = remember { { tile: Tile -> focused.value = tile } }

    val context = LocalContext.current
    val spotlight = remember(layout, cwItems) { if (layout.spotlightContinueWatching && SpotlightSwitch.isOn(context)) cwItems.map { it.toTile() } else emptyList() }
    val hasSpotlight = spotlight.isNotEmpty()

    val firstRowLoaded = hasSpotlight || rows.firstOrNull()?.let { first ->
        when (first) {
            is HomeRowSpec.ContinueWatching -> cwItems.isNotEmpty()
            is HomeRowSpec.Catalog -> catalogs.getOrNull(first.boardIndex)?.pages?.firstOrNull()?.ready != null
        }
    } == true
    // Until the first key press, stay on the first card while synced rows arrive and reorder.
    val listState = rememberLazyListState()
    var moved by rememberSaveable { mutableStateOf(false) }
    val firstRowKey = if (hasSpotlight) SPOTLIGHT_KEY else rows.firstOrNull()?.key
    LaunchedEffect(firstRowKey) {
        if (!moved) {
            focusMemory.reset()
            listState.scrollToItem(0)
        }
    }
    var restoreKey by remember { mutableStateOf(firstRowKey) }
    if (!moved) restoreKey = firstRowKey
    focusMemory.Restore(firstRowLoaded, restoreKey, onMissing = { listState.scrollToItem(0) })

    // Spotlight and Featured rows fill the screen; for other rows the focused title shows on top.
    val firstIsLarge = hasSpotlight || rows.firstOrNull()?.layout?.view == RowView.FEATURED
    val position = remember { HomePosition() }
    // Only drawing reads the animation, so moving between rows doesn't recompose the page.
    val header = remember { Animatable(if (firstIsLarge) 0f else 1f) }
    LaunchedEffect(firstIsLarge) {
        if (!position.moved) {
            position.large = firstIsLarge
            header.snapTo(if (firstIsLarge) 0f else 1f)
        }
    }
    val scope = rememberCoroutineScope()
    val onRowFocused: (String, Int, Boolean) -> Unit = remember(listState) {
        { key, index, large ->
            if (position.large != large) scope.launch { header.animateTo(if (large) 0f else 1f, tween(260)) }
            position.large = large
            position.moved = true
            if (position.row != key) {
                position.row = key
                if (large) scope.launch { listState.alignTop(key, index) }
            }
        }
    }

    val watch: (Tile) -> Unit = remember(nav) { { tile -> nav.push(Screen.Details(tile.type, tile.id, tile.videoId, openStreams = true)) } }
    val open: (Tile) -> Unit = remember(nav) { { tile -> nav.push(Screen.Details(tile.type, tile.id, tile.videoId)) } }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            moved = true
            // The remote's menu key, where there is one.
            val menu = event.key == Key.Menu
            if (menu && event.type == KeyEventType.KeyUp) nav.push(Screen.CustomizeHome)
            menu
        },
    ) {
        Hero(focused, Modifier.graphicsLayer { alpha = header.value })

        if (board == null) {
            CenteredMessage("Loading…")
        } else if (rows.isEmpty()) {
            CenteredMessage("No catalogs yet. Install add-ons with catalogs, or check your connection.")
        }

        val density = LocalDensity.current
        // The focused row's cards line up under the hero, with the row title above them.
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember { RowBringIntoView(position, with(density) { (HEADER_HEIGHT + 46.dp).toPx() }) }) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    // Rows above the focused one end at the header.
                    .drawWithContent { clipRect(top = HEADER_HEIGHT.toPx() * header.value) { this@drawWithContent.drawContent() } },
                contentPadding = PaddingValues(top = if (firstIsLarge) 0.dp else HEADER_HEIGHT, bottom = 320.dp),
            ) {
                if (hasSpotlight) {
                    item(key = SPOTLIGHT_KEY) {
                        Box(Modifier.onFocusChanged { if (it.hasFocus) onRowFocused(SPOTLIGHT_KEY, 0, true) }) {
                            Spotlight(spotlight, active = position.onSpotlight, focusMemory, onWatch = watch, onDetails = open)
                        }
                    }
                }
                itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                    val content = when (row) {
                        is HomeRowSpec.ContinueWatching -> remember(cwItems) { RowContent(cwItems.map { it.toTile().copy(watched = false) }, false) }
                        is HomeRowSpec.Catalog -> {
                            val pages = catalogs.getOrNull(row.boardIndex)?.pages.orEmpty()
                            LaunchedEffect(row.boardIndex, pages.firstOrNull()?.content == null) {
                                if (pages.firstOrNull()?.content == null) Actions.loadBoardRange(row.boardIndex, row.boardIndex)
                            }
                            remember(pages) { pageContent(pages) }
                        }
                    }
                    val large = row.layout.view == RowView.FEATURED
                    Box(Modifier.onFocusChanged { if (it.hasFocus) onRowFocused(row.key, if (hasSpotlight) index + 1 else index, large) }) {
                        HomeRow(row, content, onFocused = onFocused, onOpen = open, onWatch = watch, focusMemory = focusMemory, isFirstRow = !hasSpotlight && row == rows.firstOrNull())
                    }
                }
                if (board != null) {
                    item(key = CUSTOMIZE_KEY) {
                        Box(Modifier.padding(start = 48.dp, top = 8.dp).onFocusChanged { if (it.hasFocus) onRowFocused(CUSTOMIZE_KEY, rows.size + (if (hasSpotlight) 1 else 0), false) }) {
                            ChipButton("Customize Home", onClick = { nav.push(Screen.CustomizeHome) }, icon = Icons.Outlined.Tune, modifier = Modifier.focusMemory(focusMemory, CUSTOMIZE_KEY, rows.isEmpty()))
                        }
                    }
                }
            }
        }
    }
}

private const val SPOTLIGHT_KEY = "spotlight"
private const val CUSTOMIZE_KEY = "customize"

/** The part of the screen that shows the focused title, above ordinary rows. */
private val HEADER_HEIGHT = 196.dp

/** The page beside the rail, without its margins. */
private val GRID_WIDTH = 808.dp

/** Which row has focus. */
private class HomePosition {
    var row: String? = null
        set(value) {
            field = value
            onSpotlight = value == SPOTLIGHT_KEY
        }
    var large = false
    var moved = false

    /** The only part that composition follows. */
    var onSpotlight by mutableStateOf(true)
        private set
}

/** Lines ordinary rows up under the header; large ones are placed by [alignTop] as a whole. */
@OptIn(ExperimentalFoundationApi::class)
private class RowBringIntoView(private val position: HomePosition, private val rowOffset: Float) : BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 220)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = if (position.large) 0f else offset - rowOffset
}

private suspend fun LazyListState.alignTop(key: String, index: Int) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    // A row just above or below the screen has focus before it counts as visible.
    if (item == null) animateScrollToItem(index) else animateScrollBy(item.offset.toFloat(), tween(260))
}

/** The focused title's details over its backdrop. */
@Composable
private fun Hero(focusedTile: State<Tile?>, modifier: Modifier = Modifier) {
    var hero by remember { mutableStateOf<Tile?>(null) }
    LaunchedEffect(focusedTile.value) {
        val tile = focusedTile.value ?: return@LaunchedEffect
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

    Box(modifier.fillMaxSize()) {
        Backdrop(
            hero?.background,
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.62f),
            fallback = hero?.poster,
        )
        HeroInfo(hero, Modifier.padding(start = 48.dp, top = 28.dp, end = 400.dp))
    }
}

private fun pageContent(pages: List<LoadablePage>): RowContent {
    val first = pages.firstOrNull() ?: return RowContent(null, true)
    if (first.error != null) return RowContent(null, true)
    if (first.ready == null) return RowContent(null, false)
    return RowContent(pages.flatMap { it.ready?.metaItems.orEmpty() }.map { it.toTile() }, false)
}

@Composable
private fun HomeRow(
    row: HomeRowSpec,
    content: RowContent,
    onFocused: (Tile) -> Unit,
    onOpen: (Tile) -> Unit,
    onWatch: (Tile) -> Unit,
    focusMemory: FocusMemory,
    isFirstRow: Boolean,
) {
    val layout = row.layout
    if (content.failed) return
    val tiles = content.tiles
    if (tiles != null && tiles.isEmpty()) return
    if (layout.view == RowView.FEATURED && tiles != null) {
        FeaturedRow(row.title, row.key, tiles, isFirstRow, focusMemory, onOpen, onWatch)
        return
    }
    val shape = layout.shape
    val width: Dp = cardWidth(layout.size, if (shape == RowShape.AUTO) (tiles?.firstOrNull()?.shape ?: RowShape.POSTER) else shape)

    Column(Modifier.padding(bottom = 18.dp)) {
        Text(row.title, style = Type.rowTitle, modifier = Modifier.padding(start = 48.dp, bottom = 12.dp))
        if (tiles == null) {
            PlaceholderRow(width, shape)
            return@Column
        }
        if (layout.view == RowView.GRID) {
            // Cards of about the chosen size that fill the width next to the rail, as on the web.
            val gap = 16.dp
            val perLine = ((GRID_WIDTH + gap) / (width + gap)).roundToInt().coerceAtLeast(2)
            val cardWidth = (GRID_WIDTH - gap * (perLine - 1)) / perLine
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                tiles.take(perLine * layout.lines).chunked(perLine).forEach { line ->
                    Row(Modifier.padding(start = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        line.forEach { tile ->
                            TileCard(
                                tile, cardWidth, shape, onClick = { onOpen(tile) }, onFocused = { onFocused(tile) },
                                modifier = Modifier.focusMemory(focusMemory, "${row.key}|${tile.id}", isFirstRow && tile == tiles.first()),
                            )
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
                        TileCard(
                            tile, width, shape, onClick = { onOpen(tile) }, onFocused = { onFocused(tile) },
                            modifier = Modifier.focusMemory(focusMemory, "${row.key}|${tile.id}", isFirstRow && tile == tiles.first()),
                        )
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
