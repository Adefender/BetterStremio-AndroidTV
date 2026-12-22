package io.betterstremio.tv

import android.content.Context
import android.content.pm.PackageInfo
import android.util.Log
import io.betterstremio.tv.core.Actions
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Starts the embedded Node.js runtime (nodejs-mobile) once per process.
 * It runs nodejs-project/main.js, which serves the web UI on :11480 and starts
 * Stremio's streaming server (server.js, see [ServerFile]) on :11470.
 */
object NodeRunner {
    private const val TAG = "NodeRunner"
    private const val ASSET_DIR = "nodejs-project"

    @Volatile
    private var started = false

    init {
        System.loadLibrary("native-lib")
        System.loadLibrary("node")
    }

    private external fun nativeStartNode(arguments: Array<String>): Int
    private external fun nativeSetEnv(key: String, value: String)

    @Synchronized
    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val body = Runnable {
            try {
                val projectDir = File(app.filesDir, ASSET_DIR)
                copyAssetsIfNeeded(app, projectDir)
                val cacheDir = File(app.cacheDir, "node").apply { mkdirs() }
                nativeSetEnv("TMPDIR", cacheDir.absolutePath)
                nativeSetEnv("HOME", app.filesDir.absolutePath)
                Log.i(TAG, "Starting node in ${projectDir.absolutePath}")
                val code = nativeStartNode(
                    arrayOf(
                        "node",
                        File(projectDir, "main.js").absolutePath,
                        app.filesDir.absolutePath,
                        cacheDir.absolutePath,
                        ServerFile.path(app).absolutePath,
                    )
                )
                Log.e(TAG, "Node exited with code $code")
            } catch (t: Throwable) {
                Log.e(TAG, "Node failed", t)
            }
        }
        thread(name = "server-file", isDaemon = true) {
            ServerFile.ensure(app)
            // The core looked for the server before it was up: tell it once it answers.
            repeat(60) {
                if (serverAnswers()) {
                    Actions.reloadStreamingServer()
                    return@thread
                }
                Thread.sleep(1000)
            }
        }
        // V8 + server.js want a bigger stack than the default thread gets.
        Thread(null, body, "nodejs-main", 16L * 1024 * 1024).apply { isDaemon = true }.start()
    }

    /** Whether a streaming server, this app's or another's, answers on Stremio's port. */
    fun serverAnswers(): Boolean = runCatching {
        val conn = URL("http://127.0.0.1:11470/settings").openConnection() as HttpURLConnection
        conn.connectTimeout = 1000
        conn.readTimeout = 3000
        try { conn.responseCode == 200 } finally { conn.disconnect() }
    }.getOrDefault(false)

    /** Copies the bundled project out of the APK when the app was installed or updated. */
    private fun copyAssetsIfNeeded(context: Context, target: File) {
        val info: PackageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val stamp = "${info.lastUpdateTime}"
        val stampFile = File(context.filesDir, "nodejs-project.stamp")
        if (target.isDirectory && stampFile.exists() && stampFile.readText() == stamp) return

        val started = System.currentTimeMillis()
        target.deleteRecursively()
        copyAssetDir(context, ASSET_DIR, target)
        stampFile.writeText(stamp)
        Log.i(TAG, "Copied node project in ${System.currentTimeMillis() - started} ms")
    }

    private fun copyAssetDir(context: Context, assetPath: String, target: File) {
        val assets = context.assets
        val children = assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            // A file (AssetManager.list() returns empty for files).
            target.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            return
        }
        target.mkdirs()
        for (child in children) {
            copyAssetDir(context, "$assetPath/$child", File(target, child))
        }
    }
}
