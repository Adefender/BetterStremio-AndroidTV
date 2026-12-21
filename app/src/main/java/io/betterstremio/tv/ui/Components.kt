package io.betterstremio.tv.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.betterstremio.tv.core.RowShape
import io.betterstremio.tv.core.RowSize

fun RowShape.aspect(): Float = when (this) {
    RowShape.LANDSCAPE -> 16f / 9f
    RowShape.SQUARE -> 1f
    else -> 2f / 3f
}

/** Card width for a row size and shape, in dp. Medium posters match the official TV app. */
fun cardWidth(size: RowSize, shape: RowShape): Dp {
    val poster = when (size) {
        RowSize.SMALL -> 104.dp
        RowSize.MEDIUM -> 126.dp
        RowSize.LARGE -> 160.dp
    }
    return when (shape) {
        RowShape.LANDSCAPE -> poster * 1.9f
        RowShape.SQUARE -> poster * 1.2f
        else -> poster
    }
}

val CardShape = RoundedCornerShape(10.dp)

@Composable
fun PosterImage(url: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    if (url.isNullOrBlank()) {
        Box(modifier.background(Palette.surfaceHigh))
        return
    }
    AsyncImage(
        model = remember(url) { ImageRequest.Builder(context).data(url).crossfade(150).build() },
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier.background(Palette.surface),
    )
}

/** A poster (or landscape/square) card that grows and gets a white border when focused. */
@Composable
fun TileCard(
    tile: Tile,
    width: Dp,
    shape: RowShape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    showTitle: Boolean = false,
) {
    val effectiveShape = if (shape == RowShape.AUTO) tile.shape else shape
    val image = if (effectiveShape == RowShape.LANDSCAPE) tile.background ?: tile.poster else tile.poster
    Column(modifier.width(width)) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(effectiveShape.aspect())
                .onFocusChanged { if (it.isFocused) onFocused() },
            shape = ClickableSurfaceDefaults.shape(CardShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(androidx.compose.foundation.BorderStroke(3.dp, Palette.focusBorder), shape = CardShape),
            ),
            colors = ClickableSurfaceDefaults.colors(containerColor = Palette.surface, focusedContainerColor = Palette.surface),
        ) {
            Box(Modifier.fillMaxSize()) {
                PosterImage(image, Modifier.fillMaxSize())
                if (effectiveShape == RowShape.LANDSCAPE && image == tile.background) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xCC000000))),
                    )
                    Text(
                        tile.name,
                        style = Type.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                    )
                }
                if (tile.watched) {
                    Box(
                        Modifier
                            .padding(6.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Palette.accent)
                            .align(Alignment.TopStart),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
                }
                if (tile.newVideos > 0) {
                    Text(
                        "+${tile.newVideos}",
                        style = Type.label.copy(color = Color.White),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCC1C1A24))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                tile.progress?.let { progress ->
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0x66FFFFFF)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                                .height(4.dp)
                                .background(Color.White),
                        )
                    }
                }
            }
        }
        if (showTitle) {
            Spacer(Modifier.height(6.dp))
            Text(tile.name, style = Type.small.copy(color = Palette.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The big title, details and description shown over the backdrop, as in the official app. */
@Composable
fun HeroInfo(tile: Tile?, modifier: Modifier = Modifier, showDescription: Boolean = true) {
    if (tile == null) return
    Column(modifier) {
        Text(tile.name, style = Type.heroTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        MetaLine(tile)
        if (showDescription && !tile.description.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(tile.description, style = Type.body, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(360.dp))
        }
        if (tile.cast.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(tile.cast.take(3).joinToString(", "), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun MetaLine(tile: Tile) {
    val parts = buildList {
        tile.runtime?.let { add(it) }
        tile.releaseInfo?.let { add(it) }
        tile.genres.firstOrNull()?.let { add(it) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        parts.forEachIndexed { index, part ->
            if (index > 0) Text("  •  ", style = Type.meta)
            Text(part, style = Type.meta)
        }
        tile.rating?.let { rating ->
            if (parts.isNotEmpty()) Text("  •  ", style = Type.meta)
            Text(rating, style = Type.meta)
            Spacer(Modifier.width(6.dp))
            Text(
                "IMDb",
                style = Type.small.copy(color = Color.Black, fontSize = androidx.compose.ui.unit.TextUnit(8f, androidx.compose.ui.unit.TextUnitType.Sp)),
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFFF5C518))
                    .padding(horizontal = 3.dp, vertical = 1.dp),
            )
        }
    }
}

/** Backdrop on the right, fading into the background to the left and bottom. */
@Composable
fun Backdrop(url: String?, modifier: Modifier = Modifier, dim: Float = 0f) {
    Box(modifier) {
        PosterImage(url, Modifier.fillMaxSize(), ContentScale.Crop)
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(0f to Palette.background, 0.38f to Palette.background.copy(alpha = 0.75f), 0.7f to Color.Transparent)),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Palette.background)),
        )
        if (dim > 0f) Box(Modifier.fillMaxSize().background(Palette.background.copy(alpha = dim)))
    }
}

/** A rounded chip button, as the official app's filter buttons. */
@Composable
fun ChipButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(36.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Palette.surfaceHigh else Palette.surface,
            contentColor = Palette.text,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Row(
            Modifier
                .fillMaxHeight()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(18.dp))
                if (text.isNotEmpty()) Spacer(Modifier.width(8.dp))
            }
            if (text.isNotEmpty()) Text(text, style = Type.label.copy(color = androidx.compose.ui.graphics.Color.Unspecified))
        }
    }
}

/** A round icon button, as on the official details page. */
@Composable
fun RoundIconButton(icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(44.dp),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x33FFFFFF),
            contentColor = if (active) Palette.accentSoft else Palette.text,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(icon, null, modifier = Modifier.size(22.dp)) }
    }
}

@Composable
fun CenteredMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = Type.body.copy(color = Palette.textDim), textAlign = TextAlign.Center)
    }
}

/** Scrolls so the focused child starts at the edge of the list, plus [offsetPx]. */
@OptIn(ExperimentalFoundationApi::class)
class StartAlignedBringIntoView(private val offsetPx: Float = 0f) : BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 220)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - offsetPx
}

/** Tracks focus within a subtree. */
@Composable
fun rememberFocusFlag() = remember { mutableStateOf(false) }

fun Modifier.focusBorder(focused: Boolean, shape: androidx.compose.ui.graphics.Shape = CardShape) =
    if (focused) this.border(3.dp, Palette.focusBorder, shape) else this
