package io.betterstremio.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import io.betterstremio.tv.core.Cinemeta
import io.betterstremio.tv.core.RowShape
import io.betterstremio.tv.core.RowSize
import kotlinx.coroutines.delay

// The two large parts of Home from the web app: Spotlight, and rows with the "Featured" layout.

val SPOTLIGHT_HEIGHT = 396.dp
private const val SPOTLIGHT_ITEMS = 10
private const val SPOTLIGHT_INTERVAL_MS = 9_000L

/** Fills what the item itself lacks (library items only have a name and poster). */
fun Tile.withDetails(meta: Cinemeta.MetaSummary?): Tile = if (meta == null) this else copy(
    description = description ?: meta.description,
    releaseInfo = releaseInfo ?: meta.releaseInfo,
    runtime = runtime ?: meta.runtime,
    rating = rating ?: meta.rating,
    genres = genres.ifEmpty { meta.genres },
    cast = cast.ifEmpty { meta.cast },
    logo = logo ?: meta.logo,
)

/** The tile, with Cinemeta's details once they arrive. */
@Composable
private fun detailed(tile: Tile): Tile {
    var meta by remember(tile.type, tile.id) { mutableStateOf(Cinemeta.cached(tile.type, tile.id)) }
    LaunchedEffect(tile.type, tile.id) {
        if (meta == null && (tile.description == null || tile.logo == null)) meta = Cinemeta.summary(tile.type, tile.id)
    }
    return remember(tile, meta) { tile.withDetails(meta) }
}

/** The large rotating banner on top of Home. It turns by itself while [active]. */
@Composable
fun Spotlight(tiles: List<Tile>, active: Boolean, focusMemory: FocusMemory, onWatch: (Tile) -> Unit, onDetails: (Tile) -> Unit) {
    val items = remember(tiles) { tiles.take(SPOTLIGHT_ITEMS) }
    var currentId by rememberSaveable { mutableStateOf<String?>(null) }
    var paused by rememberSaveable { mutableStateOf(false) }
    val index = items.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val tile = detailed(items[index])
    fun go(step: Int) { currentId = items[(index + step + items.size) % items.size].id }

    val context = LocalContext.current
    LaunchedEffect(index, active, paused, items) {
        if (items.size < 2) return@LaunchedEffect
        // The next one is ready before it is shown.
        val next = items[(index + 1) % items.size]
        delay(600)
        SingletonImageLoader.get(context).enqueue(artRequest(context, next, SpotlightArt))
        Cinemeta.summary(next.type, next.id)
        if (!active || paused) return@LaunchedEffect
        delay(SPOTLIGHT_INTERVAL_MS)
        go(1)
    }

    Box(Modifier.fillMaxWidth().height(SPOTLIGHT_HEIGHT)) {
        Art(tile, SpotlightArt, Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 26.dp)) {
            TitleLogo(tile, height = 72.dp, width = 300.dp)
            Spacer(Modifier.height(12.dp))
            Facts(tile)
            if (!tile.description.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(tile.description, style = Type.body, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(380.dp))
            }
            Spacer(Modifier.height(16.dp))
            WatchAndDetails(
                onWatch = { onWatch(tile) },
                onDetails = { onDetails(tile) },
                watchModifier = Modifier.focusMemory(focusMemory, "spotlight|watch", isDefault = true),
                detailsModifier = Modifier.focusMemory(focusMemory, "spotlight|details", isDefault = false),
            )
        }
        if (items.size > 1) {
            Row(Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Filled.ChevronLeft, "Previous", onClick = { go(-1) })
                Spacer(Modifier.width(9.dp))
                items.forEachIndexed { i, _ ->
                    Box(Modifier.padding(horizontal = 1.5.dp).size(if (i == index) 20.dp else 12.dp, 2.5.dp).background(if (i == index) Color.White else Color(0x59FFFFFF), CircleShape))
                }
                Spacer(Modifier.width(9.dp))
                RoundButton(Icons.Filled.ChevronRight, "Next", onClick = { go(1) })
                Spacer(Modifier.width(7.dp))
                RoundButton(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (paused) "Resume" else "Pause", onClick = { paused = !paused })
            }
        }
    }
}

