package io.betterstremio.tv.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.betterstremio.tv.core.AccountSync
import io.betterstremio.tv.core.CalendarData
import io.betterstremio.tv.core.CalendarResult
import io.betterstremio.tv.core.Episode
import io.betterstremio.tv.core.StremioCore
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private const val TAB_KEY = "betterstremio.calendarTab"
private val CAL_TABS = listOf("month" to "Month", "week" to "Week", "countdowns" to "Countdowns")

private fun calendarPrefs(context: Context) = context.getSharedPreferences("calendar-view", Context.MODE_PRIVATE)

@Composable
fun CalendarScreen() {
    val context = LocalContext.current
    val prefs by AccountSync.prefs.collectAsState()
    val libraryStamp by StremioCore.libraryStamp.collectAsState()
    var tab by rememberSaveable {
        mutableStateOf(calendarPrefs(context).getString(TAB_KEY, null) ?: prefs.betterStremio[TAB_KEY]?.takeIf { v -> CAL_TABS.any { it.first == v } } ?: "month")
    }
    var result by remember { mutableStateOf<CalendarResult?>(null) }
    LaunchedEffect(libraryStamp) {
        result = CalendarData.load(context)
    }
    var dayOpen by remember { mutableStateOf<LocalDate?>(null) }
    val nav = navigator()
    val openEpisode: (Episode) -> Unit = { nav.push(Screen.Details(it.type, it.showId, it.videoId)) }

    Column(Modifier.fillMaxSize().padding(start = 40.dp, top = 22.dp, end = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PageTitle("Calendar")
            Spacer(Modifier.width(12.dp))
            CAL_TABS.forEach { (id, label) ->
                ChipButton(label, onClick = {
                    tab = id
                    calendarPrefs(context).edit().putString(TAB_KEY, id).apply()
                }, selected = tab == id)
            }
            result?.let { Text("${it.shows} shows", style = Type.meta, modifier = Modifier.padding(start = 8.dp)) }
            if ((result?.failedBatches ?: 0) > 0) Text("Some shows could not be loaded.", style = Type.meta.copy(color = Color(0xFFFFB74D)))
        }
        Spacer(Modifier.height(12.dp))
        val episodes = result?.episodes
        if (episodes == null) {
            CenteredMessage("Loading episodes…")
            return@Column
        }
        when (tab) {
            "week" -> WeekView(episodes, openEpisode)
            "countdowns" -> CountdownView(episodes, openEpisode)
            else -> MonthView(episodes, onDay = { dayOpen = it })
        }
    }

    dayOpen?.let { day ->
        val list = result?.episodes.orEmpty().filter { it.day == day }
        DialogCard(day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)), onDismiss = { dayOpen = null }) {
            if (list.isEmpty()) Text("Nothing airing", style = Type.body.copy(color = Palette.textDim))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(360.dp)) {
                items(list, key = { it.key }) { episode ->
                    EpisodeRow(episode, onClick = { dayOpen = null; openEpisode(episode) })
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(episode: Episode, onClick: () -> Unit, extra: String? = null) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Palette.surfaceHigh, focusedContainerColor = Color.White, contentColor = Palette.text, focusedContentColor = Color.Black),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PosterImage(episode.poster, Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(episode.show, style = Type.label.copy(color = Color.Unspecified), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(episode.label, episode.title.takeIf { it.isNotBlank() && episode.season != null }, extra).joinToString(" · "),
                    style = Type.small.copy(color = Color.Unspecified),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!episode.fromLibrary) Text(episode.source, style = Type.small.copy(color = Color.Unspecified), maxLines = 1)
        }
    }
}

@Composable
private fun MonthView(episodes: List<Episode>, onDay: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    var month by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val current = YearMonth.parse(month)
    val byDay = remember(episodes) { episodes.groupBy { it.day } }
    val first = current.atDay(1)
    val gridStart = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weeks = ((current.lengthOfMonth() + (first.dayOfWeek.value - 1)) + 6) / 7

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ChipButton(current.minusMonths(1).month.getDisplayName(TextStyle.FULL, Locale.ENGLISH), onClick = { month = current.minusMonths(1).toString() }, icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft)
        Spacer(Modifier.weight(1f))
        Text("${current.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${current.year}", style = Type.rowTitle)
        Spacer(Modifier.weight(1f))
        ChipButton(current.plusMonths(1).month.getDisplayName(TextStyle.FULL, Locale.ENGLISH), onClick = { month = current.plusMonths(1).toString() }, icon = Icons.AutoMirrored.Filled.KeyboardArrowRight)
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth()) {
        DayOfWeek.entries.forEach { day ->
            Text(day.getDisplayName(TextStyle.FULL, Locale.ENGLISH), style = Type.label.copy(color = Palette.textDim), modifier = Modifier.weight(1f).padding(start = 6.dp))
        }
    }
    Spacer(Modifier.height(6.dp))
    LazyVerticalGrid(
        columns = GridCells.Fixed(7),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        items((0 until weeks * 7).toList()) { index ->
            val date = gridStart.plusDays(index.toLong())
            val inMonth = YearMonth.from(date) == current
            val list = byDay[date].orEmpty()
            Surface(
                onClick = { onDay(date) },
                modifier = Modifier.height(112.dp),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                border = ClickableSurfaceDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(10.dp))),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (inMonth) Palette.surface else Palette.surface.copy(alpha = 0.35f),
                    focusedContainerColor = Palette.surfaceHigh,
                ),
            ) {
                Column(Modifier.padding(8.dp)) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(if (date == today) Palette.accent else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) { Text("${date.dayOfMonth}", style = Type.label.copy(color = if (inMonth) Palette.text else Palette.textFaint)) }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        list.distinctBy { it.showId }.take(3).forEach { episode ->
                            PosterImage(episode.poster, Modifier.height(66.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(4.dp)))
                        }
                        val more = list.distinctBy { it.showId }.size - 3
                        if (more > 0) Text("+$more", style = Type.small, modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }
            }
        }
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

