package io.betterstremio.tv.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.stremio.core.Field
import com.stremio.core.models.LoadableStreams
import com.stremio.core.models.MetaDetails
import com.stremio.core.types.addon.ResourcePath
import com.stremio.core.types.resource.MetaItem
import com.stremio.core.types.resource.MetaItemPreview
import com.stremio.core.types.resource.Stream
import com.stremio.core.types.resource.Video
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.rememberCoreState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DetailsScreen(screen: Screen.Details) {
    val nav = navigator()
    val context = LocalContext.current
    val details by rememberCoreState(Field.META_DETAILS) { StremioCore.get(it, MetaDetails) }

    // The episode whose streams are shown (series), or null for the episode list.
    var streamsFor by rememberSaveable { mutableStateOf(screen.videoId.takeIf { screen.continueFrom != null || screen.openStreams }) }
    // The episode opened last, so Back from its streams returns to it.
    var lastOpened by rememberSaveable { mutableStateOf(streamsFor) }
    LaunchedEffect(screen) { Actions.loadMetaDetails(screen.type, screen.id, streamsFor) }

    val loaded = details?.takeIf { it.selected?.metaPath?.id == screen.id }
    val meta = loaded?.metaItem?.ready
    val isSeries = meta != null && meta.videos.size > 1 || screen.type == "series"
    val showStreams = !isSeries || streamsFor != null

    BackHandler(enabled = isSeries && streamsFor != null) {
        streamsFor = null
        Actions.loadMetaDetails(screen.type, screen.id, null)
    }

    if (meta == null) {
        FocusHolder()
        val error = loaded?.metaItem?.error?.message
        CenteredMessage(if (error != null) "Couldn't load this title: $error" else "Loading…")
        return
    }

    val videos = remember(meta) { meta.videos.sortedWith(compareBy({ it.seriesInfo?.season ?: 0L }, { it.seriesInfo?.episode ?: 0L })) }
    val seasons = remember(videos) { videos.mapNotNull { it.seriesInfo?.season?.toInt() }.distinct().sortedWith(compareBy { if (it == 0) Int.MAX_VALUE else it }) }
    val startVideo = remember(meta, screen.videoId) {
        videos.firstOrNull { it.id == screen.videoId } ?: videos.firstOrNull { it.currentVideo } ?: videos.firstOrNull { (it.seriesInfo?.season ?: 0L) > 0L }
    }
    var season by rememberSaveable(meta.id) { mutableIntStateOf(startVideo?.seriesInfo?.season?.toInt() ?: seasons.firstOrNull() ?: 1) }
    var focusedVideo by remember(meta.id) { mutableStateOf(startVideo) }
    val selectedVideo = videos.firstOrNull { it.id == streamsFor }

    var playing by remember { mutableStateOf<Trailer?>(null) }

    // Back from the MAL page, the focus goes to its button instead of the episodes or streams.
    var openedMal by rememberSaveable { mutableStateOf(false) }
    var focusMal by remember { mutableStateOf(openedMal) }
    val streamsAtReturn = remember { streamsFor }
    val autoFocus = !focusMal || streamsFor != streamsAtReturn
    val malFocus = remember { FocusMemory(null) }
    LaunchedEffect(Unit) { openedMal = false }
    malFocus.Restore(ready = focusMal) { focusMal = false }

    val playStream: (Stream, LoadableStreams) -> Unit = { stream, source ->
        val videoId = streamsFor ?: meta.behaviorHints?.defaultVideoId ?: meta.id
        when {
            stream.externalUrl() != null -> openExternal(context, stream.externalUrl()!!)
            else -> nav.push(
                Screen.Play(
                    stream = stream,
                    streamRequest = source.request,
                    metaRequest = loaded.metaItem?.request,
                    subtitlesPath = ResourcePath(resource = "subtitles", type = meta.type, id = videoId, extra = emptyList()),
                    title = selectedVideo?.let { episodeTitle(meta, it) } ?: meta.name,
                    name = meta.name,
                    logo = meta.logo ?: metahubLogo(meta.id),
                    background = meta.background ?: metahubBackground(meta.id),
                ),
            )
        }
    }

    // Next episode: play the stream from the same add-on and release group without asking.
    var autoplayed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(loaded.streams, streamsFor) {
        val from = screen.continueFrom?.takeIf { it.bingeGroup != null && !autoplayed } ?: return@LaunchedEffect
        if (streamsFor != screen.videoId || loaded.selected?.streamPath?.id != screen.videoId) return@LaunchedEffect
        val source = loaded.streams.firstOrNull { it.request?.base == from.addon && it.ready != null } ?: return@LaunchedEffect
        val stream = source.ready!!.streams.firstOrNull { it.behaviorHints.bingeGroup == from.bingeGroup } ?: return@LaunchedEffect
        autoplayed = true
        playStream(stream, source)
    }

    Box(Modifier.fillMaxSize()) {
        DetailsArt(meta.background ?: metahubBackground(meta.id), Modifier.fillMaxSize())

        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 48.dp, top = 32.dp),
        ) {
            val logo = meta.logo ?: metahubLogo(meta.id)
            if (logo != null) {
                PosterImage(logo, Modifier.height(76.dp).width(300.dp), ContentScale.Fit, placeholder = Color.Transparent, alignment = Alignment.CenterStart)
                Spacer(Modifier.height(12.dp))
            }
            Text("${meta.name}${meta.releaseInfo?.let { " ($it)" } ?: ""}", style = Type.rowTitle.copy(fontSize = 24.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 48.dp))
            Spacer(Modifier.height(8.dp))
            val info = selectedVideo ?: focusedVideo?.takeIf { isSeries }
            if (info != null) {
                Text(episodeLine(info), style = DetailsLine, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 48.dp))
                info.overview?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = DetailsText, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(DetailsTextWidth))
                }
            } else {
                MetaLine(metaTile(meta), DetailsLine)
                meta.description?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = DetailsText, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(DetailsTextWidth))
                }
            }

            Spacer(Modifier.weight(1f))
            if (showStreams) {
                StreamsSection(loaded.streams, autoFocus = autoFocus, onPlay = playStream)
            } else {
                EpisodesSection(
                    seasons = seasons,
                    season = season,
                    onSeason = { season = it },
                    videos = videos.filter { (it.seriesInfo?.season?.toInt() ?: 0) == season },
                    initial = videos.firstOrNull { it.id == lastOpened } ?: startVideo,
                    autoFocus = autoFocus,
                    onFocused = { focusedVideo = it },
                    onOpen = { video ->
                        streamsFor = video.id
                        lastOpened = video.id
                        Actions.loadMetaDetails(meta.type, meta.id, video.id)
                    },
                )
            }
            Spacer(Modifier.height(20.dp))
            val malEpisode = (selectedVideo ?: focusedVideo?.takeIf { it.seriesInfo?.season?.toInt() == season })?.seriesInfo?.episode?.toInt()
            val mal = rememberMalTarget(meta.id, isSeries, season, malEpisode)
            ActionsRow(meta, mal, malFocus, onMal = { openedMal = true; nav.push(Screen.MalPage(it, meta.background ?: metahubBackground(meta.id))) }, onTrailer = {
                val trailers = meta.trailerStreams.mapNotNull { it.youTube?.ytId }.map { "https://www.youtube.com/watch?v=$it" }
                if (trailers.isNotEmpty()) playing = Trailer(trailers)
                else Toast.makeText(context, "No trailer", Toast.LENGTH_SHORT).show()
            })
            Spacer(Modifier.height(28.dp))
        }
    }
    playing?.let { TrailerPlayer(it) { playing = null } }
}

