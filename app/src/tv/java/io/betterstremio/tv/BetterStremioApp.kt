package io.betterstremio.tv

import android.app.Application
import io.betterstremio.tv.core.AccountSync
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.CalendarSources
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.WatchNext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlin.concurrent.thread

class BetterStremioApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AccountSync.loadCache(this)
        CalendarSources.init(this)
        // The core looks for the server before it is up: tell it once it answers.
        NodeRunner.onServerReady = { Actions.reloadStreamingServer() }
        thread(name = "core-init") {
            ensureStreamingServer()
            StremioCore.initialize(this)
            Actions.reloadStreamingServer()
            WatchNext.start(this, CoroutineScope(SupervisorJob()))
        }
    }

    /**
     * Starts the streaming server unless one already answers on Stremio's port: the
     * official app keeps its own running, and a second one would only use memory.
     * Blocks briefly; call off the main thread.
     */
    fun ensureStreamingServer() {
        if (!NodeRunner.serverAnswers()) NodeRunner.start(this)
    }
}
