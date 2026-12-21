package io.betterstremio.tv.ui

import android.net.Uri
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.stremio.core.Field
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.rememberCoreState
import kotlinx.coroutines.delay
import java.net.URLEncoder
import com.stremio.core.models.Player as CorePlayer

private const val SERVER = "http://127.0.0.1:11470"
private const val SEEK_STEP_MS = 10_000L

private enum class Panel { NONE, SUBTITLES, AUDIO, SPEED }

private data class TrackChoice(val label: String, val detail: String?, val selected: Boolean, val apply: () -> Unit)

@Composable
fun PlayerScreen(screen: Screen.Play) {
    val nav = navigator()
    val context = LocalContext.current
    val view = LocalView.current
    val core by rememberCoreState(Field.PLAYER) { StremioCore.get(it, CorePlayer) }

    LaunchedEffect(screen) { Actions.loadPlayer(screen.stream, screen.streamRequest, screen.metaRequest, screen.subtitlesPath) }

    val exo = remember {
        ExoPlayer.Builder(context)
            .setRenderersFactory(DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
            .setSeekBackIncrementMs(SEEK_STEP_MS)
            .setSeekForwardIncrementMs(SEEK_STEP_MS)
            .build()
    }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var panel by remember { mutableStateOf(Panel.NONE) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var speed by remember { mutableFloatStateOf(1f) }
    var externalSubtitle by remember { mutableStateOf<String?>(null) }
    var mediaUrl by remember { mutableStateOf<String?>(null) }
    var ended by remember { mutableStateOf(false) }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                view.keepScreenOn = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                if (state == Player.STATE_READY) duration = exo.duration.coerceAtLeast(0)
                if (state == Player.STATE_ENDED) ended = true
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                Actions.playerPaused(!playWhenReady)
            }

            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
            }

            override fun onPlayerError(e: PlaybackException) {
                error = e.errorCodeName + (e.cause?.message?.let { ": $it" } ?: "")
            }
        }
        exo.addListener(listener)
        val settings = runCatching { StremioCore.ctx().profile.settings }.getOrNull()
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .apply {
                settings?.audioLanguage?.takeIf { it.isNotBlank() }?.let { setPreferredAudioLanguage(it) }
                settings?.subtitlesLanguage?.takeIf { it.isNotBlank() }?.let { setPreferredTextLanguage(it) }
            }
            .build()
        onDispose {
            exo.removeListener(listener)
            if (duration > 0) Actions.playerTime(exo.currentPosition, duration)
            exo.release()
            view.keepScreenOn = false
            Actions.unload(Field.PLAYER)
        }
    }

    // The core turns the stream (a torrent, say) into a URL on the streaming server.
    val converted = core?.stream?.ready
    val coreError = core?.stream?.error?.message
    LaunchedEffect(converted?.url?.url, converted?.tramvai?.infoHash) {
        val url = converted?.url?.url ?: converted?.tramvai?.let { tramvai ->
            "$SERVER/${tramvai.infoHash}/${tramvai.fileIdx ?: -1}"
        } ?: screen.stream.url?.url ?: return@LaunchedEffect
        if (url == mediaUrl) return@LaunchedEffect
        mediaUrl = url
        val resumeAt = core?.libraryItem?.state?.let { state ->
            val videoId = screen.subtitlesPath?.id
            if (state.videoId == videoId && state.timeOffset > 0 && state.duration > 0 && state.timeOffset < state.duration * 0.95) state.timeOffset else null
        } ?: screen.startAt
        exo.setMediaItem(MediaItem.fromUri(url), resumeAt)
        exo.prepare()
        exo.playWhenReady = true
    }

    // Progress for the library and Continue Watching.
    LaunchedEffect(exo) {
        var lastReport = 0L
        while (true) {
            position = exo.currentPosition
            if (exo.duration > 0) duration = exo.duration
            val now = System.currentTimeMillis()
            if (playing && duration > 0 && now - lastReport > 2000) {
                Actions.playerTime(position, duration)
                lastReport = now
            }
            if (playing && panel == Panel.NONE && controlsVisible && now - lastInteraction > 4500) controlsVisible = false
            delay(500)
        }
    }

    val nextVideo = core?.nextVideo
    LaunchedEffect(ended) {
        if (!ended) return@LaunchedEffect
        Actions.playerEnded()
        val meta = core?.metaItem?.ready
        if (nextVideo != null && meta != null) {
            nav.replace(Screen.Details(meta.type, meta.id, nextVideo.id))
        } else {
            nav.pop()
        }
    }

    fun touch() {
        lastInteraction = System.currentTimeMillis()
        controlsVisible = true
    }

    fun seekBy(delta: Long) {
        val target = (exo.currentPosition + delta).coerceIn(0, if (exo.duration > 0) exo.duration else Long.MAX_VALUE)
        exo.seekTo(target)
        position = target
        if (duration > 0) Actions.playerSeek(target, duration)
        touch()
    }

    fun setExternalSubtitle(url: String?, lang: String?) {
        val current = exo.currentPosition
        val item = MediaItem.Builder().setUri(mediaUrl ?: return).apply {
            if (url != null) {
                setSubtitleConfigurations(
                    listOf(
                        MediaItem.SubtitleConfiguration.Builder(Uri.parse("$SERVER/subtitles.vtt?from=${URLEncoder.encode(url, "UTF-8")}"))
                            .setMimeType(MimeTypes.TEXT_VTT)
                            .setLanguage(lang)
                            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED)
                            .build(),
                    ),
                )
            }
        }.build()
        externalSubtitle = url
        exo.setMediaItem(item, current)
        exo.prepare()
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, url == null)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .build()
    }

    BackHandler {
        when {
            panel != Panel.NONE -> panel = Panel.NONE
            controlsVisible && playing -> controlsVisible = false
            else -> nav.pop()
        }
    }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key.nativeKeyCode) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_SPACE -> { exo.playWhenReady = !exo.playWhenReady; touch(); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> { exo.playWhenReady = true; touch(); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> { exo.playWhenReady = false; touch(); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(SEEK_STEP_MS * 3); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-SEEK_STEP_MS * 3); true }
                    else -> {
                        if (!controlsVisible && panel == Panel.NONE) {
                            when (event.key) {
                                Key.DirectionLeft -> { seekBy(-SEEK_STEP_MS); true }
                                Key.DirectionRight -> { seekBy(SEEK_STEP_MS); true }
                                Key.DirectionCenter, Key.Enter, Key.DirectionUp, Key.DirectionDown -> {
                                    touch()
                                    runCatching { playFocus.requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        } else {
                            lastInteraction = System.currentTimeMillis()
                            false
                        }
                    }
                }
            }
            .focusable(),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exo
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setKeepContentOnPlayerReset(true)
                }
            },
            update = { it.resizeMode = resizeMode },
            modifier = Modifier.fillMaxSize(),
        )

        val message = error ?: coreError
        if (message != null) {
            CenteredMessage("Can't play this stream.\n$message")
        } else if (buffering) {
            CenteredMessage(if (converted == null && screen.stream.url == null) "Preparing stream…" else "Loading…")
        }

        AnimatedVisibility(controlsVisible || panel != Panel.NONE, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.45f)
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))),
                )
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp, vertical = 30.dp),
                ) {
                    Text(screen.title, style = Type.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(14.dp))
                    SeekBar(position, duration, onSeek = { seekBy(it) })
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ControlButton(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, Modifier.focusRequester(playFocus)) {
                            exo.playWhenReady = !exo.playWhenReady
                            touch()
                        }
                        if (nextVideo != null) {
                            ControlButton(Icons.Filled.SkipNext) {
                                val meta = core?.metaItem?.ready
                                if (meta != null) {
                                    Actions.playerNextVideo()
                                    nav.replace(Screen.Details(meta.type, meta.id, nextVideo.id))
                                }
                            }
                        }
                        ControlButton(Icons.Outlined.FastRewind) { seekBy(-SEEK_STEP_MS * 3) }
                        Spacer(Modifier.width(16.dp))
                        ControlButton(Icons.Outlined.ClosedCaption) { panel = Panel.SUBTITLES }
                        ControlButton(Icons.Outlined.Audiotrack) { panel = Panel.AUDIO }
                        ControlButton(Icons.Outlined.Speed) { panel = Panel.SPEED }
                        ControlButton(Icons.Outlined.AspectRatio) {
                            resizeMode = when (resizeMode) {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            touch()
                        }
                        Spacer(Modifier.weight(1f))
                        Text("${formatTime(position)} / ${formatTime(duration)}", style = Type.label)
                    }
                }
            }
        }

        if (panel != Panel.NONE) {
            val choices: List<TrackChoice> = when (panel) {
                Panel.SUBTITLES -> buildList {
                    add(TrackChoice("Off", null, externalSubtitle == null && !hasSelected(tracks, C.TRACK_TYPE_TEXT)) {
                        if (externalSubtitle != null) setExternalSubtitle(null, null)
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                    })
                    addAll(embeddedChoices(exo, tracks, C.TRACK_TYPE_TEXT).filter { externalSubtitle == null || !it.selected })
                    core?.subtitles.orEmpty().forEach { source ->
                        source.ready?.subtitles.orEmpty().forEach { subtitle ->
                            add(TrackChoice(languageName(subtitle.lang), source.title, externalSubtitle == subtitle.url) {
                                setExternalSubtitle(subtitle.url, subtitle.lang)
                            })
                        }
                    }
                }
                Panel.AUDIO -> embeddedChoices(exo, tracks, C.TRACK_TYPE_AUDIO)
                Panel.SPEED -> listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { value ->
                    TrackChoice("${value}x", null, value == speed) {
                        speed = value
                        exo.setPlaybackSpeed(value)
                    }
                }
                Panel.NONE -> emptyList()
            }
            ChoicePanel(
                title = when (panel) { Panel.SUBTITLES -> "Subtitles"; Panel.AUDIO -> "Audio"; else -> "Speed" },
                choices = choices,
                onChosen = { choice ->
                    choice.apply()
                    panel = Panel.NONE
                    touch()
                },
            )
        }
    }

    LaunchedEffect(Unit) {
        runCatching { playFocus.requestFocus() }.onFailure { runCatching { rootFocus.requestFocus() } }
    }
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) runCatching { rootFocus.requestFocus() }
    }
}

