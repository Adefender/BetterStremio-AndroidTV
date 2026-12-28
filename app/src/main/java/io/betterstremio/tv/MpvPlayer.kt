package io.betterstremio.tv

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import io.betterstremio.tv.ui.SubtitleDelay
import io.betterstremio.tv.ui.subtitlePlayer
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.type.AssRenderType
import org.json.JSONArray
import org.json.JSONObject

/**
 * ExoPlayer behind the mpv-style IPC protocol that stremio-video's ShellVideo speaks
 * to stremio-shell-ng (mpv-command / mpv-set-prop / mpv-observe-prop, answered with
 * mpv-prop-change / mpv-event-ended / mpv-event-video-ready signals).
 *
 * Must be used on the main thread.
 */
@UnstableApi
class MpvPlayer(
    context: Context,
    private val playerView: PlayerView,
    private val signal: (name: String, data: Any?) -> Unit,
    private val onPlayingChanged: (Boolean) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    internal val exo: ExoPlayer

    // Styled subtitles (signs, karaoke) are drawn by libass, unless the page asks for its own style.
    private val ass = AssHandler(AssRenderType.OVERLAY_OPEN_GL, AssHandlerConfig(cacheSize = 48, maxRenderPixels = 1920 * 1080))
    private val subtitleDelay = SubtitleDelay()
    private var keepAssStyle = true
    private var textColor = Color.WHITE
    private var backgroundColor = Color.TRANSPARENT
    private var outlineColor = Color.BLACK

    /** mpv-like props we keep only to echo back (ExoPlayer has no equivalent). */
    private val echoProps = mutableMapOf<String, Any?>(
        "sub-scale" to 1.0,
        "sub-pos" to 100,
        "sub-delay" to 0.0,
        "sub-bold" to false,
    )
    private var volume = 100.0
    private var muted = false
    private var loadId = 0
    private var videoReadySent = false
    private var hasMedia = false
    private var seeking = false
    private var lastDurationSec = -1.0

    /** Per-type ids like mpv: audio 1..n, sub 1..n, video 1..n. */
    private data class TrackRef(val type: Int, val group: TrackGroup, val index: Int)
    private val trackIds = mutableMapOf<String, TrackRef>()

    init {
        exo = subtitlePlayer(context, ass, subtitleDelay) { keepAssStyle }.build()
        ass.init(exo)
        exo.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true,
        )
        playerView.player = exo
        playerView.useController = false
        playerView.subtitleView?.withAssSupport(ass)
        applyCaptionStyle()
        playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    // ---------------------------------------------------------------- IPC entry points

    fun observeProp(name: String) {
        // ShellVideo waits for mpv-version before it loads anything.
        when (name) {
            "mpv-version" -> prop(name, "0.39.0-exoplayer")
            "ffmpeg-version" -> prop(name, "media3-1.9.0")
            "volume" -> prop(name, volume)
            "mute" -> prop(name, muted)
            "pause" -> prop(name, !exo.playWhenReady)
            "speed" -> prop(name, exo.playbackParameters.speed.toDouble())
            "sub-scale", "sub-pos", "sub-delay", "sub-bold" -> prop(name, echoProps[name])
        }
    }

    fun command(args: JSONArray) {
        when (args.optString(0)) {
            "loadfile" -> {
                val url = args.optString(1)
                var startSec = 0.0
                for (i in 2 until args.length()) {
                    val a = args.optString(i)
                    if (a.startsWith("start=")) {
                        startSec = a.removePrefix("start=").removePrefix("+").toDoubleOrNull() ?: 0.0
                    }
                }
                load(url, startSec)
            }
            "stop" -> stop()
            "seek" -> {
                val amount = args.optDouble(1, 0.0)
                val mode = args.optString(2, "relative")
                val target = if (mode.startsWith("absolute")) amount * 1000 else exo.currentPosition + amount * 1000
                seekTo(target.toLong())
            }
            else -> Log.d(TAG, "Unhandled mpv-command $args")
        }
    }

    fun setProp(name: String, value: Any?) {
        when (name) {
            "pause" -> exo.playWhenReady = !truthy(value)
            "time-pos" -> (value as? Number)?.let { seekTo((it.toDouble() * 1000).toLong()) }
            "speed" -> (value as? Number)?.let { exo.setPlaybackSpeed(it.toFloat()) }
            "volume" -> (value as? Number)?.let {
                volume = it.toDouble().coerceIn(0.0, 100.0)
                applyVolume()
                prop("volume", volume)
            }
            "mute" -> {
                muted = truthy(value)
                applyVolume()
                prop("mute", muted)
            }
            "aid" -> selectTrack(C.TRACK_TYPE_AUDIO, value)
            "sid" -> selectTrack(C.TRACK_TYPE_TEXT, value)
            "vid" -> selectTrack(C.TRACK_TYPE_VIDEO, value)
            "sub-scale" -> (value as? Number)?.let {
                echoProps[name] = it.toDouble()
                playerView.subtitleView?.setFractionalTextSize(
                    SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * it.toFloat()
                )
                prop(name, it.toDouble())
            }
            "sub-pos" -> (value as? Number)?.let {
                echoProps[name] = it.toDouble()
                // mpv: 100 = bottom. Map to SubtitleView's bottom padding fraction.
                val fraction = ((100.0 - it.toDouble()) / 100.0).coerceIn(0.0, 0.9).toFloat()
                playerView.subtitleView?.setBottomPaddingFraction(
                    SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION + fraction
                )
                prop(name, it.toDouble())
            }
            "sub-delay" -> (value as? Number)?.let {
                echoProps[name] = it.toDouble()
                subtitleDelay.us = (it.toDouble() * 1_000_000).toLong()
                prop(name, it.toDouble())
            }
            "sub-bold" -> {
                echoProps[name] = value
                applyCaptionStyle()
                prop(name, value)
            }
            // Sent before every load: "no" keeps the subtitles' own look, "strip" uses the viewer's.
            "sub-ass-override" -> {
                keepAssStyle = value == "no"
                applyCaptionStyle()
            }
            "sub-color" -> color(value)?.let { textColor = it; applyCaptionStyle() }
            "sub-back-color" -> color(value)?.let { backgroundColor = it; applyCaptionStyle() }
            "sub-border-color" -> color(value)?.let { outlineColor = it; applyCaptionStyle() }
            "keepaspect" -> if (!truthy(value)) playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                else if (playerView.resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FILL) playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            "panscan" -> (value as? Number)?.let {
                if (playerView.resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FILL) {
                    playerView.resizeMode = if (it.toDouble() >= 1.0) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            }
            // mpv-only knobs ShellVideo sets on every load: hwdec, vo, osc,
            // audio-spdif, force-media-title, ... Nothing to do for ExoPlayer.
            else -> Log.v(TAG, "Ignored mpv-set-prop $name=$value")
        }
    }

    private fun color(value: Any?): Int? = runCatching { Color.parseColor(value as String) }.getOrNull()

    private fun applyCaptionStyle() {
        val view = playerView.subtitleView ?: return
        view.setApplyEmbeddedStyles(keepAssStyle)
        view.setApplyEmbeddedFontSizes(false)
        val typeface = if (truthy(echoProps["sub-bold"])) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        view.setStyle(CaptionStyleCompat(textColor, backgroundColor, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, outlineColor, typeface))
    }

    fun togglePause() {
        if (hasMedia) exo.playWhenReady = !exo.playWhenReady
    }

    fun seekBy(ms: Long) {
        val end = exo.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        seekTo((exo.currentPosition + ms).coerceIn(0, end))
    }

    val isPlaying get() = exo.isPlaying

    /** Remote/lifecycle pause that keeps the UI in sync. */
    fun pause() {
        if (exo.playWhenReady) exo.playWhenReady = false
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        exo.removeListener(listener)
        exo.release()
    }

    // ---------------------------------------------------------------- playback

    private fun load(url: String, startSec: Double) {
        Log.i(TAG, "loadfile $url start=$startSec")
        loadId++
        videoReadySent = false
        hasMedia = true
        lastDurationSec = -1.0
        seeking = false
        trackIds.clear()
        // Subtitles start off; ShellVideo selects one explicitly.
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .build()
        signal("mpv-event-video-ready", JSONObject().put("loadId", loadId).put("ready", false))
        exo.setMediaItem(MediaItem.fromUri(url), (startSec * 1000).toLong())
        exo.prepare()
        exo.playWhenReady = true
        prop("path", url)
        prop("eof-reached", false)
        startTicker()
    }

    private fun stop() {
        if (!hasMedia) return
        hasMedia = false
        handler.removeCallbacks(ticker)
        exo.stop()
        exo.clearMediaItems()
        trackIds.clear()
        prop("track-list", JSONArray())
    }

    private fun seekTo(ms: Long) {
        if (!hasMedia) return
        seeking = true
        prop("seeking", true)
        exo.seekTo(ms.coerceAtLeast(0))
    }

    private fun applyVolume() {
        exo.volume = if (muted) 0f else (volume / 100.0).toFloat()
    }

    private fun selectTrack(type: Int, value: Any?) {
        val id = value?.toString()
        val builder = exo.trackSelectionParameters.buildUpon()
        if (id == null || id == "no" || id == "false") {
            builder.setTrackTypeDisabled(type, true)
        } else {
            val ref = trackIds["${typeName(type)}:$id"]
            builder.setTrackTypeDisabled(type, false)
            if (ref != null) {
                builder.setOverrideForType(TrackSelectionOverride(ref.group, ref.index))
            }
        }
        exo.trackSelectionParameters = builder.build()
    }

    // ---------------------------------------------------------------- events

    private val ticker = object : Runnable {
        override fun run() {
            if (!hasMedia) return
            prop("time-pos", exo.currentPosition / 1000.0)
            prop("demuxer-cache-time", exo.bufferedPosition / 1000.0)
            emitDuration()
            handler.postDelayed(this, 500)
        }
    }

    private fun startTicker() {
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun emitDuration() {
        val d = exo.duration
        if (d != C.TIME_UNSET && d > 0) {
            val sec = d / 1000.0
            if (sec != lastDurationSec) {
                lastDurationSec = sec
                prop("duration", sec)
            }
        }
    }

    private fun sendVideoReady() {
        if (videoReadySent || !hasMedia) return
        videoReadySent = true
        signal("mpv-event-video-ready", JSONObject().put("loadId", loadId).put("ready", true))
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (!hasMedia) return
            when (state) {
                Player.STATE_BUFFERING -> prop("paused-for-cache", true)
                Player.STATE_READY -> {
                    if (seeking) {
                        seeking = false
                        prop("seeking", false)
                    }
                    prop("paused-for-cache", false)
                    emitDuration()
                    // Audio-only streams never render a first frame.
                    if (exo.videoSize == VideoSize.UNKNOWN && !exo.currentTracks.containsType(C.TRACK_TYPE_VIDEO)) {
                        prop("video-params", JSONObject().put("w", 0).put("h", 0))
                        sendVideoReady()
                    }
                }
                Player.STATE_ENDED -> {
                    prop("eof-reached", true)
                    signal("mpv-event-ended", JSONObject().put("reason", "eof"))
                }
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            prop("pause", !playWhenReady)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            onPlayingChanged(isPlaying)
        }

        override fun onPlaybackParametersChanged(params: androidx.media3.common.PlaybackParameters) {
            prop("speed", params.speed.toDouble())
        }

        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width > 0 && size.height > 0) {
                prop("video-params", JSONObject().put("w", size.width).put("h", size.height))
            }
        }

        override fun onRenderedFirstFrame() {
            sendVideoReady()
        }

        override fun onTracksChanged(tracks: Tracks) {
            emitTracks(tracks)
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "Playback error", error)
            if (!hasMedia) return
            signal(
                "mpv-event-ended",
                JSONObject()
                    .put("reason", "error")
                    .put(
                        "error",
                        JSONObject()
                            .put("code", 85)
                            .put("message", "Native player: ${error.errorCodeName}: ${error.message ?: ""}")
                            .put("critical", true)
                    )
            )
        }
    }

    private fun emitTracks(tracks: Tracks) {
        trackIds.clear()
        val list = JSONArray()
        val counters = mutableMapOf<Int, Int>()
        val selected = mutableMapOf<Int, Int>()
        for (group in tracks.groups) {
            val type = group.type
            if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_TEXT && type != C.TRACK_TYPE_VIDEO) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i, /* allowExceedsCapabilities = */ true)) continue
                val format = group.getTrackFormat(i)
                val id = (counters[type] ?: 0) + 1
                counters[type] = id
                trackIds["${typeName(type)}:$id"] = TrackRef(type, group.mediaTrackGroup, i)
                if (group.isTrackSelected(i)) selected[type] = id
                val entry = JSONObject()
                    .put("id", id)
                    .put("type", typeName(type))
                    .put("selected", group.isTrackSelected(i))
                format.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }?.let { entry.put("lang", it) }
                format.label?.let { entry.put("title", it) }
                codecName(format.sampleMimeType ?: format.codecs)?.let { entry.put("codec", it) }
                if (type == C.TRACK_TYPE_AUDIO && format.channelCount > 0) {
                    entry.put("demux-channel-count", format.channelCount)
                }
                list.put(entry)
            }
        }
        prop("track-list", list)
        prop("aid", selected[C.TRACK_TYPE_AUDIO]?.toString() ?: "no")
        prop("sid", if (exo.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) "no"
            else selected[C.TRACK_TYPE_TEXT]?.toString() ?: "no")
        prop("vid", selected[C.TRACK_TYPE_VIDEO]?.toString() ?: "no")
    }

    // ---------------------------------------------------------------- helpers

    private fun prop(name: String, data: Any?) {
        signal("mpv-prop-change", JSONObject().put("name", name).put("data", data ?: JSONObject.NULL))
    }

    private fun truthy(value: Any?): Boolean = when (value) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> value == "yes" || value == "true"
        else -> false
    }

    private fun typeName(type: Int) = when (type) {
        C.TRACK_TYPE_AUDIO -> "audio"
        C.TRACK_TYPE_TEXT -> "sub"
        else -> "video"
    }

    private fun codecName(mime: String?): String? = when (mime) {
        null -> null
        MimeTypes.TEXT_SSA -> "ass"
        MimeTypes.APPLICATION_SUBRIP -> "subrip"
        MimeTypes.TEXT_VTT -> "webvtt"
        MimeTypes.APPLICATION_PGS -> "hdmv_pgs_subtitle"
        MimeTypes.APPLICATION_VOBSUB -> "dvd_subtitle"
        MimeTypes.AUDIO_AC3 -> "ac3"
        MimeTypes.AUDIO_E_AC3 -> "eac3"
        MimeTypes.AUDIO_DTS -> "dts"
        MimeTypes.AUDIO_DTS_HD -> "dts-hd"
        MimeTypes.AUDIO_TRUEHD -> "truehd"
        MimeTypes.AUDIO_AAC -> "aac"
        MimeTypes.AUDIO_OPUS -> "opus"
        MimeTypes.VIDEO_H264 -> "h264"
        MimeTypes.VIDEO_H265 -> "hevc"
        MimeTypes.VIDEO_AV1 -> "av1"
        MimeTypes.VIDEO_VP9 -> "vp9"
        else -> mime.substringAfter('/')
    }

    init {
        // After `listener` and `ticker` are initialized (declaration order).
        exo.addListener(listener)
    }

    companion object {
        private const val TAG = "MpvPlayer"
    }
}
