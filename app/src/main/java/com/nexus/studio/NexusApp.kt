package com.nexus.studio

import android.app.Application
import com.nexus.studio.data.CrashReporter

class NexusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Offline app: no analytics/crash SDK. Last-resort handler writes the stack trace
        // to internal storage so the next launch can offer the user a shareable report.
        CrashReporter.install(this)
    }
}
