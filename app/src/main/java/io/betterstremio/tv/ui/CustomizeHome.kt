package io.betterstremio.tv.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.stremio.core.Field
import com.stremio.core.models.CatalogsWithExtra
import com.stremio.core.models.ContinueWatchingPreview
import io.betterstremio.tv.core.AccountPrefs
import io.betterstremio.tv.core.AccountSync
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.CoreBoardCatalog
import io.betterstremio.tv.core.HomeEdits
import io.betterstremio.tv.core.HomeLayoutState
import io.betterstremio.tv.core.HomeRowInfo
import io.betterstremio.tv.core.HomeRows
import io.betterstremio.tv.core.RowLayout
import io.betterstremio.tv.core.RowShape
import io.betterstremio.tv.core.RowSize
import io.betterstremio.tv.core.RowView
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.rememberCoreState

/** Spotlight on or off, on this TV: the web app's own switch isn't synced either. */
object SpotlightSwitch {
    private fun prefs(context: Context) = context.getSharedPreferences("home", Context.MODE_PRIVATE)
    fun isOn(context: Context) = prefs(context).getBoolean("spotlight", true)
    fun set(context: Context, on: Boolean) = prefs(context).edit().putBoolean("spotlight", on).apply()
}

fun CatalogsWithExtra?.coreCatalogs(): List<CoreBoardCatalog> = this?.catalogs.orEmpty().mapIndexedNotNull { index, catalog ->
    val page = catalog.pages.firstOrNull() ?: return@mapIndexedNotNull null
    CoreBoardCatalog(index, page.request?.base.orEmpty(), page.addonId.orEmpty(), page.catalogType.orEmpty(), page.catalogId.orEmpty(), page.catalogName.orEmpty())
}

/** Home's rows from the board and the synced layout, hidden ones included. */
@Composable
fun rememberHomeRows(layout: HomeLayoutState, prefs: AccountPrefs, coreCatalogs: List<CoreBoardCatalog>, hasContinueWatching: Boolean): List<HomeRowInfo> =
    remember(layout, prefs, coreCatalogs, hasContinueWatching) { HomeRows.all(layout, prefs, coreCatalogs, hasContinueWatching, "Continue Watching") }

private const val SPOTLIGHT = "spotlight"
private const val RESET = "reset"

private val VIEWS = listOf(RowView.ROW to "Row", RowView.GRID to "Grid", RowView.FEATURED to "Featured")
private val SIZES = listOf(RowSize.SMALL to "Small", RowSize.MEDIUM to "Medium", RowSize.LARGE to "Large")
private val SHAPES = listOf(RowShape.AUTO to "Automatic", RowShape.POSTER to "Poster", RowShape.LANDSCAPE to "Wide", RowShape.SQUARE to "Square")

private fun <T> List<Pair<T, String>>.nameOf(value: T) = first { it.first == value }.second
private fun <T> List<Pair<T, String>>.step(value: T, step: Int) = this[(indexOfFirst { it.first == value } + step + size) % size].first