// Sizes of Stremio's TV app, for reading from the sofa.
private val DetailsLine = Type.meta.copy(fontSize = 15.sp, color = Palette.text)
private val DetailsText = Type.body.copy(fontSize = 15.sp, lineHeight = 18.sp, color = Palette.textDim)
private val DetailsTextWidth = 720.dp

private fun Stream.externalUrl(): String? = external?.let { it.androidTvUrl?.takeIf { u -> u.isNotBlank() } ?: it.externalUrl?.takeIf { u -> u.isNotBlank() } }
    ?: youTube?.ytId?.let { "https://www.youtube.com/watch?v=$it" }

fun openExternal(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show() }
}

private fun metaTile(meta: MetaItem) = Tile(
    id = meta.id,
    type = meta.type,
    name = meta.name,
    poster = meta.poster,
    background = meta.background,
    releaseInfo = meta.releaseInfo?.takeIf { it.isNotBlank() },
    runtime = meta.runtime?.takeIf { it.isNotBlank() },
    rating = meta.links.firstOrNull { it.category == "imdb" }?.name,
    genres = meta.links.filter { it.category == "Genres" }.map { it.name },
)

private val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.US)

private fun releasedDate(video: Video): Date? = video.released?.let { Date(it.seconds * 1000) }

fun episodeTitle(meta: MetaItem, video: Video): String {
    val info = video.seriesInfo
    return if (info != null) "${meta.name} - S%02dE%02d".format(info.season, info.episode) + (video.title?.takeIf { it.isNotBlank() }?.let { " - $it" } ?: "")
    else "${meta.name} - ${video.title}"
}

