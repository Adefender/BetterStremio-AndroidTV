package io.betterstremio.tv.core

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import io.betterstremio.tv.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Updates the app from its GitHub releases: finds the latest, downloads its APK and hands it to
 * Android's installer, which asks the viewer and refuses anything not signed with this app's key.
 */
object Updater {
    data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String?)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val progress: Float) : State
        /** Android's own installer is asking, or installing. */
        data class Installing(val release: Release) : State
        data class Failed(val message: String, val release: Release? = null) : State
    }

    private const val TAG = "Updater"
    private const val CHECK_INTERVAL_MS = 3600_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private fun prefs(context: Context) = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** The quiet check while the app is open, at most once an hour while there is nothing new. Call it often. */
    fun checkInBackground(context: Context) {
        val last = prefs(context).getLong("checkedAt", 0)
        val waiting = _state.value == State.Idle || _state.value == State.UpToDate
        if (waiting && isDue(last, System.currentTimeMillis())) check(context, quiet = true)
    }

    /** A clock that was set back must not stop the checks. */
    internal fun isDue(last: Long, now: Long) = now - last !in 0..CHECK_INTERVAL_MS

    fun check(context: Context, quiet: Boolean = false) {
        val app = context.applicationContext
        if (_state.value.let { it is State.Checking || it is State.Downloading }) return
        _state.value = State.Checking
        scope.launch {
            _state.value = try {
                val release = withContext(Dispatchers.IO) { latest() }
                if (release != null && isNewer(release.version, BuildConfig.VERSION_NAME)) {
                    State.Available(release)
                } else {
                    // A found update isn't noted, so it's offered again at the next start until answered.
                    prefs(app).edit().putLong("checkedAt", System.currentTimeMillis()).apply()
                    State.UpToDate
                }
            } catch (e: Exception) {
                Log.w(TAG, "Check failed", e)
                if (quiet) State.Idle else State.Failed("Couldn't check for updates: ${e.message}")
            }
        }
    }

    /** Whether the viewer said "Later" to [release] at start-up. */
    fun isPostponed(context: Context, release: Release) = prefs(context).getString("postponed", null) == release.version

    /** Offers a postponed release again, for a viewer who asks for updates. */
    fun forgetPostponed(context: Context) = prefs(context).edit().remove("postponed").apply()

    fun postpone(context: Context, release: Release) = prefs(context).edit().putString("postponed", release.version).apply()

    /** Android needs "install unknown apps" allowed for this app once. */
    fun canInstall(context: Context) = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val own = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        // Some TVs only have the general list.
        runCatching { context.startActivity(own) }.recoverCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
    }

    fun install(context: Context, release: Release) {
        val app = context.applicationContext
        if (_state.value is State.Downloading) return
        _state.value = State.Downloading(release, 0f)
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val apk = download(app, release)
                    _state.value = State.Installing(release)
                    commit(app, apk)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update failed", e)
                _state.value = State.Failed("Update failed: ${e.message}", release)
            }
        }
    }

    private fun latest(): Release? {
        val connection = open(BuildConfig.UPDATE_URL)
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            // GitHub answers 404 when nothing has been released.
            if (connection.responseCode == 404) return null
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            val json = pickRelease(connection.inputStream.bufferedReader().readText()) ?: return null
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
            return Release(
                version = json.getString("tag_name").removePrefix(BuildConfig.UPDATE_TAG),
                notes = if (json.isNull("body")) "" else json.optString("body").trim(),
                url = apk.getString("browser_download_url"),
                size = apk.optLong("size"),
                sha256 = if (apk.isNull("digest")) null else apk.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 },
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Lumiere-Android")
    }

    private fun download(context: Context, release: Release): File {
        val dir = File(context.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = open(release.url)
        try {
            if (connection.responseCode != 200) throw IOException("the download answered ${connection.responseCode}")
            val total = release.size.takeIf { it > 0 } ?: connection.contentLengthLong
            var done = 0L
            var shown = 0
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        done += read
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            _state.value = State.Downloading(release, percent / 100f)
                        }
                    }
                }
            }
            if (total > 0 && done != total) throw IOException("the download was cut short")
        } finally {
            connection.disconnect()
        }
        val sum = digest.digest().joinToString("") { "%02x".format(it) }
        if (release.sha256 != null && !release.sha256.equals(sum, ignoreCase = true)) throw IOException("the download is damaged")
        return file
    }

    private fun commit(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("update", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output, 256 * 1024) }
                session.fsync(output)
            }
            apk.delete()
            val intent = Intent(context, UpdateReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    internal fun onInstallStatus(context: Context, intent: Intent) {
        val release = (_state.value as? State.Installing)?.release
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> _state.value = State.Idle
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = release?.let { State.Available(it) } ?: State.Idle
            else -> {
                val reason = when (status) {
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "not enough space on this device"
                    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "this release doesn't fit the installed app"
                    else -> intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                }
                _state.value = State.Failed("Update failed: $reason", release)
            }
        }
    }

    /**
     * The TV app asks for the repo's latest release (one object). The phone app's releases are never marked
     * latest, so it gets the whole list and takes the newest whose tag starts with [tag].
     */
    internal fun pickRelease(body: String, tag: String = BuildConfig.UPDATE_TAG): JSONObject? {
        fun fits(release: JSONObject) = release.getString("tag_name").let { it.startsWith(tag) && it.getOrNull(tag.length)?.isDigit() == true }
        if (!body.trimStart().startsWith("[")) return JSONObject(body).takeIf(::fits)
        val list = JSONArray(body)
        return (0 until list.length()).map { list.getJSONObject(it) }.filter { !it.optBoolean("draft") && fits(it) }
            .reduceOrNull { best, next -> if (isNewer(next.getString("tag_name").removePrefix(tag), best.getString("tag_name").removePrefix(tag))) next else best }
    }

    /** Compares versions such as 0.10.1 and 0.9 by their numbers. */
    internal fun isNewer(candidate: String, current: String): Boolean {
        fun parts(version: String) = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (difference != 0) return difference > 0
        }
        return false
    }
}

/** Android's installer reports here. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updater.onInstallStatus(context, intent)
}
