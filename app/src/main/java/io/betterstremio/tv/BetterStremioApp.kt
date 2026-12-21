package io.betterstremio.tv

import android.app.Application
import io.betterstremio.tv.core.AccountSync
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.CalendarSources
import io.betterstremio.tv.core.StremioCore
import kotlin.concurrent.thread

class BetterStremioApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Stremio's streaming server (Node.js) and the core start once per process.
        NodeRunner.start(this)
        AccountSync.loadCache(this)
        CalendarSources.init(this)
        thread(name = "core-init") {
            StremioCore.initialize(this)
            Actions.reloadStreamingServer()
        }
    }
}