private fun hasSelected(tracks: Tracks, type: Int) = tracks.groups.any { it.type == type && it.isSelected }

private fun embeddedChoices(exo: ExoPlayer, tracks: Tracks, type: Int): List<TrackChoice> = buildList {
    tracks.groups.filter { it.type == type }.forEach { group ->
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            val format = group.getTrackFormat(index)
            val label = format.label?.takeIf { it.isNotBlank() } ?: languageName(format.language)
            val detail = listOfNotNull(
                format.language?.let { languageName(it) }?.takeIf { it != label },
                format.sampleMimeType?.substringAfter('/')?.uppercase(),
                format.channelCount.takeIf { it > 0 }?.let { "${it}ch" },
            ).joinToString(" · ").ifEmpty { null }
            add(TrackChoice(label, detail, group.isTrackSelected(index)) {
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                    .build()
            })
        }
    }
}

private fun languageName(code: String?): String {
    if (code.isNullOrBlank() || code == "und") return "Unknown"
    val locale = java.util.Locale.forLanguageTag(code)
    return locale.getDisplayLanguage(java.util.Locale.ENGLISH).takeIf { it.isNotBlank() && it != code } ?: code
}

fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun SeekBar(position: Long, duration: Long, onSeek: (Long) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Box(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> { onSeek(-SEEK_STEP_MS); true }
                    Key.DirectionRight -> { onSeek(SEEK_STEP_MS); true }
                    else -> false
                }
            }
            .focusable(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (focused) 6.dp else 4.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0x55FFFFFF)),
        ) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Palette.accent))
        }
        Box(Modifier.fillMaxWidth(fraction), contentAlignment = Alignment.CenterEnd) {
            Box(
                Modifier
                    .size(if (focused) 18.dp else 12.dp)
                    .clip(CircleShape)
                    .background(if (focused) Color.White else Palette.accentSoft),
            )
        }
    }
}