/** The web app's "Customize home screen" for the remote: rows on the left, the chosen row's settings on the right. */
@Composable
fun CustomizeHomeScreen() {
    val nav = navigator()
    val context = LocalContext.current
    val board by rememberCoreState(Field.BOARD, keep = true) { StremioCore.get(it, CatalogsWithExtra) }
    val continueWatching by rememberCoreState(Field.CONTINUE_WATCHING_PREVIEW, keep = true) { StremioCore.get(it, ContinueWatchingPreview) }
    val prefs by AccountSync.prefs.collectAsState()
    val saveFailed by AccountSync.saveFailed.collectAsState()
    LaunchedEffect(Unit) { if (board == null) Actions.loadBoard() }

    val layout = remember(prefs) { HomeLayoutState.parse(prefs.betterStremio[HomeLayoutState.STORAGE_KEY]) }
    val catalogs = board?.catalogs.orEmpty()
    val coreCatalogs = remember(catalogs) { board.coreCatalogs() }
    val rows = rememberHomeRows(layout, prefs, coreCatalogs, continueWatching?.libraryItems.orEmpty().isNotEmpty())
    var spotlightOn by remember { mutableStateOf(SpotlightSwitch.isOn(context)) }

    var selected by remember { mutableStateOf(SPOTLIGHT) }
    // While a row is being moved: its key and the order so far, saved when it is put down.
    var moving by remember { mutableStateOf<String?>(null) }
    var movingOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    var inOptions by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    // Not saved: the screen always opens at the top, where focus starts.
    val listState = remember { LazyListState() }
    val optionsFocus = remember { FocusRequester() }
    val rowFocus = remember { mutableMapOf<String, FocusRequester>() }
    fun focusOf(key: String) = rowFocus.getOrPut(key) { FocusRequester() }

    val shown = if (moving == null) rows else movingOrder.mapNotNull { key -> rows.firstOrNull { it.key == key } }

    fun drop() {
        val key = moving ?: return
        if (movingOrder != rows.map { it.key }) HomeEdits.move(movingOrder, key)
        moving = null
    }
    BackHandler(enabled = inOptions && moving == null) { runCatching { focusOf(selected).requestFocus() } }

    LaunchedEffect(moving) { if (moving != null) runCatching { focusOf(moving!!).requestFocus() } }
    // Keeps the row being moved in the middle of the list.
    LaunchedEffect(movingOrder) {
        val key = moving ?: return@LaunchedEffect
        listState.animateScrollToItem((movingOrder.indexOf(key) + 1 - 3).coerceAtLeast(0))
    }

    Row(Modifier.fillMaxSize().background(Palette.background).padding(start = 48.dp, top = 28.dp, end = 40.dp)) {
        Column(Modifier.weight(1f)) {
            PageTitle("Customize Home")
            Text(
                when {
                    moving != null -> "Up and Down move the row. Press OK to put it down."
                    saveFailed -> "Not saved to your account yet. Trying again in a few minutes."
                    else -> "Pick a row and press OK to change it. Changes also show in BetterStremio on your computer."
                },
                style = Type.meta.copy(color = if (moving != null) Palette.accentSoft else if (saveFailed) Color(0xFFFFB74D) else Palette.textDim),
            )
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxHeight().focusGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(start = 4.dp, top = 4.dp, end = 24.dp, bottom = 40.dp),
            ) {
                item(key = SPOTLIGHT) {
                    ListEntry(
                        "Spotlight", spotlightSummary(spotlightOn, layout), selected == SPOTLIGHT, dimmed = !(spotlightOn && layout.spotlightContinueWatching),
                        modifier = Modifier.focusRequester(focusOf(SPOTLIGHT)), onFocused = { selected = SPOTLIGHT }, onClick = { optionsFocus.requestFocus() },
                    )
                }
                items(shown, key = { it.key }) { row ->
                    val isMoving = moving == row.key
                    ListEntry(
                        row.title, summary(row), selected == row.key, dimmed = row.hidden, moving = isMoving,
                        icons = listOfNotNull(Icons.Outlined.CalendarMonth.takeIf { row.inCalendar }, Icons.Outlined.VisibilityOff.takeIf { row.hidden }),
                        modifier = Modifier
                            .animateItem()
                            .focusRequester(focusOf(row.key))
                            .onPreviewKeyEvent { event ->
                                if (moving != row.key) return@onPreviewKeyEvent false
                                if (event.type == KeyEventType.KeyDown) {
                                    val at = movingOrder.indexOf(row.key)
                                    val to = when (event.key) {
                                        Key.DirectionUp -> at - 1
                                        Key.DirectionDown -> at + 1
                                        else -> at
                                    }
                                    if (to != at && to in movingOrder.indices) {
                                        movingOrder = movingOrder.toMutableList().apply { add(to, removeAt(at)) }
                                    }
                                } else if (event.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back)) {
                                    // On release, or the row would take the release as a click.
                                    drop()
                                }
                                true
                            },
                        onFocused = { if (moving == null) selected = row.key },
                        onClick = { optionsFocus.requestFocus() },
                    )
                }
                item(key = RESET) {
                    ListEntry(
                        "Reset", "Card styles, Spotlight and Calendar rows back to standard", selected == RESET,
                        modifier = Modifier.focusRequester(focusOf(RESET)), onFocused = { selected = RESET }, onClick = { confirmReset = true },
                    )
                }
            }
        }

        Column(
            Modifier
                .width(340.dp)
                .padding(top = 58.dp)
                .background(Palette.surface, RoundedCornerShape(14.dp))
                .onFocusChanged { inOptions = it.hasFocus }
                .focusGroup()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val row = rows.firstOrNull { it.key == selected }
            when {
                selected == SPOTLIGHT -> {
                    PanelTitle("Spotlight")
                    val on = spotlightOn && layout.spotlightContinueWatching
                    Stepper("Show on this TV", if (on) "On" else "Off", Modifier.focusRequester(optionsFocus)) {
                        if (!on && !layout.spotlightContinueWatching) HomeEdits.setSpotlightContinueWatching()
                        spotlightOn = !on
                        SpotlightSwitch.set(context, !on)
                    }
                    PanelNote("The large rotating banner on top of Home. It shows what you are watching.")
                    if (!layout.spotlightContinueWatching) PanelNote("On your computer it shows catalogs, which the TV can't do. Turning it on here changes it to Continue Watching there too.")
                }
                selected == RESET -> {
                    PanelTitle("Reset")
                    PanelNote("Also resets these on your computer. The order, names and hidden rows kept by Stremio stay.")
                }
                row != null -> {
                    PanelTitle(row.title)
                    Stepper("Move row", "Press OK", Modifier.focusRequester(optionsFocus), onReset = {
                        movingOrder = rows.map { it.key }
                        moving = row.key
                    }) {}
                    Stepper("Show on Home", if (row.hidden) "No" else "Yes") { HomeEdits.setHidden(row.key, !row.hidden) }
                    Stepper("Name", row.title, onReset = { renaming = true }) {}
                    // As on the web, a hidden row has no card settings.
                    if (!row.hidden) {
                        fun set(next: RowLayout) = HomeEdits.setLayout(row.key, next)
                        Stepper("Layout", VIEWS.nameOf(row.layout.view)) { set(row.layout.copy(view = VIEWS.step(row.layout.view, it))) }
                        if (row.layout.view != RowView.FEATURED) {
                            Stepper("Card size", SIZES.nameOf(row.layout.size)) { set(row.layout.copy(size = SIZES.step(row.layout.size, it))) }
                            Stepper("Card shape", SHAPES.nameOf(row.layout.shape)) { set(row.layout.copy(shape = SHAPES.step(row.layout.shape, it))) }
                        }
                        if (row.layout.view == RowView.GRID) {
                            Stepper("Lines", "${row.layout.lines}") { set(row.layout.copy(lines = (row.layout.lines - 1 + it + 4) % 4 + 1)) }
                        }
                    }
                    if (row.boardIndex != null) {
                        Stepper("Titles in Calendar", if (row.inCalendar) "Yes" else "No") { HomeEdits.setInCalendar(row.key, !row.inCalendar) }
                    }
                }
            }
        }
    }

    val renamed = rows.firstOrNull { it.key == selected }
    if (renaming && renamed != null) {
        TextEntryDialog(
            "Row name", renamed.title, placeholder = renamed.defaultTitle, imeAction = ImeAction.Done,
            onDone = {
                HomeEdits.setTitle(renamed.key, it.takeIf { name -> name != renamed.defaultTitle })
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
    if (confirmReset) {
        DialogCard("Reset the Home layout?", onDismiss = { confirmReset = false }) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton("Reset", onClick = { HomeEdits.reset(); confirmReset = false })
                ChipButton("Cancel", onClick = { confirmReset = false })
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focusOf(SPOTLIGHT).requestFocus() } }
}

private fun spotlightSummary(on: Boolean, layout: HomeLayoutState) = when {
    !layout.spotlightContinueWatching -> "Not on the TV: set to catalogs"
    on -> "Continue Watching"
    else -> "Off on this TV"
}

private fun summary(row: HomeRowInfo): String = when {
    row.hidden -> "Hidden"
    row.layout.view == RowView.FEATURED -> "Featured"
    else -> listOfNotNull(
        VIEWS.nameOf(row.layout.view),
        "${SIZES.nameOf(row.layout.size).lowercase()} cards",
        SHAPES.nameOf(row.layout.shape).lowercase().takeIf { row.layout.shape != RowShape.AUTO },
        "${row.layout.lines} lines".takeIf { row.layout.view == RowView.GRID },
    ).joinToString(" · ")
}

@Composable
private fun PanelTitle(text: String) {
    Text(text, style = Type.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp))
}

@Composable
private fun PanelNote(text: String) {
    Text(text, style = Type.small, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
}

@Composable
private fun ListEntry(
    title: String,
    detail: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    moving: Boolean = false,
    icons: List<ImageVector> = emptyList(),
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .then(if (selected || moving) Modifier.border(2.dp, Palette.accentSoft, shape) else Modifier),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.surface,
            contentColor = if (dimmed) Palette.textFaint else Palette.text,
            focusedContainerColor = if (moving) Palette.accent else Color.White,
            focusedContentColor = if (moving) Color.White else Color.Black,
        ),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (moving) Icon(Icons.Outlined.SwapVert, null, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.label.copy(color = Color.Unspecified), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = Type.small.copy(color = Color.Unspecified), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            icons.forEach { Icon(it, null, modifier = Modifier.size(18.dp)) }
        }
    }
}
