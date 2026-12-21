package io.betterstremio.tv

import android.app.Application
import io.betterstremio.tv.core.AccountSync
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.CalendarSources
import io.betterstremio.tv.core.StremioCore
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class BetterStremioApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AccountSync.loadCache(this)
        CalendarSources.init(this)
        thread(name = "core-init") {
            ensureStreamingServer()
            StremioCore.initialize(this)
            Actions.reloadStreamingServer()
        }
    }

    /**
     * Starts the bundled streaming server unless one already answers on Stremio's port: the
     * official app keeps its own running, and a second one would only use memory.
     * Blocks briefly; call off the main thread.
     */
    fun ensureStreamingServer() {
        val running = runCatching {
            val conn = URL("http://127.0.0.1:11470/settings").openConnection() as HttpURLConnection
            conn.connectTimeout = 1000
            conn.readTimeout = 3000
            try { conn.responseCode == 200 } finally { conn.disconnect() }
        }.getOrDefault(false)
        if (!running) NodeRunner.start(this)
    }
}