@Composable
private fun ControlButton(icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .padding(end = 10.dp)
            .size(44.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(icon, null, modifier = Modifier.size(24.dp)) }
    }
}

@Composable
private fun ChoicePanel(title: String, choices: List<TrackChoice>, onChosen: (TrackChoice) -> Unit) {
    val first = remember { FocusRequester() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier
                .fillMaxHeight()
                .width(340.dp)
                .background(Color(0xF0141219))
                .padding(24.dp),
        ) {
            Text(title, style = Type.rowTitle)
            Spacer(Modifier.height(14.dp))
            if (choices.isEmpty()) Text("None available", style = Type.body.copy(color = Palette.textDim))
            val focusIndex = choices.indexOfFirst { it.selected }.coerceAtLeast(0)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(choices.size) { index ->
                    val choice = choices[index]
                    Surface(
                        onClick = { onChosen(choice) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (index == focusIndex) Modifier.focusRequester(first) else Modifier),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (choice.selected) Palette.surfaceHigh else Color.Transparent,
                            contentColor = Palette.text,
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black,
                        ),
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                            Text((if (choice.selected) "✓  " else "") + choice.label, style = Type.label.copy(color = Color.Unspecified))
                            choice.detail?.let { Text(it, style = Type.small.copy(color = Color.Unspecified)) }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(choices.size) { runCatching { first.requestFocus() } }
}
