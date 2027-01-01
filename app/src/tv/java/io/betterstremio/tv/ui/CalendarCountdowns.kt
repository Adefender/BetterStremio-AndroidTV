package io.betterstremio.tv.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.betterstremio.tv.core.Episode
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// The Calendar's Countdowns view, after BetterStremio's src/routes/Calendar/Views/CountdownView.tsx.

private enum class Group(val label: String) { AIRING("Airing now"), SOON("Coming soon"), ENDED("Season ended") }

private data class ShowCountdown(val first: Episode, val next: Episode?, val last: Episode?, val aired: Int, val group: Group?)

private val whenFormat = DateTimeFormatter.ofPattern("EEE, MMM d · HH:mm", Locale.ENGLISH)

private fun whenText(time: Instant) = time.atZone(ZoneId.systemDefault()).format(whenFormat)

private fun countdownText(target: Instant, now: Instant): String {
    val minutes = Duration.between(now, target).toMinutes()
    if (minutes < 60) return "${minutes.coerceAtLeast(1)} min"
    if (minutes < 24 * 60) return "${Math.round(minutes / 60.0)} h"
    val zone = ZoneId.systemDefault()
    val days = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), target.atZone(zone).toLocalDate())
    return if (days == 1L) "1 day" else "$days days"
}

private fun summarize(list: List<Episode>, now: Instant): ShowCountdown {
    val next = list.firstOrNull { it.released.isAfter(now) }
    val released = list.filter { !it.released.isAfter(now) }
    val last = released.lastOrNull()
    val season = next?.season ?: last?.season
    val group = when {
        next != null -> {
            val premiere = last == null || next.episode == 1 || (last.season != null && next.season != last.season)
            if (premiere) Group.SOON else Group.AIRING
        }
        last != null && Duration.between(last.released, now).toDays() < 60 -> Group.ENDED
        else -> null
    }
    // Cinemeta sends only the latest episodes, so the last episode number says more than their count.
    val aired = maxOf(released.count { it.season == season }, last?.takeIf { it.season == season }?.episode ?: 0)
    return ShowCountdown(list.first(), next, last, aired, group)
}

@Composable
internal fun CountdownView(episodes: List<Episode>, onWatch: (Episode) -> Unit, onDetails: (Episode) -> Unit) {
    val now = rememberNow()
    val shows = remember(episodes, now) { episodes.groupBy { it.showId }.values.map { summarize(it, now) } }
    var tab by rememberSaveable { mutableStateOf(Group.AIRING) }
    val visible = shows.filter { it.group == tab }.sortedWith(
        if (tab == Group.ENDED) compareByDescending { it.last?.released } else compareBy { it.next?.released },
    )

    val grid = rememberLazyGridState()
    var headerFocused by remember { mutableStateOf(false) }
    LaunchedEffect(headerFocused, tab) { if (headerFocused) grid.animateScrollToItem(0) }
    Row(Modifier.fillMaxWidth().onFocusChanged { headerFocused = it.hasFocus }, verticalAlignment = Alignment.CenterVertically) {
        Text("Your shows", style = Type.rowTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold))
        Spacer(Modifier.width(12.dp))
        Text("Sorted by the next episode.", style = Type.meta, modifier = Modifier.weight(1f))
        Segmented(Group.entries.map { it to "${it.label} · ${shows.count { show -> show.group == it }}" }, tab, onSelect = { tab = it })
    }
    Spacer(Modifier.height(12.dp))
    if (visible.isEmpty()) {
        CenteredMessage("No shows here.")
        return
    }
    LazyVerticalGrid(
        state = grid,
        columns = GridCells.Fixed(2),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 28.dp),
    ) {
        itemsIndexed(visible, key = { _, show -> show.first.showId }) { index, show ->
            CountdownCard(show, now, onWatch, onDetails, lastInRow = index % 2 == 1 || index == visible.lastIndex)
        }
    }
}

@Composable
private fun CountdownCard(show: ShowCountdown, now: Instant, onWatch: (Episode) -> Unit, onDetails: (Episode) -> Unit, lastInRow: Boolean) {
    val ended = show.group == Group.ENDED
    val target = (if (ended) show.last else show.next) ?: show.first
    val fresh = show.last?.takeIf { Duration.between(it.released, now).toHours() < 48 }
    val cardFocus = remember { FocusRequester() }
    val watchFocus = remember { FocusRequester() }
    val shape = RoundedCornerShape(16.dp)

    Box(Modifier.fillMaxWidth().height(134.dp)) {
        Surface(
            onClick = { onDetails(target) },
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(cardFocus)
                .focusProperties { if (fresh != null) right = watchFocus else if (lastInRow) right = FocusRequester.Cancel },
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Palette.focusBorder), shape = shape)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color(0xFF1A1820),
                focusedContainerColor = Palette.surfaceHigh,
                contentColor = Palette.text,
                focusedContentColor = Palette.text,
            ),
        ) {
            Row(Modifier.fillMaxSize().padding(12.dp)) {
                Box {
                    SourcePoster(show.first, Modifier.fillMaxHeight(), 9.dp)
                    MalBadge(target, Modifier.align(Alignment.BottomStart).padding(5.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Text(show.first.show, style = Type.label.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    val premiere = when {
                        show.group != Group.SOON -> ""
                        show.last == null || target.episode == 1 && target.season == 1 -> "Premiere · "
                        else -> "New season · "
                    }
                    val title = target.title.takeIf { it.isNotBlank() && target.season != null }?.let { " — $it" }.orEmpty()
                    Text("$premiere${target.label}$title", style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    if (ended) {
                        Text("Last episode · ${whenText(target.released)}", style = Type.meta, maxLines = 1)
                    } else {
                        Row {
                            Text(
                                countdownText(target.released, now),
                                style = Type.heroTitle.copy(fontSize = 24.sp, color = Palette.accentSoft),
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline(),
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(whenText(target.released), style = Type.meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    val aired = if (show.aired == 1) "1 episode aired" else "${show.aired} episodes aired"
                    Text(
                        "$aired · ${show.first.source}",
                        style = Type.small,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // Room for the Out now button, which sits on top of the card.
                        modifier = Modifier.padding(end = if (fresh != null) 138.dp else 0.dp, bottom = if (fresh != null) 6.dp else 0.dp),
                    )
                }
            }
        }
        if (fresh != null) {
            PillButton(
                "Out now · ${fresh.label}",
                Palette.accent,
                onClick = { onWatch(fresh) },
                icon = Icons.Filled.PlayArrow,
                height = 27.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 11.dp, bottom = 11.dp)
                    .focusRequester(watchFocus)
                    .focusProperties {
                        left = cardFocus
                        if (lastInRow) right = FocusRequester.Cancel
                    },
            )
        }
    }
}
