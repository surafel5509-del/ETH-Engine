package com.nexus.studio

import android.app.Application

class NexusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Room database is initialised lazily by the repository; nothing to preheat.
        // The app is fully offline: no analytics, no crash reporting, no network clients.
    }
}