@Composable
private fun WeekView(episodes: List<Episode>, onOpen: (Episode) -> Unit) {
    val today = LocalDate.now()
    var start by rememberSaveable { mutableStateOf(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()) }
    val weekStart = LocalDate.parse(start)
    val byDay = remember(episodes) { episodes.groupBy { it.day } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ChipButton("Previous week", onClick = { start = weekStart.minusWeeks(1).toString() }, icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft)
        ChipButton("This week", onClick = { start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString() })
        ChipButton("Next week", onClick = { start = weekStart.plusWeeks(1).toString() }, icon = Icons.AutoMirrored.Filled.KeyboardArrowRight)
        Spacer(Modifier.width(12.dp))
        Text(
            "${weekStart.format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))} – ${weekStart.plusDays(6).format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))}",
            style = Type.rowTitle,
        )
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (0 until 7).forEach { offset ->
            val date = weekStart.plusDays(offset.toLong())
            val list = byDay[date].orEmpty()
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(if (date == today) Palette.surfaceHigh else Palette.surface, RoundedCornerShape(10.dp))
                    .padding(6.dp),
            ) {
                Text(
                    date.format(DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)),
                    style = Type.label.copy(color = if (date == today) Palette.accentSoft else Palette.text),
                    modifier = Modifier.padding(4.dp),
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(list, key = { it.key }) { episode ->
                        WeekCard(episode, onClick = { onOpen(episode) })
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekCard(episode: Episode, onClick: () -> Unit) {
    val out = episode.released.isBefore(Instant.now())
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Palette.background.copy(alpha = 0.6f), focusedContainerColor = Color.White, contentColor = Palette.text, focusedContentColor = Color.Black),
    ) {
        Column(Modifier.padding(6.dp)) {
            PosterImage(episode.background, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)))
            Spacer(Modifier.height(4.dp))
            Text(episode.show, style = Type.small.copy(color = Color.Unspecified, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${episode.label} · ${if (out) "Aired" else episode.released.atZone(ZoneId.systemDefault()).format(timeFormat)}",
                style = Type.small.copy(color = Color.Unspecified),
                maxLines = 1,
            )
        }
    }
}

private enum class Countdown(val label: String) { AIRING("Airing now"), SOON("Coming soon"), ENDED("Season ended") }

private data class ShowCountdown(val first: Episode, val next: Episode?, val last: Episode?, val aired: Int, val group: Countdown?)

@Composable
private fun CountdownView(episodes: List<Episode>, onOpen: (Episode) -> Unit) {
    val now = Instant.now()
    val shows = remember(episodes) {
        episodes.groupBy { it.showId }.values.map { list ->
            val next = list.firstOrNull { it.released.isAfter(now) }
            val released = list.filter { !it.released.isAfter(now) }
            val last = released.lastOrNull()
            val season = next?.season ?: last?.season
            val aired = released.count { it.season == season }
            val group = when {
                next != null -> {
                    val premiere = last == null || next.episode == 1 || (last.season != null && next.season != last.season)
                    if (premiere) Countdown.SOON else Countdown.AIRING
                }
                last != null && Duration.between(last.released, now).toDays() < 60 -> Countdown.ENDED
                else -> null
            }
            ShowCountdown(list.first(), next, last, aired, group)
        }
    }
    var tab by rememberSaveable { mutableStateOf(Countdown.AIRING) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Countdown.entries.forEach { group ->
            ChipButton("${group.label} (${shows.count { it.group == group }})", onClick = { tab = group }, selected = tab == group)
        }
    }
    Spacer(Modifier.height(12.dp))
    val visible = shows.filter { it.group == tab }.sortedWith(
        if (tab == Countdown.ENDED) compareByDescending { it.last?.released } else compareBy { it.next?.released },
    )
    if (visible.isEmpty()) {
        CenteredMessage("No shows here.")
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        items(visible, key = { it.first.showId }) { show ->
            val target = show.next ?: show.last ?: show.first
            val extra = when {
                show.next != null -> "in ${countdownText(show.next.released, now)}"
                show.last != null -> "${show.aired} aired"
                else -> null
            }
            EpisodeRow(target, onClick = { onOpen(target) }, extra = extra)
        }
    }
}

private fun countdownText(target: Instant, now: Instant): String {
    val diff = Duration.between(now, target)
    if (diff.toMinutes() < 60) return "${diff.toMinutes().coerceAtLeast(1)} min"
    if (diff.toHours() < 24) return "${diff.toHours()} h"
    val zone = ZoneId.systemDefault()
    val days = java.time.temporal.ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), target.atZone(zone).toLocalDate())
    return if (days == 1L) "1 day" else "$days days"
}
