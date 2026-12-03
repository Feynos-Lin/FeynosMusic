package com.feynos.music

import android.app.Application
import com.feynos.music.work.Workers

class App : Application() {
    companion object {
        lateinit var graph: Graph
            private set
    }

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
        graph.start()
        if (graph.settings.current.loggedIn) {
            Workers.schedule(this)
            Workers.flushListenBrainz(this)
        }
    }
}
