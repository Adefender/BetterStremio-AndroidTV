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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.snapshotFlow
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.Format
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.type.AssRenderType
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.stremio.core.Field
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.SkipKind
import io.betterstremio.tv.core.SkipPart
import io.betterstremio.tv.core.SkipSettings
import io.betterstremio.tv.core.SkipTimes
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.chooseSubtitle
import io.betterstremio.tv.core.sameLanguage
import io.betterstremio.tv.core.rememberCoreState
import io.betterstremio.tv.core.videoParams
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import com.stremio.core.models.Player as CorePlayer

private const val SERVER = "http://127.0.0.1:11470"
private const val SEEK_STEP_MS = 10_000L
/** How long OK skips instead of pausing, once an opening or ending begins. */
private const val SKIP_PROMPT_MS = 10_000L
/** With more than this after the ending there's a scene or preview to see before the next episode. */
private const val AFTER_ENDING_MS = 25_000L

private enum class Panel { NONE, SUBTITLES, STYLE, AUDIO, SPEED }

private data class TrackChoice(val label: String, val detail: String?, val selected: Boolean, val keepOpen: Boolean = false, val apply: () -> Unit)

@Composable
fun PlayerScreen(screen: Screen.Play) {
    val nav = navigator()
    val context = LocalContext.current
    val view = LocalView.current
    val core by rememberCoreState(Field.PLAYER) { StremioCore.get(it, CorePlayer) }

    LaunchedEffect(screen) { Actions.loadPlayer(screen.stream, screen.streamRequest, screen.metaRequest, screen.subtitlesPath) }

    var style by remember { mutableStateOf(SubtitleStyle.load(context)) }
    val delay = remember { SubtitleDelay() }
    var delayMs by remember { mutableLongStateOf(0L) }
    // Styled subtitles (signs, on-screen text, karaoke) are drawn by libass over the video.
    val ass = remember { AssHandler(AssRenderType.OVERLAY_OPEN_GL, AssHandlerConfig(cacheSize = 48, maxRenderPixels = 1920 * 1080)) }
    val exo = remember {
        subtitlePlayer(context, ass, delay) { style.keepAssStyle }
            .setSeekBackIncrementMs(SEEK_STEP_MS)
            .setSeekForwardIncrementMs(SEEK_STEP_MS)
            .build()
            .also { ass.init(it) }
    }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var started by remember { mutableStateOf(false) }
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
                if (state == Player.STATE_READY) started = true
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
                // First choice, then second.
                fun choices(vararg languages: String?) = languages.filterNot { it.isNullOrBlank() }.filterNotNull().toTypedArray()
                setPreferredAudioLanguages(*choices(settings?.audioLanguage, settings?.secondaryAudioLanguage))
                setPreferredTextLanguages(*choices(settings?.subtitlesLanguage, settings?.secondarySubtitlesLanguage))
            }
            .build()
        onDispose {
            exo.removeListener(listener)
            if (duration > 0) Actions.playerTime(exo.currentPosition, duration)
            exo.release()
            ass.release()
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
        // The library item (with the saved position) arrives with the title's details.
        withTimeoutOrNull(4000) { snapshotFlow { core?.libraryItem }.first { it != null } }
        mediaUrl = url
        val resumeAt = core?.libraryItem?.state?.let { state ->
            val videoId = screen.subtitlesPath?.id
            if (state.videoId == videoId && state.timeOffset > 0 && state.duration > 0 && state.timeOffset < state.duration * 0.95) state.timeOffset else null
        } ?: screen.startAt
        exo.setMediaItem(MediaItem.fromUri(url), resumeAt)
        exo.prepare()
        exo.playWhenReady = true
    }

    // The core asks the add-ons for subtitles once it has these. Only when the video really plays:
    // some add-ons mark the episode as watched on that request.
    LaunchedEffect(started, mediaUrl) {
        val url = mediaUrl?.takeIf { started } ?: return@LaunchedEffect
        val tramvai = converted?.tramvai
        Actions.playerVideoParams(videoParams(SERVER, screen.stream, url, tramvai?.infoHash, tramvai?.fileIdx?.toInt()))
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
    val continueFrom = Screen.ContinueFrom(screen.streamRequest?.base, screen.stream.behaviorHints.bingeGroup)
    LaunchedEffect(ended) {
        if (!ended) return@LaunchedEffect
        Actions.playerEnded()
        val meta = core?.metaItem?.ready
        if (nextVideo != null && meta != null) {
            nav.replace(Screen.Details(meta.type, meta.id, nextVideo.id, continueFrom))
        } else {
            nav.pop()
        }
    }

    fun playNext() {
        val meta = core?.metaItem?.ready ?: return
        Actions.playerNextVideo()
        nav.replace(Screen.Details(meta.type, meta.id, (nextVideo ?: return).id, continueFrom))
    }

    // Set once the viewer picks subtitles, or the automatic choice is made.
    var subtitlesChosen by remember { mutableStateOf(false) }

    // Seeking brings up the controls on the seek bar, anything else on Play.
    var seekFocused by remember { mutableStateOf(false) }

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

    val skipSettings = remember { SkipSettings.load(context) }
    var skipParts by remember { mutableStateOf(emptyList<SkipPart>()) }
    LaunchedEffect(started, duration > 0) {
        if (!started || duration <= 0 || skipSettings.order.sources.isEmpty()) return@LaunchedEffect
        val videoId = screen.subtitlesPath?.id ?: screen.streamRequest?.path?.id
        // The episode list, for shows numbered across seasons.
        withTimeoutOrNull(4000) { snapshotFlow { core?.metaItem?.ready }.first { it != null } }
        val episodes = core?.metaItem?.ready?.videos.orEmpty().mapNotNull { video -> video.seriesInfo?.let { it.season.toInt() to it.episode.toInt() } }
        skipParts = SkipTimes.load(context, videoId, duration, skipSettings.order, episodes)
    }
    val endingLeadsOn = { part: SkipPart -> nextVideo != null && duration - part.endMs < AFTER_ENDING_MS }
    val skipPart = SkipTimes.partAt(skipParts, position)
        // Without a next episode there's nothing after the ending to skip to.
        ?.takeIf { it.kind != SkipKind.ENDING || endingLeadsOn(it) || duration - it.endMs > 5_000 }
    val skipLabel = when (skipPart?.kind) {
        SkipKind.RECAP -> "Skip Recap"
        SkipKind.INTRO -> "Skip Intro"
        SkipKind.ENDING -> if (endingLeadsOn(skipPart)) "Next Episode" else "Skip Ending"
        null -> null
    }
    // While this is set and the controls are hidden, OK skips. Later the button is among the controls.
    var skipPrompt by remember { mutableStateOf(false) }
    var skipFocused by remember { mutableStateOf(false) }

    fun skip(part: SkipPart) {
        skipPrompt = false
        skipFocused = false
        if (part.kind == SkipKind.ENDING && endingLeadsOn(part)) return playNext()
        exo.seekTo(part.endMs)
        position = part.endMs
        Actions.playerSeek(part.endMs, duration)
        controlsVisible = false
    }

    val skippedAlone = remember { mutableSetOf<SkipPart>() }
    LaunchedEffect(skipPart) {
        skipPrompt = skipPart != null
        if (skipPart == null) return@LaunchedEffect
        // Once: who goes back wants to see it.
        if (skipSettings.automatic && skipPart.kind != SkipKind.ENDING && skippedAlone.add(skipPart)) return@LaunchedEffect skip(skipPart)
        var left = SKIP_PROMPT_MS
        while (left > 0) {
            delay(250)
            if (playing && !controlsVisible) left -= 250
        }
        skipPrompt = false
    }

    val styledTrack = style.keepAssStyle && tracks.groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected && it.getTrackFormat(0).isAss }
    val hasAssTrack = tracks.groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected && it.getTrackFormat(0).isAss }
    val subtitleLanguages = remember {
        runCatching { StremioCore.ctx().profile.settings.let { listOf(it.subtitlesLanguage, it.secondarySubtitlesLanguage) } }.getOrDefault(emptyList())
    }
    LaunchedEffect(tracks, style.size, style.keepAssStyle) { ass.render?.setFontScale(style.size / 100f) }

    /** Remembers the tracks, delay and speed for this show, as the core does for the other apps. */
    var savedState by remember { mutableStateOf<CorePlayer.StreamState?>(null) }
    fun saveChoice(
        subtitle: CorePlayer.SubtitleTrack? = savedState?.subtitleTrack,
        audio: CorePlayer.AudioTrack? = savedState?.audioTrack,
    ) {
        val next = (savedState ?: core?.streamState ?: CorePlayer.StreamState()).copy(
            subtitleTrack = subtitle, audioTrack = audio, subtitleDelay = delayMs, playbackSpeed = speed,
        )
        savedState = next
        Actions.playerStreamState(next)
    }

    fun changeDelay(value: Long) {
        delayMs = value
        delay.us = value * 1000
        saveChoice()
    }

    fun setExternalSubtitle(url: String?, lang: String?) {
        val current = exo.currentPosition
        val item = MediaItem.Builder().setUri(mediaUrl ?: return).apply {
            if (url != null) {
                setSubtitleConfigurations(
                    listOf(
                        // ASS files keep their styling; the server converts everything else to VTT.
                        (if (Uri.parse(url).path.orEmpty().lowercase().let { it.endsWith(".ass") || it.endsWith(".ssa") }) {
                            MediaItem.SubtitleConfiguration.Builder(Uri.parse(url)).setMimeType(MimeTypes.TEXT_SSA)
                        } else {
                            MediaItem.SubtitleConfiguration.Builder(Uri.parse("$SERVER/subtitles.vtt?from=${URLEncoder.encode(url, "UTF-8")}")).setMimeType(MimeTypes.TEXT_VTT)
                        })
                            .setId(EXTERNAL_ID)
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

    /** Prepares again at the same position, to read the subtitles the other way. */
    fun reloadSubtitles() {
        exo.setMediaItem(exo.currentMediaItem ?: return, exo.currentPosition)
        exo.prepare()
    }

    // An add-on's subtitle joins the file's own tracks once prepared again: select it then.
    LaunchedEffect(tracks, externalSubtitle) {
        if (externalSubtitle == null) return@LaunchedEffect
        val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.getTrackFormat(0).id.orEmpty().endsWith(EXTERNAL_ID) }
        if (group != null && !group.isSelected) exo.select(group, 0)
    }

    // The tracks chosen for this show before, else full dialogue in the first language, else in the second:
    // each time the file's own, or an add-on's when it has none.
    val restored = core?.streamState
    LaunchedEffect(tracks, core?.subtitles, restored) {
        if (subtitlesChosen || tracks.isEmpty) return@LaunchedEffect
        if (savedState == null && restored != null) {
            savedState = restored
            restored.subtitleDelay?.let { delayMs = it; delay.us = it * 1000 }
            restored.playbackSpeed?.takeIf { it > 0f }?.let { speed = it; exo.setPlaybackSpeed(it) }
            restored.audioTrack?.let { audio ->
                val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                (groups.firstOrNull { it.getTrackFormat(0).id == audio.id && sameLanguage(it.getTrackFormat(0).language, audio.language) }
                    ?: groups.firstOrNull { sameLanguage(it.getTrackFormat(0).language, audio.language) })?.let { exo.select(it, 0) }
            }
        }
        val texts = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isTrackSupported(0) }
        val external = core?.subtitles.orEmpty().flatMap { it.ready?.subtitles.orEmpty() }
        val stillLoading = core?.videoParams == null || core?.subtitles.orEmpty().any { it.loading != null }
        val saved = restored?.subtitleTrack
        if (saved != null && !saved.embedded) {
            val match = external.firstOrNull { it.id == saved.id } ?: external.firstOrNull { !stillLoading && sameLanguage(it.lang, saved.language) }
            if (match != null) {
                subtitlesChosen = true
                setExternalSubtitle(match.url, match.lang)
                return@LaunchedEffect
            }
            if (stillLoading) return@LaunchedEffect
        }
        texts.firstOrNull { saved?.embedded == true && it.getTrackFormat(0).id == saved.id && sameLanguage(it.getTrackFormat(0).language, saved.language) }?.let {
            subtitlesChosen = true
            exo.select(it, 0)
            return@LaunchedEffect
        }
        // While add-ons are still answering, the player already shows the file's track in the second language.
        val choice = chooseSubtitle(
            listOf(saved?.language) + subtitleLanguages,
            stillLoading,
            embedded = { language -> texts.filter { sameLanguage(it.getTrackFormat(0).language, language) }.minByOrNull { dialogueRank(it.getTrackFormat(0)) } },
            external = { language -> external.firstOrNull { sameLanguage(it.lang, language) } },
        ) ?: return@LaunchedEffect
        subtitlesChosen = true
        choice.embedded?.let { exo.select(it, 0) }
        choice.external?.let { setExternalSubtitle(it.url, it.lang) }
    }

    fun goBack() {
        when {
            panel == Panel.STYLE -> panel = Panel.SUBTITLES
            panel != Panel.NONE -> {
                panel = Panel.NONE
                lastInteraction = System.currentTimeMillis()
            }
            controlsVisible && playing -> controlsVisible = false
            !controlsVisible && skipPrompt -> skipPrompt = false
            else -> nav.pop()
        }
    }
    // Android 16 delivers one press twice: as a key and as a back gesture.
    val lastBack = remember { longArrayOf(0L) }
    fun backPressed(acts: Boolean) {
        val now = android.os.SystemClock.uptimeMillis()
        val again = now - lastBack[0] < 300
        lastBack[0] = now
        if (acts && !again) goBack()
    }
    BackHandler { backPressed(true) }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    // The button focus returns to when its panel closes.
    val panelFocus = remember { Panel.entries.associateWith { FocusRequester() } }
    var lastPanel by remember { mutableStateOf(Panel.NONE) }
    fun open(next: Panel) {
        lastPanel = next
        panel = next
    }

    fun togglePlay() {
        exo.playWhenReady = !exo.playWhenReady
        touch()
    }
    // OK pressed while the controls were hidden: focus moves to the play button before the key is
    // released, and the rest of that press must not click it.
    var okHeld by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Back) {
                    // Compose would spend the first Back on moving focus out of the controls.
                    backPressed(event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0)
                    return@onPreviewKeyEvent true
                }
                if (okHeld && event.key.isOk) {
                    if (event.type == KeyEventType.KeyUp) okHeld = false
                    if (event.type == KeyEventType.KeyUp || event.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key.nativeKeyCode) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_SPACE -> { togglePlay(); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> { exo.playWhenReady = true; touch(); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> { exo.playWhenReady = false; touch(); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(SEEK_STEP_MS * 3); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-SEEK_STEP_MS * 3); true }
                    else -> {
                        if (!controlsVisible && panel == Panel.NONE) {
                            when (event.key) {
                                Key.DirectionLeft -> { seekFocused = true; seekBy(-SEEK_STEP_MS); true }
                                Key.DirectionRight -> { seekFocused = true; seekBy(SEEK_STEP_MS); true }
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                    seekFocused = false
                                    okHeld = true
                                    if (skipPrompt && skipPart != null) skip(skipPart) else togglePlay()
                                    true
                                }
                                Key.DirectionUp, Key.DirectionDown -> {
                                    seekFocused = false
                                    touch()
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
                    subtitleView?.withAssSupport(ass)
                }
            },
            update = {
                it.resizeMode = resizeMode
                it.subtitleView?.apply(style, controlsVisible = controlsVisible || (panel != Panel.NONE && panel != Panel.STYLE))
                // The preview takes their place while the style panel is open.
                it.subtitleView?.visibility = if (panel == Panel.STYLE && !styledTrack) android.view.View.INVISIBLE else android.view.View.VISIBLE
            },
            modifier = Modifier.fillMaxSize(),
        )

        val message = error ?: coreError
        if (message != null) {
            CenteredMessage("Can't play this stream.\n$message")
        } else if (buffering) {
            // The backdrop only before the first frame; later pauses keep the picture.
            LoadingLogo(screen.logo, screen.name, screen.background.takeIf { !started })
        }

        AnimatedVisibility((controlsVisible || panel != Panel.NONE) && panel != Panel.STYLE, enter = fadeIn(), exit = fadeOut()) {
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
                    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(screen.title, style = Type.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (skipPart != null && skipLabel != null) {
                            Spacer(Modifier.width(16.dp))
                            SkipButton(skipLabel, Modifier.onFocusChanged { skipFocused = it.isFocused }) { skip(skipPart) }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    SeekBar(position, duration, onSeek = { seekBy(it) }, onOk = { togglePlay() }, modifier = Modifier.focusRequester(seekFocus))
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ControlButton(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, Modifier.focusRequester(playFocus)) { togglePlay() }
                        if (nextVideo != null) {
                            ControlButton(Icons.Filled.SkipNext) { playNext() }
                        }
                        ControlButton(Icons.Outlined.FastRewind) { seekBy(-SEEK_STEP_MS * 3) }
                        Spacer(Modifier.width(16.dp))
                        ControlButton(Icons.Outlined.ClosedCaption, Modifier.focusRequester(panelFocus.getValue(Panel.SUBTITLES))) { open(Panel.SUBTITLES) }
                        ControlButton(Icons.Outlined.Audiotrack, Modifier.focusRequester(panelFocus.getValue(Panel.AUDIO))) { open(Panel.AUDIO) }
                        ControlButton(Icons.Outlined.Speed, Modifier.focusRequester(panelFocus.getValue(Panel.SPEED))) { open(Panel.SPEED) }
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

        AnimatedVisibility(
            skipPrompt && skipPart != null && !controlsVisible && panel == Panel.NONE,
            Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 90.dp),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            // The label is gone before it has faded out.
            val label = remember { skipLabel.orEmpty() }
            Row(
                Modifier.background(Color.White, RoundedCornerShape(10.dp)).padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.SkipNext, null, tint = Color.Black, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, style = Type.label.copy(color = Color.Black))
            }
        }

        if (panel == Panel.STYLE) {
            if (!styledTrack) SubtitlePreview(style, Modifier.fillMaxHeight().fillMaxWidth(0.64f))
            SubtitleStylePanel(
                style,
                onStyle = { next ->
                    val reload = next.keepAssStyle != style.keepAssStyle
                    style = next
                    next.save(context)
                    if (reload) reloadSubtitles()
                },
                delayMs = delayMs,
                onDelay = { changeDelay(it) },
                styledTrack = styledTrack || (!style.keepAssStyle && hasAssTrack),
            )
        } else if (panel != Panel.NONE) {
            val choices: List<TrackChoice> = when (panel) {
                Panel.SUBTITLES -> buildList {
                    add(TrackChoice("Style and delay…", "Size, position, colours, timing", false, keepOpen = true) { panel = Panel.STYLE })
                    add(TrackChoice("Off", null, externalSubtitle == null && !hasSelected(tracks, C.TRACK_TYPE_TEXT)) {
                        subtitlesChosen = true
                        if (externalSubtitle != null) setExternalSubtitle(null, null)
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                        saveChoice(subtitle = null)
                    })
                    // The chosen languages first, then the file's own tracks, then the add-ons'.
                    val embedded = embeddedChoices(exo, tracks, C.TRACK_TYPE_TEXT) { format ->
                        subtitlesChosen = true
                        externalSubtitle = null
                        saveChoice(subtitle = CorePlayer.SubtitleTrack(id = format.id.orEmpty(), embedded = true, language = format.language))
                    }.filter { !it.second.id.orEmpty().endsWith(EXTERNAL_ID) }
                    val external = core?.subtitles.orEmpty().flatMap { source ->
                        source.ready?.subtitles.orEmpty().map { subtitle ->
                            subtitle.lang to TrackChoice(languageName(subtitle.lang), listOfNotNull(source.title, subtitle.name).joinToString(" · "), externalSubtitle == subtitle.url) {
                                subtitlesChosen = true
                                setExternalSubtitle(subtitle.url, subtitle.lang)
                                saveChoice(subtitle = CorePlayer.SubtitleTrack(id = subtitle.id, embedded = false, language = subtitle.lang))
                            }
                        }
                    }
                    val all = embedded.map { it.second.language to it.first } + external
                    addAll(all.sortedBy { track -> subtitleLanguages.indexOfFirst { sameLanguage(track.first, it) }.let { if (it < 0) subtitleLanguages.size else it } }.map { it.second })
                }
                Panel.AUDIO -> embeddedChoices(exo, tracks, C.TRACK_TYPE_AUDIO) { format ->
                    saveChoice(audio = CorePlayer.AudioTrack(id = format.id.orEmpty(), language = format.language))
                }.map { it.first }
                Panel.SPEED -> listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { value ->
                    TrackChoice("${value}x", null, value == speed) {
                        speed = value
                        exo.setPlaybackSpeed(value)
                        saveChoice()
                    }
                }
                Panel.STYLE, Panel.NONE -> emptyList()
            }
            ChoicePanel(
                title = when (panel) { Panel.SUBTITLES -> "Subtitles"; Panel.AUDIO -> "Audio"; else -> "Speed" },
                choices = choices,
                onChosen = { choice ->
                    choice.apply()
                    if (!choice.keepOpen) panel = Panel.NONE
                    touch()
                },
            )
        }
    }

    // The part ended while its button had the focus.
    val skipGone = skipPart == null
    LaunchedEffect(skipGone) {
        if (skipGone && skipFocused) {
            skipFocused = false
            runCatching { playFocus.requestFocus() }
        }
    }

    LaunchedEffect(controlsVisible, panel) {
        if (panel != Panel.NONE) return@LaunchedEffect
        if (!controlsVisible) {
            runCatching { rootFocus.requestFocus() }
            return@LaunchedEffect
        }
        // The controls attach a frame or two after they become visible.
        val target = when {
            lastPanel != Panel.NONE -> panelFocus.getValue(lastPanel)
            seekFocused -> seekFocus
            else -> playFocus
        }
        lastPanel = Panel.NONE
        repeat(10) {
            if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(30)
        }
    }
}

private const val EXTERNAL_ID = "betterstremio-external"

private val Format.isAss get() = sampleMimeType == MimeTypes.TEXT_SSA || codecs == MimeTypes.TEXT_SSA

private fun ExoPlayer.select(group: Tracks.Group, index: Int) {
    trackSelectionParameters = trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(group.type, false)
        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
        .build()
}

/** Full dialogue first; then SDH and dub titles; signs-only and forced tracks last. */
private fun dialogueRank(format: Format): Int {
    val label = format.label.orEmpty().lowercase()
    return when {
        format.selectionFlags and C.SELECTION_FLAG_FORCED != 0 || Regex("sign|song|forced|karaoke").containsMatchIn(label) && !label.contains("full") && !label.contains("dialog") -> 3
        label.contains("dub") -> 2
        Regex("sdh|\\bcc\\b|hearing").containsMatchIn(label) -> 1
        else -> 0
    }
}

private fun hasSelected(tracks: Tracks, type: Int) = tracks.groups.any { it.type == type && it.isSelected }

private fun embeddedChoices(exo: ExoPlayer, tracks: Tracks, type: Int, onChosen: (Format) -> Unit): List<Pair<TrackChoice, Format>> = buildList {
    tracks.groups.filter { it.type == type }.forEach { group ->
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            val format = group.getTrackFormat(index)
            val label = format.label?.takeIf { it.isNotBlank() } ?: languageName(format.language)
            val detail = listOfNotNull(
                format.language?.let { languageName(it) }?.takeIf { it != label },
                if (type == C.TRACK_TYPE_AUDIO) codecName(format.sampleMimeType) else if (format.isAss) "Styled" else null,
                format.channelCount.takeIf { it > 0 }?.let { "${it}ch" },
            ).joinToString(" · ").ifEmpty { null }
            add(TrackChoice(label, detail, group.isTrackSelected(index)) {
                exo.select(group, index)
                onChosen(format)
            } to format)
        }
    }
}

private fun codecName(mimeType: String?): String? = when (mimeType) {
    null -> null
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital Plus"
    MimeTypes.AUDIO_AC3 -> "Dolby Digital"
    MimeTypes.AUDIO_TRUEHD -> "Dolby TrueHD"
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "DTS"
    MimeTypes.AUDIO_AAC -> "AAC"
    else -> mimeType.substringAfter('/').uppercase()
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

private val Key.isOk get() = this == Key.DirectionCenter || this == Key.Enter || this == Key.NumPadEnter

@Composable
private fun SeekBar(position: Long, duration: Long, onSeek: (Long) -> Unit, onOk: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Box(
        modifier
            .fillMaxWidth()
            .height(24.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (event.key.isOk) {
                    if (event.nativeKeyEvent.repeatCount == 0) onOk()
                    return@onPreviewKeyEvent true
                }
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
private fun SkipButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x55FFFFFF),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Row(Modifier.fillMaxHeight().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.SkipNext, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = Type.label.copy(color = Color.Unspecified))
        }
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