/** A row under a large picture of its focused title, for the "Featured" layout. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FeaturedRow(
    title: String,
    rowKey: String,
    tiles: List<Tile>,
    isFirstRow: Boolean,
    focusMemory: FocusMemory,
    onOpen: (Tile) -> Unit,
    onWatch: (Tile) -> Unit,
) {
    var target by rememberSaveable(rowKey) { mutableIntStateOf(0) }
    var shown by remember(rowKey) { mutableIntStateOf(target) }
    // The picture follows once the focus rests on a card.
    LaunchedEffect(target) {
        if (shown != target) delay(220)
        shown = target
    }
    val index = shown.coerceIn(0, tiles.lastIndex)
    val tile = detailed(tiles[index])

    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 18.dp)) {
        Text(title, style = Type.rowTitle, modifier = Modifier.padding(start = 48.dp, bottom = 10.dp))
        Box(Modifier.padding(horizontal = 48.dp).fillMaxWidth().height(272.dp).clip(RoundedCornerShape(12.dp)).background(Palette.surface)) {
            Art(tile, FeaturedArt, Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 18.dp)) {
                TitleLogo(tile, height = 58.dp, width = 240.dp)
                Spacer(Modifier.height(9.dp))
                Facts(tile)
                if (!tile.description.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(tile.description, style = Type.body.copy(fontSize = 12.sp, lineHeight = 17.sp), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(350.dp))
                }
                Spacer(Modifier.height(13.dp))
                WatchAndDetails(
                    onWatch = { onWatch(tile) },
                    onDetails = { onOpen(tile) },
                    height = 32.dp,
                    watchModifier = Modifier.focusMemory(focusMemory, "$rowKey|!watch", isDefault = false),
                    detailsModifier = Modifier.focusMemory(focusMemory, "$rowKey|!details", isDefault = false),
                )
            }
            Text("${index + 1} / ${tiles.size}", style = Type.meta.copy(color = Color.White), modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp))
        }
        Spacer(Modifier.height(10.dp))
        val density = LocalDensity.current
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember { StartAlignedBringIntoView(with(density) { 48.dp.toPx() }) }) {
            LazyRow(
                modifier = Modifier.focusRestorer(),
                contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(tiles, key = { _, item -> item.id }) { i, item ->
                    TileCard(
                        item, cardWidth(RowSize.SMALL, item.shape), RowShape.AUTO, onClick = { onOpen(item) }, onFocused = { target = i },
                        modifier = Modifier.focusMemory(focusMemory, "$rowKey|${item.id}", isFirstRow && i == 0),
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchAndDetails(onWatch: () -> Unit, onDetails: () -> Unit, watchModifier: Modifier, detailsModifier: Modifier, height: Dp = 36.dp) {
    Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton("Watch", Palette.accent, onWatch, watchModifier, Icons.Filled.PlayArrow, height)
        PillButton("Details", Color(0x40FFFFFF), onDetails, detailsModifier, height = height)
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(30.dp),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x33FFFFFF), contentColor = Color.White, focusedContainerColor = Color.White, focusedContentColor = Color.Black),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(icon, label, modifier = Modifier.size(18.dp)) }
    }
}

/** The title's logo, or its name when there is none. */
@Composable
private fun TitleLogo(tile: Tile, height: Dp, width: Dp) {
    val logo = tile.logo ?: tile.imdbId?.let(::metahubLogo)
    var failed by remember(logo) { mutableStateOf(logo == null) }
    if (failed) {
        Text(tile.name, style = Type.heroTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(420.dp))
    } else {
        AsyncImage(
            model = logo,
            contentDescription = tile.name,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            onError = { failed = true },
            modifier = Modifier.height(height).width(width),
        )
    }
}

/** Year, length, rating and genres, in the web app's order. */
@Composable
private fun Facts(tile: Tile) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        tile.releaseInfo?.let { Text(it, style = Type.label) }
        tile.runtime?.let { Text(it, style = Type.label) }
        tile.rating?.let { rating ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(rating, style = Type.label)
                Spacer(Modifier.width(6.dp))
                ImdbBadge()
            }
        }
        if (tile.genres.isNotEmpty()) Text(tile.genres.take(3).joinToString(", "), style = Type.meta.copy(color = Color(0xD9FFFFFF)))
        MalBadge(tile)
    }
}

