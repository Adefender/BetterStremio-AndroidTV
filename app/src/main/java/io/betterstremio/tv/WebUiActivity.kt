package io.betterstremio.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

@UnstableApi
open class WebUiActivity : Activity(), ShellBridge.Delegate {

    protected lateinit var root: FrameLayout
    protected lateinit var webView: WebView
    protected lateinit var playerView: PlayerView
    private lateinit var splash: TextView
    protected lateinit var bridge: ShellBridge
    protected lateinit var player: MpvPlayer

    /** Appended to the user agent; android-shell.js reads it. */
    protected open val agent = "BetterStremioTV/${BuildConfig.VERSION_NAME}"

    private val main = Handler(Looper.getMainLooper())
    private var pageLoaded = false
    private var lastExitBackPress = 0L
    protected var lastBackPress = 0L
    private var fullscreen = false
    private var appReady = false
    private var pendingOpenMedia: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NodeRunner.start(this)

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        // Video sits under a transparent WebView, the same layering stremio-shell-ng uses
        // with mpv: ShellVideo clears the page background while a video plays.
        playerView = PlayerView(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            setShutterBackgroundColor(Color.TRANSPARENT)
            setKeepContentOnPlayerReset(false)
        }
        root.addView(playerView, match())

        webView = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        root.addView(webView, match())

        splash = TextView(this).apply {
            text = getString(R.string.starting)
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0f0d20"))
        }
        root.addView(splash, match())
        setContentView(root)