private fun episodeLine(video: Video): String = buildList {
    video.seriesInfo?.let { add("S%02dE%02d".format(it.season, it.episode)) }
    releasedDate(video)?.let { add(dateFormat.format(it)) }
    video.title?.takeIf { it.isNotBlank() }?.let { add(it) }
}.joinToString(" - ")

@Composable
private fun EpisodesSection(
    seasons: List<Int>,
    season: Int,
    onSeason: (Int) -> Unit,
    videos: List<Video>,
    initial: Video?,
    autoFocus: Boolean,
    onFocused: (Video) -> Unit,
    onOpen: (Video) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
        seasons.forEach { number ->
            ChipButton(if (number == 0) "Specials" else "Season $number", onClick = { onSeason(number) }, selected = number == season)
        }
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = videos.indexOfFirst { it.id == initial?.id }.coerceAtLeast(0))
    val firstFocus = remember { FocusRequester() }
    // The episode focus goes to first: the one to resume, or this season's first.
    val entryId = (videos.firstOrNull { it.id == initial?.id } ?: videos.firstOrNull())?.id
    val density = LocalDensity.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides remember { StartAlignedBringIntoView(with(density) { 8.dp.toPx() }) }) {
        LazyRow(
            state = listState,
            modifier = Modifier.focusRestorer(firstFocus),
            contentPadding = PaddingValues(start = 8.dp, end = 60.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(videos, key = { it.id }) { video ->
                EpisodeCard(
                    video,
                    onClick = { onOpen(video) },
                    onFocused = { onFocused(video) },
                    modifier = if (video.id == entryId) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
    LaunchedEffect(autoFocus) { if (autoFocus) runCatching { firstFocus.requestFocus() } }
}

@Composable
private fun EpisodeCard(video: Video, onClick: () -> Unit, onFocused: () -> Unit, modifier: Modifier = Modifier) {
    val upcoming = video.upcoming || (releasedDate(video)?.after(Date()) == true)
    Surface(
        onClick = onClick,
        modifier = modifier
            .width(230.dp)
            .height(130.dp)
            .onFocusChanged { if (it.isFocused) onFocused() },
        shape = ClickableSurfaceDefaults.shape(CardShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(3.dp, Palette.focusBorder), shape = CardShape)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Palette.surface, focusedContainerColor = Palette.surface),
    ) {
        Box(Modifier.fillMaxSize()) {
            // Under the thumbnail, for episodes without one (or whose image is missing).
            Icon(
                if (upcoming) Icons.Outlined.HourglassEmpty else Icons.Filled.PlayArrow,
                null,
                tint = Palette.textFaint,
                modifier = Modifier.align(Alignment.Center).size(40.dp),
            )
            PosterImage(video.thumbnail, Modifier.fillMaxSize(), placeholder = Color.Transparent)
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xCC1C1A24))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (video.watched) {
                    Icon(Icons.Filled.Check, null, modifier = Modifier.size(12.dp), tint = Color.White)
                    Spacer(Modifier.width(4.dp))
                }
                Text(video.seriesInfo?.let { "E${it.episode}" } ?: "", style = Type.label)
            }
            // The core gives percent.
            video.progress?.let { it.toFloat() / 100f }?.takeIf { it > 0f && it < 1f }?.let { progress ->
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(8.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0x66FFFFFF)),
                ) { Box(Modifier.fillMaxWidth(progress).height(4.dp).background(Color.White)) }
            }
        }
    }
}

