package io.betterstremio.tv

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Stremio's streaming server, server.js. It isn't open source, so the app doesn't contain it: it is downloaded
 * from Stremio once, on first use, and only accepted when it is exactly the file this app was made for.
 * nodejs-project/main.js waits for it.
 */
object ServerFile {
    private const val TAG = "ServerFile"
    private const val VERSION = "v4.20.12"
    private const val DOWNLOAD_URL = "https://dl.strem.io/server/$VERSION/android/server.js"
    private const val SHA_256 = "21f3bee9582fc81582814be7f046444cb9a9bd65836b893ffa55ac0a87eaccee"

    /** Shown in Settings while the server isn't there yet; null once it is. */
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status

    fun path(context: Context) = File(context.filesDir, "streaming-server/server-$VERSION.js")

    /** Downloads the file if needed, trying again until it works. Blocks; call from a thread of its own. */
    fun ensure(context: Context) {
        val file = path(context)
        var wait = 5_000L
        while (!file.exists()) {
            _status.value = "Downloading from Stremio…"
            try {
                download(file)
            } catch (e: IOException) {
                Log.w(TAG, "Download failed", e)
                _status.value = "Couldn't download it from Stremio, trying again soon"
                Thread.sleep(wait)
                wait = (wait * 2).coerceAtMost(5 * 60_000L)
            }
        }
        _status.value = null
    }

    private fun download(file: File) {
        val dir = file.parentFile!!.apply { mkdirs() }
        val part = File(dir, "download.part")
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = URL(DOWNLOAD_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        try {
            if (connection.responseCode != 200) throw IOException("Stremio answered ${connection.responseCode}")
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
        }
        val sum = digest.digest().joinToString("") { "%02x".format(it) }
        if (sum != SHA_256) {
            part.delete()
            throw IOException("not the expected file")
        }
        // Earlier versions aren't needed any more.
        dir.listFiles()?.forEach { if (it != part) it.delete() }
        if (!part.renameTo(file)) throw IOException("couldn't save it")
        Log.i(TAG, "Downloaded server.js $VERSION")
    }
}
