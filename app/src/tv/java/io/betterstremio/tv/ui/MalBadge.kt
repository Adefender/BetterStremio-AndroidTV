package io.betterstremio.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.betterstremio.tv.core.Episode
import io.betterstremio.tv.core.MalEntry
import io.betterstremio.tv.core.MalProgress

/** Episodes watched on MyAnimeList, like 10/12. Nothing for titles that aren't on the list. */
@Composable
fun MalBadge(tile: Tile, modifier: Modifier = Modifier) {
    val list by MalProgress.list.collectAsState()
    Badge(remember(list, tile.id, tile.imdbId, tile.name, tile.poster) { list.ofTitle(tile.imdbId ?: tile.id, tile.name, tile.poster) }, modifier)
}

/** The same for the season that an episode belongs to. */
@Composable
fun MalBadge(episode: Episode, modifier: Modifier = Modifier) {
    val list by MalProgress.list.collectAsState()
    Badge(remember(list, episode) { list.ofEpisode(episode.showId, episode.season, episode.episode) }, modifier)
}

@Composable
private fun Badge(entry: MalEntry?, modifier: Modifier) {
    if (entry == null) return
    Text(
        entry.label,
        style = Type.small.copy(color = Color.White, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold),
        maxLines = 1,
        softWrap = false,
        modifier = modifier.background(Color(0xBF000000), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
