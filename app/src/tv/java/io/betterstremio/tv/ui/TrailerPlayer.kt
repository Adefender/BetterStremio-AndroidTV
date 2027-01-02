package io.betterstremio.tv.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import io.betterstremio.tv.BuildConfig
import kotlinx.coroutines.delay

private val YOUTUBE_ID = Regex("""(?:youtu\.be/|[?&]v=|/embed/|/shorts/)([\w-]{11})""")

fun youtubeId(url: String): String? = YOUTUBE_ID.find(url)?.groupValues?.get(1)

/** A video to play over the page, or the first of several that YouTube lets other apps play. */
data class Trailer(val urls: List<String>) {
    constructor(url: String) : this(listOf(url))

    val url get() = urls.first()
}

private const val SEEK = 10
private const val BAR_MS = 3_000L

/**
 * Plays a YouTube video over the whole screen in YouTube's own embedded player, so the page below stays as it is.
 * OK pauses, Left and Right skip, Back closes.
 */
@Composable
fun TrailerPlayer(trailer: Trailer, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val ids = remember(trailer) { trailer.urls.mapNotNull(::youtubeId) }
    var index by remember(trailer) { mutableIntStateOf(0) }
    val player = remember(trailer, index) { ids.getOrNull(index)?.let { YouTubeView.create(context, it) } }
    if (player == null) {
        // Another site, or a TV without a WebView.
        LaunchedEffect(trailer) {
            openExternal(context, trailer.url)
            onDismiss()
        }
        return
    }
    DisposableEffect(player) { onDispose { player.close() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    LaunchedEffect(player, player.ended) { if (player.ended) onDismiss() }
    val failed = player.failed && index == ids.lastIndex
    LaunchedEffect(player, player.failed) { if (player.failed && !failed) index++ }

    val focus = remember { FocusRequester() }
    // Counts the key presses that show the bar.
    var shown by remember { mutableIntStateOf(0) }
    var barVisible by remember { mutableStateOf(false) }
    LaunchedEffect(shown, player.playing) {
        if (shown == 0 && player.playing) return@LaunchedEffect
        barVisible = true
        if (!player.playing) return@LaunchedEffect
        delay(BAR_MS)
        barVisible = false
    }

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(focus)
                .onKeyEvent { event ->
                    if (failed) return@onKeyEvent false
                    val action: () -> Unit = when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.Spacebar -> player::toggle
                        Key.MediaPlay -> player::play
                        Key.MediaPause -> player::pause
                        Key.DirectionLeft, Key.MediaRewind -> ({ player.seek(-SEEK) })
                        Key.DirectionRight, Key.MediaFastForward -> ({ player.seek(SEEK) })
                        Key.DirectionUp, Key.DirectionDown -> ({})
                        else -> return@onKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) {
                        action()
                        shown++
                    }
                    true
                }
                .focusable(!failed),
        ) {
            if (failed) {
                Failed(trailer, onDismiss)
            } else {
                key(player) { AndroidView({ player.view }, Modifier.fillMaxSize()) }
                if (!player.started) CenteredMessage("Loading the video…", Modifier.background(Color.Black))
                else if (barVisible) Bar(player)
            }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/** At the edges, as YouTube's title, subtitles and logo are in the picture. */
@Composable
private fun Bar(player: YouTubeView) {
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.align(Alignment.TopEnd).padding(24.dp).background(Color(0xB3000000), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            Icon(if (player.playing) Icons.Filled.PlayArrow else Icons.Filled.Pause, null, Modifier.size(16.dp), Color.White)
            Text("${clock(player.position)} / ${clock(player.duration)}", style = Type.label)
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66FFFFFF))) {
            val done = if (player.duration > 0) (player.position / player.duration).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth(done).height(4.dp).background(Palette.accent))
        }
    }
}

private fun clock(seconds: Float) = "%d:%02d".format(seconds.toInt() / 60, seconds.toInt() % 60)