        bridge = ShellBridge(webView, this)
        player = MpvPlayer(
            this,
            playerView,
            signal = { name, data -> bridge.signal(name, data) },
            onPlayingChanged = { playing ->
                if (playing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                onPlayingChanged(playing)
            },
        )

        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG || BuildConfig.DEV_HOOKS)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = "$userAgentString $agent"
        }
        webView.addJavascriptInterface(bridge, "AndroidShell")
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                Log.d("WebConsole", "${message.message()} (${message.sourceId()}:${message.lineNumber()})")
                return true
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.host == "127.0.0.1" || uri.host == "localhost") return false
                openExternal(uri)
                return true
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = onRoute(url)

            override fun onPageFinished(view: WebView, url: String) {
                if (!pageLoaded) {
                    pageLoaded = true
                    splash.animate().alpha(0f).setDuration(250).withEndAction {
                        splash.visibility = View.GONE
                    }.start()
                    webView.requestFocus()
                    onWebUiReady()
                }
            }
        }

        // Target SDK 36 routes Back through OnBackInvokedDispatcher, not key events.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { handleBack() }
        }

        handleViewIntent(intent)
        waitForWebUi()
    }

    protected open fun onPlayingChanged(playing: Boolean) = Unit

    /** The page moved to [url]; its route is after the #. */
    protected open fun onRoute(url: String) = Unit

    protected open fun onWebUiReady() = Unit

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleViewIntent(intent)
    }

    /** magnet: and stremio:// links open in the UI, like stremio-shell-ng's open-media. */
    private fun handleViewIntent(intent: Intent?) {
        val data = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        pendingOpenMedia = data
        flushOpenMedia()
    }

    private fun flushOpenMedia() {
        val media = pendingOpenMedia ?: return
        if (!appReady) return
        pendingOpenMedia = null
        bridge.signal("open-media", media)
    }

    @Deprecated("Pre-API 33 Back path")
    override fun onBackPressed() {
        handleBack()
    }

    protected fun match() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
    )

    /** The UI is served by the embedded Node process; wait until it listens. */
    private fun waitForWebUi() {
        Thread {
            val deadline = SystemClock.elapsedRealtime() + 90_000
            var ok = false
            while (SystemClock.elapsedRealtime() < deadline) {
                ok = try {
                    val conn = URL(WEB_UI_URL).openConnection() as HttpURLConnection
                    conn.connectTimeout = 1000
                    conn.readTimeout = 2000
                    val code = conn.responseCode
                    conn.disconnect()
                    code == 200
                } catch (e: Exception) {
                    false
                }
                if (ok) break
                Thread.sleep(300)
            }
            // The page asks for the streaming server once, as it opens. On the first start that is still being downloaded.
            val serverReady = ok && serverAnswersWithin(SERVER_WAIT_MS)
            main.post {
                if (ok) webView.loadUrl(WEB_UI_URL)
                else splash.text = getString(R.string.start_failed)
            }
            if (!ok) return@Thread
            checkServerPort()
            if (!serverReady) reloadOnceServerAnswers()
        }.start()
    }

    private fun serverAnswersWithin(millis: Long): Boolean {
        val deadline = SystemClock.elapsedRealtime() + millis
        while (!NodeRunner.serverAnswers()) {
            if (isDestroyed || SystemClock.elapsedRealtime() > deadline) return false
            ServerFile.status.value?.let { status -> main.post { splash.text = getString(R.string.first_start, status) } }
            Thread.sleep(250)
        }
        return true
    }

    private fun reloadOnceServerAnswers() {
        while (!NodeRunner.serverAnswers()) {
            if (isDestroyed) return
            Thread.sleep(3000)
        }
        while (!canReload) {
            if (isDestroyed) return
            Thread.sleep(1000)
        }
        main.post {
            if (isDestroyed) return@post
            pageLoaded = false
            webView.reload()
        }
    }

    /** Whether opening the page again wouldn't interrupt anything. */
    @Volatile
    protected var canReload = true

    /** Warns when another app (the official Stremio app's server) already holds port 11470. */
    private fun checkServerPort() {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val busy = try {
                val conn = URL(WEB_UI_URL + "android-status").openConnection() as HttpURLConnection
                conn.connectTimeout = 1000
                conn.readTimeout = 2000
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                JSONObject(body).opt("serverPortBusy")
            } catch (e: Exception) {
                null
            }
            if (busy is Boolean) {
                if (busy) main.post { showPortBusyDialog() }
                return
            }
            Thread.sleep(500)
        }
    }

    private fun showPortBusyDialog() {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle(R.string.port_busy_title)
            .setMessage(R.string.port_busy_message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    // ------------------------------------------------------------------ shell methods

    override fun onShellMethod(method: String, args: JSONArray): Boolean {
        when (method) {
            "mpv-command" -> args.optJSONArray(1)?.let { player.command(it) }
            "mpv-set-prop" -> args.optJSONArray(1)?.let { player.setProp(it.optString(0), unwrap(it.opt(1))) }
            "mpv-observe-prop" -> player.observeProp(args.optString(1))
            "win-set-visibility" -> {
                onFullscreenRequested(args.optJSONObject(1)?.optBoolean("fullscreen", fullscreen) ?: fullscreen)
            }
            "quit" -> finish()
            "app-ready" -> {
                appReady = true
                flushOpenMedia()
            }
            "open-external" -> args.optJSONObject(1)?.optString("url")?.let { openExternal(Uri.parse(it)) }
            else -> return false
        }
        return true
    }

    protected open fun onFullscreenRequested(on: Boolean) = reportFullscreen(on)

    protected fun reportFullscreen(on: Boolean) {
        fullscreen = on
        bridge.signal("win-visibility-changed", JSONObject().put("visible", true).put("visibility", 1).put("isFullscreen", on))
    }

    private fun unwrap(value: Any?): Any? = if (value == JSONObject.NULL) null else value

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.no_browser, uri.toString()), Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------------------ keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> return mediaKey(event, "play-pause")
            KeyEvent.KEYCODE_MEDIA_PLAY -> return mediaKey(event, "play")
            KeyEvent.KEYCODE_MEDIA_PAUSE -> return mediaKey(event, "pause")
            KeyEvent.KEYCODE_MEDIA_NEXT -> return mediaKey(event, "next-track")
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> return forwardAs(event, KeyEvent.KEYCODE_DPAD_RIGHT)
            KeyEvent.KEYCODE_MEDIA_REWIND -> return forwardAs(event, KeyEvent.KEYCODE_DPAD_LEFT)
        }
        return super.dispatchKeyEvent(event)
    }

    private fun mediaKey(event: KeyEvent, action: String): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            bridge.signal("media-key", action)
        }
        return true
    }

    /** Fast-forward/rewind seek like the arrow keys do in the web player. */
    private fun forwardAs(event: KeyEvent, keyCode: Int): Boolean {
        webView.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action, keyCode, event.repeatCount))
        return true
    }

    /**
     * Back: send a real Escape to the page (closes menus, popups, modals and leaves the
     * player, like on desktop). If nothing reacted, go back in history; on Home, press
     * twice to leave the app.
     */
    private fun handleBack() {
        if (!pageLoaded) {
            finish()
            return
        }
        webView.evaluateJavascript("window.__androidBackBegin && window.__androidBackBegin()", null)
        val now = SystemClock.uptimeMillis()
        lastBackPress = now
        // Scan code 1 (evdev KEY_ESC) so the page sees event.code === 'Escape', not just key.
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            webView.dispatchKeyEvent(
                KeyEvent(now, now, action, KeyEvent.KEYCODE_ESCAPE, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 1)
            )
        }
        main.postDelayed({
            webView.evaluateJavascript("window.__androidBackEnd ? window.__androidBackEnd() : 'back'") { result ->
                if (result == "\"exit\"") {
                    val t = SystemClock.elapsedRealtime()
                    if (t - lastExitBackPress < 2000) {
                        player.pause()
                        moveTaskToBack(true)
                    } else {
                        lastExitBackPress = t
                        Toast.makeText(this, R.string.press_back_again, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }, BACK_CHECK_DELAY_MS)
    }

    // ------------------------------------------------------------------ lifecycle

    /** Whether losing the foreground stops playback; not in picture-in-picture. */
    protected open fun pausesWhenCovered() = true

    override fun onPause() {
        super.onPause()
        // Going Home or to the screensaver pauses playback; the UI sees pause=true.
        if (pausesWhenCovered()) pausePlayback()
    }

    override fun onStop() {
        super.onStop()
        pausePlayback()
    }

    private fun pausePlayback() {
        player.pause()
        webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        player.release()
        webView.destroy()
        super.onDestroy()
    }

    companion object {
        const val WEB_UI_URL = "http://127.0.0.1:11480/"

        private const val SERVER_WAIT_MS = 25_000L

        // Long enough for popups to finish their close animation and leave the DOM.
        private const val BACK_CHECK_DELAY_MS = 450L
    }
}
