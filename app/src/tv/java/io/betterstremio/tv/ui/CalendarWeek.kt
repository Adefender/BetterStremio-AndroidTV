package io.betterstremio.tv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import io.betterstremio.tv.core.Episode
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

// The Calendar's Week view, after BetterStremio's src/routes/Calendar/Views/WeekView.tsx.

private val LibraryColor = Color(0xFF67DEA3)
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateFormat = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
private val weekdayFormat = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)

/** The current time, updated twice a minute. */
@Composable
internal fun rememberNow(): Instant = produceState(Instant.now()) {
    while (true) {
        delay(30_000)
        value = Instant.now()
    }
}.value

/** Time left, like "1d 06h" or "16h 05m". */
private fun countdownOf(target: Instant, now: Instant): String {
    val minutes = Duration.between(now, target).toMinutes().coerceAtLeast(0)
    val days = minutes / 1440
    val hours = (minutes % 1440) / 60
    return when {
        days > 0 -> "%dd %02dh".format(days, hours)
        hours > 0 -> "%dh %02dm".format(hours, minutes % 60)
        else -> "${minutes}m"
    }
}

/** A poster outlined by where the show comes from: Library, or a Home row. */
@Composable
internal fun SourcePoster(episode: Episode, modifier: Modifier, radius: Dp) {
    val shape = RoundedCornerShape(radius)
    Box(modifier.aspectRatio(2f / 3f).clip(shape).background(Palette.surfaceHigh)) {
        Text(
            episode.show,
            style = Type.small.copy(color = Palette.text, fontWeight = FontWeight.Bold),
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
        )
        PosterImage(episode.poster, Modifier.fillMaxSize(), placeholder = Color.Transparent)
        Box(Modifier.fillMaxSize().border(1.5.dp, if (episode.fromLibrary) LibraryColor else Palette.accent, shape))
    }
}