/** The backdrop with its fades drawn in, changing softly between titles. */
@Composable
private fun Art(tile: Tile, art: ArtFade, modifier: Modifier) {
    val context = LocalContext.current
    Crossfade(tile.id, modifier, animationSpec = tween(350), label = "art") { id ->
        // The leaving picture keeps its own title while it fades.
        val own = remember(id) { tile }
        // The sharp backdrop may not exist: then the add-on's own, then the poster.
        val sources = remember(id) { own.artSources() }
        var source by remember(id) { mutableIntStateOf(0) }
        if (source < sources.size) {
            AsyncImage(
                model = remember(id, source) { artRequest(context, sources[source], art) },
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                onError = { source++ },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize())
        }
    }
}

private fun Tile.artSources() = listOfNotNull(imdbId?.let(::metahubBackground), background, poster).distinct()

private fun artRequest(context: android.content.Context, url: String?, art: ArtFade) = ImageRequest.Builder(context).data(url).transformations(art).build()

private fun artRequest(context: android.content.Context, tile: Tile, art: ArtFade) = artRequest(context, tile.artSources().firstOrNull(), art)

private val SpotlightArt = ArtFade("spotlight-1", 1280, 528, Shade(listOf(0.94f, 0.55f, 0f), listOf(0f, 0.36f, 0.68f), 0.55f, 1f))
private val FeaturedArt = ArtFade("featured-1", 1152, 363, Shade(listOf(0.82f, 0.55f, 0f), listOf(0f, 0.36f, 0.68f), 0.55f, 0.6f))
private val DetailsFade = ArtFade("details-1-dark", 1280, 720, Shade(listOf(0.78f, 0.78f, 0.78f), listOf(0f, 0.5f, 1f), 0.5f, 0f))

/** A title page's backdrop, darkened for the text and controls over it. */
@Composable
fun DetailsArt(url: String?, modifier: Modifier) {
    val context = LocalContext.current
    AsyncImage(
        model = remember(url) { ImageRequest.Builder(context).data(url).transformations(DetailsFade).crossfade(200).build() },
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = modifier,
    )
}

/** Darkness from left to right ([side], at [stops]) and from [bottomStart] down to [bottom]. */
private class Shade(val side: List<Float>, val stops: List<Float>, val bottomStart: Float, val bottom: Float)

/**
 * Crops a backdrop and draws the shade behind the text into it once, because blending large
 * gradients on every frame is slow on the TV.
 */
private class ArtFade(name: String, private val width: Int, private val height: Int, private val shade: Shade) : coil3.transform.Transformation() {
    override val cacheKey = name

    override suspend fun transform(input: android.graphics.Bitmap, size: coil3.size.Size): android.graphics.Bitmap {
        val output = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(output)
        val scale = maxOf(width.toFloat() / input.width, height.toFloat() / input.height)
        val cropWidth = width / scale
        val cropHeight = height / scale
        val left = (input.width - cropWidth) / 2
        // Faces are usually in the upper part.
        val top = (input.height - cropHeight) * 0.3f
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.DITHER_FLAG)
        canvas.drawBitmap(
            input,
            android.graphics.Rect(left.toInt(), top.toInt(), (left + cropWidth).toInt(), (top + cropHeight).toInt()),
            android.graphics.Rect(0, 0, width, height),
            paint,
        )
        fun shade(alpha: Float) = Palette.background.copy(alpha = alpha).toArgb()
        val w = width.toFloat()
        val h = height.toFloat()
        val clamp = android.graphics.Shader.TileMode.CLAMP
        paint.shader = android.graphics.LinearGradient(0f, 0f, w, 0f, IntArray(3) { shade(shade.side[it]) }, shade.stops.toFloatArray(), clamp)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = android.graphics.LinearGradient(0f, h * shade.bottomStart, 0f, h, shade(0f), shade(shade.bottom), clamp)
        canvas.drawRect(0f, 0f, w, h, paint)
        return output
    }
}