@Composable
private fun Failed(trailer: Trailer, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val focus = remember { FocusMemory(null) }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("This video can't be played here", style = Type.rowTitle)
        Text("Its owner may only allow it on YouTube.", style = Type.body.copy(color = Palette.textDim), modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ChipButton("Close", onDismiss, Modifier.focusMemory(focus, "close", true))
            ChipButton("Open in YouTube", { onDismiss(); openExternal(context, trailer.url) }, Modifier.focusMemory(focus, "open", false))
        }
    }
    focus.Restore(ready = true)
}

/** YouTube's embedded player (its IFrame API) in a WebView, and what it reports back. */
@SuppressLint("SetJavaScriptEnabled")
private class YouTubeView(context: Context, id: String) {
    var started by mutableStateOf(false)
        private set
    var playing by mutableStateOf(true)
        private set
    var ended by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var position by mutableFloatStateOf(0f)
        private set
    var duration by mutableFloatStateOf(0f)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var closed = false

    val view = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(android.graphics.Color.BLACK)
        // The remote's keys are handled here, not by the web page.
        isFocusable = false
        isFocusableInTouchMode = false
        keepScreenOn = true
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        addJavascriptInterface(Events(), "app")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.isForMainFrame
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                failed = true
                return true
            }
        }
        // YouTube only plays for a page that says which app it is in.
        loadDataWithBaseURL(ORIGIN, page(id), "text/html", "utf-8", null)
    }

    private val giveUp = Runnable { if (!started) failed = true }.also { main.postDelayed(it, 20_000) }

    fun toggle() = if (playing) pause() else play()
    fun play() = run("player.playVideo()")
    fun pause() = run("player.pauseVideo()")

    fun seek(by: Int) {
        if (!started) return
        // Shown at once; several presses in a row add up.
        position = (position + by).coerceIn(0f, duration)
        run("player.seekTo($position,true)")
    }

    private fun run(script: String) {
        if (started && !closed) view.evaluateJavascript(script, null)
    }

    fun close() {
        closed = true
        main.removeCallbacks(giveUp)
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    /** Called from the page, on another thread. */
    private inner class Events {
        private fun post(change: () -> Unit) {
            main.post { if (!closed) change() }
        }

        @JavascriptInterface
        fun state(state: Int) = post {
            when (state) {
                0 -> ended = true
                1 -> {
                    started = true
                    playing = true
                }
                2 -> playing = false
            }
        }

        @JavascriptInterface
        fun time(at: Float, of: Float) = post {
            position = at
            duration = of
        }

        @JavascriptInterface
        fun error(code: Int) = post {
            // 101, 150: only on YouTube. 100: removed or private. 0: YouTube can't be reached.
            Log.w("TrailerPlayer", "YouTube error $code")
            failed = true
        }
    }

    companion object {
        private val ORIGIN = "https://${BuildConfig.APPLICATION_ID}"

        /** Null on a TV without a WebView. */
        fun create(context: Context, id: String): YouTubeView? = runCatching { YouTubeView(context, id) }.getOrNull()

        private fun page(id: String) = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width"><meta name="referrer" content="strict-origin-when-cross-origin">
            <style>html,body,#player{margin:0;width:100%;height:100%;background:#000;overflow:hidden;border:0}</style></head>
            <body><div id="player"></div><script>
            var player;
            function onYouTubeIframeAPIReady(){player=new YT.Player('player',{videoId:'$id',host:'https://www.youtube-nocookie.com',width:'100%',height:'100%',
              playerVars:{autoplay:1,controls:0,rel:0,playsinline:1,fs:0,disablekb:1,iv_load_policy:3,origin:'$ORIGIN'},
              events:{onReady:function(e){e.target.playVideo()},onStateChange:function(e){app.state(e.data)},onError:function(e){app.error(e.data)}}});
              setInterval(function(){if(player.getCurrentTime&&player.getPlayerState()===1)app.time(player.getCurrentTime()||0,player.getDuration()||0)},500)}
            </script><script src="https://www.youtube.com/iframe_api" onerror="app.error(0)"></script></body></html>
        """.trimIndent()
    }
}