@Composable
internal fun WeekView(episodes: List<Episode>, onWatch: (Episode) -> Unit, onDetails: (Episode) -> Unit) {
    val now = rememberNow()
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    fun thisWeek() = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    var start by rememberSaveable { mutableStateOf(thisWeek()) }
    val weekStart = LocalDate.parse(start)
    val byDay = remember(episodes) { episodes.groupBy { it.day } }

    // The banner: today's newest released episode, else the next one today.
    val todays = byDay[today].orEmpty()
    val hero = todays.lastOrNull { !it.released.isAfter(now) } ?: todays.firstOrNull()

    // Where Down from the banner goes: today's next episode, else the day's last, else the week's first.
    val week = (0L until 7L).flatMap { byDay[weekStart.plusDays(it)].orEmpty() }
    val entry = week.firstOrNull { it.day == today && it.released.isAfter(now) }
        ?: week.lastOrNull { it.day == today }
        ?: week.firstOrNull()
    val entryFocus = remember { FocusRequester() }

    val scroll = rememberScrollState()
    var topFocused by remember { mutableStateOf(false) }
    LaunchedEffect(topFocused) { if (topFocused) scroll.animateScrollTo(0) }

    val density = LocalDensity.current
    val bringIntoView = remember(density) { with(density) { MarginBringIntoView(56.dp.toPx(), 20.dp.toPx()) } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Column(Modifier.onFocusChanged { topFocused = it.hasFocus }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${weekStart.format(dateFormat)} – ${weekStart.plusDays(6).format(dateFormat)}", style = Type.rowTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold))
                    Spacer(Modifier.width(4.dp))
                    SquareButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous week") { start = weekStart.minusWeeks(1).toString() }
                    SquareButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next week") { start = weekStart.plusWeeks(1).toString() }
                    ChipButton("Today", onClick = { start = thisWeek() })
                }
                Spacer(Modifier.height(12.dp))
                if (hero != null) {
                    WeekBanner(hero, out = !hero.released.isAfter(now), onWatch = { onWatch(hero) }, onDetails = { onDetails(hero) })
                    Spacer(Modifier.height(12.dp))
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Down && entry != null) entryFocus.requestFocus() } }
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                (0L until 7L).forEach { offset ->
                    val date = weekStart.plusDays(offset)
                    TimelineDay(date, date == today, byDay[date].orEmpty(), now, onWatch, entry?.key, entryFocus, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun TimelineDay(
    date: LocalDate,
    isToday: Boolean,
    episodes: List<Episode>,
    now: Instant,
    onWatch: (Episode) -> Unit,
    entryKey: String?,
    entryFocus: FocusRequester,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .then(if (isToday) Modifier.background(Color(0x0AFFFFFF), shape).border(1.dp, Palette.accent, shape) else Modifier)
            .padding(horizontal = 7.dp, vertical = 9.dp),
    ) {
        Row {
            Text(
                date.format(weekdayFormat),
                style = Type.rowTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (isToday) Palette.accentSoft else Palette.text),
                modifier = Modifier.alignByBaseline(),
            )
            Spacer(Modifier.width(6.dp))
            Text(date.format(dateFormat), style = Type.small, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        Spacer(Modifier.height(9.dp))
        if (episodes.isEmpty()) {
            Text("Nothing airing", style = Type.small)
            return@Column
        }
        // A vertical line with a dot for each time slot.
        Column(
            Modifier
                .drawBehind { drawLine(Color(0x24FFFFFF), Offset(3.dp.toPx(), 0f), Offset(3.dp.toPx(), size.height), 1.5.dp.toPx()) }
                .padding(start = 11.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            episodes.groupBy { it.released }.forEach { (time, slot) ->
                val aired = !time.isAfter(now)
                Column(
                    Modifier.drawBehind {
                        drawCircle(if (aired) Color(0xFF6A6872) else Palette.accent, 3.5.dp.toPx(), Offset(-8.dp.toPx(), 8.dp.toPx()))
                    },
                ) {
                    Row {
                        Text(
                            time.atZone(ZoneId.systemDefault()).format(timeFormat),
                            style = Type.label.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                            modifier = Modifier.alignByBaseline(),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (aired) "Aired" else countdownOf(time, now),
                            style = Type.small.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (aired) Palette.textDim else Palette.accentSoft),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    slot.forEach { episode ->
                        TimelineEpisode(
                            episode,
                            aired,
                            onClick = { onWatch(episode) },
                            modifier = if (episode.key == entryKey) Modifier.focusRequester(entryFocus) else Modifier,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineEpisode(episode: Episode, aired: Boolean, onClick: () -> Unit, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Palette.focusBorder), shape = shape)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Palette.surfaceHigh,
            contentColor = Palette.text,
            focusedContentColor = Palette.text,
        ),
    ) {
        Column(Modifier.padding(3.dp).alpha(if (aired && !focused) 0.7f else 1f)) {
            Box {
                SourcePoster(episode, Modifier.fillMaxWidth(), 8.dp)
                MalBadge(episode, Modifier.align(Alignment.BottomStart).padding(5.dp))
                if (aired) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(5.dp).size(16.dp).background(LibraryColor, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Check, null, tint = Color(0xFF051314), modifier = Modifier.size(11.dp)) }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(episode.show, style = Type.small.copy(color = Palette.text, fontWeight = FontWeight.Bold, lineHeight = 14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(1.dp))
            Text("${episode.label} · ${episode.source}", style = Type.small.copy(fontSize = 10.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun WeekBanner(episode: Episode, out: Boolean, onWatch: () -> Unit, onDetails: () -> Unit) {
    val context = LocalContext.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(168.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.surface),
    ) {
        // A blurred copy fills the banner; the sharp image sits whole on the right.
        AsyncImage(
            model = remember(episode.background) { ImageRequest.Builder(context).data(episode.background).transformations(BannerBlur).crossfade(200).build() },
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
        Row(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (out) "OUT TODAY" else "LATER TODAY · ${episode.released.atZone(ZoneId.systemDefault()).format(timeFormat)}",
                    style = Type.small.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White),
                    modifier = Modifier
                        .background(if (out) Color(0xFFCD3249) else Color(0x2EFFFFFF), RoundedCornerShape(10.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                )
                Spacer(Modifier.height(8.dp))
                BannerTitle(episode)
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (episode.season != null && episode.title.isNotBlank()) "${episode.label} — ${episode.title}" else episode.label,
                        style = Type.label.copy(color = Color(0xD9FFFFFF), fontWeight = FontWeight.Normal),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    MalBadge(episode)
                }
                Spacer(Modifier.height(9.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (out) PillButton("Watch", Palette.accent, onWatch, icon = Icons.Filled.PlayArrow)
                    PillButton("Details", Color(0x2EFFFFFF), onDetails)
                }
            }
            Spacer(Modifier.width(18.dp))
            PosterImage(episode.background, Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)))
        }
    }
}

/** The show's logo, or its name when there is none. */
@Composable
private fun BannerTitle(episode: Episode) {
    var failed by remember(episode.logo) { mutableStateOf(episode.logo == null) }
    if (failed) {
        Text(episode.show, style = Type.heroTitle.copy(fontSize = 22.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else {
        AsyncImage(
            model = episode.logo,
            contentDescription = episode.show,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            onError = { failed = true },
            modifier = Modifier.height(42.dp).width(210.dp),
        )
    }
}

@Composable
internal fun PillButton(text: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, height: Dp = 34.dp) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(height),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(containerColor = color, contentColor = Color.White, focusedContainerColor = Color.White, focusedContentColor = Color.Black),
    ) {
        Row(Modifier.fillMaxHeight().padding(horizontal = height * 0.42f), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(height * 0.5f))
                Spacer(Modifier.width(5.dp))
            }
            Text(text, style = Type.label.copy(color = Color.Unspecified, fontSize = if (height < 32.dp) 11.sp else 13.sp), maxLines = 1)
        }
    }
}

@Composable
private fun SquareButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(36.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Palette.surface, contentColor = Palette.text, focusedContainerColor = Color.White, focusedContentColor = Color.Black),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(icon, label, modifier = Modifier.size(22.dp)) }
    }
}

/** Scrolls only as far as needed, keeping room above (for the time label) and below. */
private class MarginBringIntoView(private val top: Float, private val bottom: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < top -> offset - top
        offset + size > containerSize - bottom -> minOf(offset + size - (containerSize - bottom), offset - top)
        else -> 0f
    }
}

/** The banner's blurred, darkened background, made once instead of blurred on every frame. */
private object BannerBlur : coil3.transform.Transformation() {
    private const val WIDTH = 408
    private const val HEIGHT = 84
    override val cacheKey = "banner-blur-1"

    override suspend fun transform(input: android.graphics.Bitmap, size: coil3.size.Size): android.graphics.Bitmap {
        val cropHeight = (input.width * HEIGHT / WIDTH).coerceIn(1, input.height)
        val cropped = android.graphics.Bitmap.createBitmap(input, 0, (input.height - cropHeight) / 2, input.width, cropHeight)
        // Shrinking and enlarging in steps blurs smoothly.
        var small = cropped
        for ((w, h) in listOf(102 to 21, 26 to 6, 14 to 4, 52 to 12, 204 to 42)) small = android.graphics.Bitmap.createScaledBitmap(small, w, h, true)
        val output = android.graphics.Bitmap.createBitmap(WIDTH, HEIGHT, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(output)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        val area = android.graphics.Rect(0, 0, WIDTH, HEIGHT)
        canvas.drawColor(0xFF1C1A24.toInt())
        paint.alpha = 178
        canvas.drawBitmap(small, null, area, paint)
        paint.alpha = 255
        paint.shader = android.graphics.LinearGradient(
            0f, 0f, WIDTH.toFloat(), 0f, intArrayOf(0xBF000000.toInt(), 0x73000000, 0x40000000), floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP,
        )
        canvas.drawRect(area, paint)
        return output
    }
}
