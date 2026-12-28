package io.betterstremio.tv

import android.Manifest
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import io.betterstremio.tv.core.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import kotlin.math.roundToInt

/** The phone app: the web UI with the native player under it, turned for a phone. */
@UnstableApi
class PhoneActivity : WebUiActivity() {
    override val agent = "LumierePhone/${BuildConfig.VERSION_NAME}"

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var hint: TextView
    private lateinit var session: MediaSession
    private var insets: WindowInsetsCompat? = null
    private var inPlayer = false
    private var slideFrom = 0f
    private var updateDialog: AlertDialog? = null
    private var updates: Job? = null
    private var updateAsked = false
    private var resumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        super.onCreate(savedInstanceState)
        EpisodeAlerts.createChannel(this)
        // Tests only: announce what came out in the days before.
        if (BuildConfig.DEV_HOOKS) intent.getStringExtra("alertsDays")?.let { EpisodeAlerts.setSince(this, System.currentTimeMillis() - it.toLong() * 86_400_000) }

        hint = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply { setColor(0xB3000000.toInt()); cornerRadius = dp(24).toFloat() }
            visibility = View.GONE
        }
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(48) })
        session = MediaSession.Builder(this, player.exo).build()

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, value ->
            insets = value
            // The keyboard makes the page shorter instead of covering its field.
            root.setPadding(0, 0, 0, value.getInsets(WindowInsetsCompat.Type.ime()).bottom)
            passInsets()
            WindowInsetsCompat.CONSUMED
        }
    }

    /** Tells the page how much of its edges the system bars and the camera cover. */
    private fun passInsets() {
        val value = insets ?: return
        val area = value.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val keyboard = value.isVisible(WindowInsetsCompat.Type.ime())
        val density = resources.displayMetrics.density
        val sides = mapOf("top" to area.top, "right" to area.right, "bottom" to if (keyboard) 0 else area.bottom, "left" to area.left)
        val js = sides.entries.joinToString("") { (side, px) ->
            "s.setProperty('--safe-area-inset-$side','calc(${(px / density).roundToInt()}px / var(--interface-scale))');"
        }
        webView.evaluateJavascript("(function(s){$js})(document.documentElement.style)", null)
    }

    override fun onWebUiReady() {
        passInsets()
        if (updates != null) return
        updates = scope.launch {
            launch { Updater.state.collect(::showUpdate) }
            while (true) {
                if (resumed) Updater.checkInBackground(this@PhoneActivity)
                delay(10 * 60_000L)
            }
        }
    }

    // ------------------------------------------------------------------ player

    override fun onRoute(url: String) {
        val now = url.substringAfter('#', "").startsWith("/player")
        if (now == inPlayer) return
        inPlayer = now
        canReload = !now
        setFullscreen(now)
        if (!now) window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        updatePictureInPicture()
        if (!now) offerUpdate()
    }

    /** The page's fullscreen button turns the player between landscape and portrait. */
    override fun onFullscreenRequested(on: Boolean) {
        // Back reaches the page as Escape, which also leaves fullscreen there; closing a menu shouldn't turn the phone.
        val fromBack = !on && SystemClock.uptimeMillis() - lastBackPress < 600
        if (inPlayer && !fromBack) setFullscreen(on)
    }

    private fun setFullscreen(on: Boolean) {
        requestedOrientation = when {
            on -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            inPlayer -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        WindowCompat.getInsetsController(window, root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (inPlayer) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
        reportFullscreen(on)
    }

    override fun onShellMethod(method: String, args: JSONArray): Boolean {
        when (method) {
            "phone-double-tap" -> when (args.optString(1)) {
                "back" -> { player.seekBy(-SEEK_MS); showHint("« 10 s") }
                "forward" -> { player.seekBy(SEEK_MS); showHint("10 s »") }
                else -> player.togglePause()
            }
            "phone-slide" -> slide(args.optString(1), args.optString(2), args.optDouble(3, 0.0).toFloat())
            "check-for-updates" -> {
                updateAsked = true
                Updater.forgetPostponed(this)
                Updater.check(this)
            }
            "followed-shows" -> args.optJSONArray(1)?.let {
                EpisodeAlerts.follow(this, it)
                askForAlerts()
            }
            "episode-alerts" -> {
                if (args.length() > 1) switchAlerts(args.optBoolean(1))
                reportAlerts()
            }
            else -> return super.onShellMethod(method, args)
        }
        return true
    }

    // ------------------------------------------------------------------ new episode alerts

    private fun reportAlerts() = bridge.signal("episode-alerts", EpisodeAlerts.isWanted(this) && EpisodeAlerts.isAllowed(this))

    private fun askForAlerts() {
        if (Build.VERSION.SDK_INT >= 33 && !inPlayer && !EpisodeAlerts.isAllowed(this) && EpisodeAlerts.shouldAsk(this)) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), ASK_ALERTS)
        }
    }

    private fun switchAlerts(on: Boolean) {
        EpisodeAlerts.setWanted(this, on)
        if (!on || EpisodeAlerts.isAllowed(this)) return
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), ASK_ALERTS_SWITCH) else openAlertSettings()
    }

    private fun openAlertSettings() {
        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
        runCatching { startActivity(intent) }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        // Android doesn't ask a third time; then only its settings can allow them.
        if (code == ASK_ALERTS_SWITCH && Build.VERSION.SDK_INT >= 33 && !EpisodeAlerts.isAllowed(this) &&
            !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        ) openAlertSettings()
        reportAlerts()
    }

    private fun slide(what: String, phase: String, by: Float) {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val loudest = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        when (phase) {
            "start" -> slideFrom = if (what == "volume") audio.getStreamVolume(AudioManager.STREAM_MUSIC) / loudest.toFloat() else brightness()
            "move" -> {
                val value = (slideFrom + by).coerceIn(0f, 1f)
                if (what == "volume") {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * loudest).roundToInt(), 0)
                    showHint("Volume ${(value * 100).roundToInt()}%")
                } else {
                    // Zero would turn some screens off.
                    window.attributes = window.attributes.apply { screenBrightness = value.coerceAtLeast(0.01f) }
                    showHint("Brightness ${(value * 100).roundToInt()}%")
                }
            }
        }
    }

    private fun brightness(): Float = window.attributes.screenBrightness.takeIf { it >= 0 }
        ?: (android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128) / 255f)

    private val hideHint = Runnable { hint.visibility = View.GONE }

    private fun showHint(text: String, millis: Long = 800) {
        hint.text = text
        hint.visibility = View.VISIBLE
        handler.removeCallbacks(hideHint)
        handler.postDelayed(hideHint, millis)
    }

    // ------------------------------------------------------------------ picture-in-picture

    private val pictureInPictureWanted get() = inPlayer && player.isPlaying

    private fun pictureInPictureParams(): PictureInPictureParams {
        val size = player.exo.videoSize
        // Android refuses shapes beyond 2.39:1.
        val ratio = if (size.width > 0 && size.height > 0) (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(0.42f, 2.38f) else 16 / 9f
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational((ratio * 1000).roundToInt(), 1000))
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(pictureInPictureWanted)
        return builder.build()
    }

    private fun updatePictureInPicture() {
        runCatching { setPictureInPictureParams(pictureInPictureParams()) }.onFailure { Log.w("Phone", "No picture-in-picture", it) }
    }

    override fun onPlayingChanged(playing: Boolean) = updatePictureInPicture()

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && pictureInPictureWanted) runCatching { enterPictureInPictureMode(pictureInPictureParams()) }
    }

    override fun onPictureInPictureModeChanged(active: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(active, newConfig)
        // Only the video fits in the small window.
        webView.visibility = if (active) View.INVISIBLE else View.VISIBLE
        if (active) hint.visibility = View.GONE
    }

    override fun pausesWhenCovered() = !isInPictureInPictureMode && !(Build.VERSION.SDK_INT >= 24 && isInMultiWindowMode)

    override fun onDestroy() {
        updateDialog?.dismiss()
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        session.release()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ updates

    override fun onResume() {
        super.onResume()
        resumed = true
        if (updates == null) return
        reportAlerts()
        Updater.checkInBackground(this)
        offerUpdate()
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    /** Again for an update that was found while a video played, or that waited for Android's permission. */
    private fun offerUpdate() {
        val state = Updater.state.value
        if (state is Updater.State.Available && updateDialog?.isShowing != true) showUpdate(state)
    }

    private fun showUpdate(state: Updater.State) {
        // Only who asked wants to hear that there is nothing new, or that the check failed.
        val asked = updateAsked
        if (state !is Updater.State.Checking) updateAsked = false
        when (state) {
            is Updater.State.Checking -> if (asked) showHint("Checking for updates…")
            is Updater.State.UpToDate -> if (asked) showHint("${BuildConfig.VERSION_NAME} is the latest version", 2500)
            is Updater.State.Available -> if (!inPlayer && !Updater.isPostponed(this, state.release)) {
                updateDialog?.dismiss()
                updateDialog = AlertDialog.Builder(this)
                    .setTitle("Version ${state.release.version} is available")
                    .setMessage(state.release.notes)
                    .setPositiveButton("Update") { _, _ ->
                        if (Updater.canInstall(this)) Updater.install(this, state.release)
                        else {
                            // Offered again on the way back.
                            showHint("Allow Lumière to install updates, then come back", 2500)
                            Updater.openInstallPermission(this)
                        }
                    }
                    .setNegativeButton("Later") { _, _ -> Updater.postpone(this, state.release) }
                    .show()
            }
            is Updater.State.Downloading -> showHint("Downloading ${state.release.version}: ${(state.progress * 100).toInt()}%")
            is Updater.State.Failed -> showHint(state.message, 2500)
            else -> Unit
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val SEEK_MS = 10_000L
        const val ASK_ALERTS = 1
        const val ASK_ALERTS_SWITCH = 2
    }
}