@Composable
private fun StreamsSection(sources: List<LoadableStreams>, autoFocus: Boolean, onPlay: (Stream, LoadableStreams) -> Unit) {
    var selectedSource by remember(sources.map { it.request?.base }) { mutableIntStateOf(-1) }
    val ready = sources.filter { it.ready != null && it.ready!!.streams.isNotEmpty() }
    val loading = sources.any { it.loading != null }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
        ChipButton("All", onClick = { selectedSource = -1 }, selected = selectedSource == -1)
        ready.forEachIndexed { index, source ->
            ChipButton(source.title ?: "Add-on", onClick = { selectedSource = index }, selected = selectedSource == index)
        }
    }
    val entries = (if (selectedSource in ready.indices) listOf(ready[selectedSource]) else ready)
        .flatMap { source -> source.ready!!.streams.map { it to source } }
    if (entries.isEmpty()) {
        if (loading) FocusHolder()
        Text(
            if (loading) "Looking for streams…" else "No streams found. Install add-ons that provide streams for this title.",
            style = Type.body.copy(color = Palette.textDim),
            modifier = Modifier.height(130.dp).padding(top = 20.dp),
        )
        return
    }
    val firstFocus = remember { FocusRequester() }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides remember { StartAlignedBringIntoView(with(density) { 8.dp.toPx() }) }) {
        LazyRow(
            modifier = Modifier.focusRestorer(firstFocus),
            contentPadding = PaddingValues(start = 8.dp, end = 60.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(entries.size) { index ->
                val (stream, source) = entries[index]
                StreamCard(stream, onClick = { onPlay(stream, source) }, modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
            }
        }
    }
    LaunchedEffect(entries.isNotEmpty(), autoFocus) { if (autoFocus) runCatching { firstFocus.requestFocus() } }
}

@Composable
private fun StreamCard(stream: Stream, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier
            .width(380.dp)
            .heightIn(min = 130.dp, max = 130.dp)
            .onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.surface.copy(alpha = 0.92f),
            focusedContainerColor = Palette.surfaceHigh,
        ),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stream.name?.takeIf { it.isNotBlank() } ?: "Stream",
                style = Type.label,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(76.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                stream.description?.takeIf { it.isNotBlank() } ?: "",
                style = Type.small.copy(color = Palette.text, fontSize = 12.sp, lineHeight = 14.5.sp),
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (focused) Palette.success else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
        }
    }
}

@Composable
private fun ActionsRow(meta: MetaItem, mal: MalTarget?, malFocus: FocusMemory, onMal: (Int) -> Unit, onTrailer: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (meta.trailerStreams.isNotEmpty()) RoundIconButton(Icons.Outlined.Movie, onTrailer)
        RoundIconButton(
            if (meta.inLibrary) Icons.Outlined.BookmarkRemove else Icons.Outlined.BookmarkAdd,
            onClick = {
                if (meta.inLibrary) Actions.removeFromLibrary(meta.id) else Actions.addToLibrary(meta.toPreview())
            },
            active = meta.inLibrary,
        )
        RoundIconButton(
            if (meta.watched) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            onClick = { Actions.markMetaWatched(!meta.watched) },
            active = meta.watched,
        )
        if (mal != null) MalButton(mal, onClick = { onMal(mal.malId) }, Modifier.focusMemory(malFocus, "mal", true).focusProperties { right = FocusRequester.Cancel })
    }
}

fun MetaItem.toPreview() = MetaItemPreview(
    id = id,
    type = type,
    name = name,
    posterShape = posterShape,
    poster = poster,
    background = background,
    logo = logo,
    description = description,
    releaseInfo = releaseInfo,
    runtime = runtime,
    released = released,
    links = emptyList(),
    behaviorHints = behaviorHints,
    deepLinks = deepLinks,
    inLibrary = inLibrary,
    watched = watched,
    inCinema = false,
)
