package com.nexus.studio.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline crash capture. NEXUS ships no analytics/crash SDK (100% offline by design),
 * so crashes are written to internal storage; on the next launch the user is offered the
 * report and can share it out via the system share sheet.
 */
object CrashReporter {
    private const val CRASH_FILE = "crash_log_pending.txt"
    private const val CRASH_DIR = "crash_reports"

    /** Installs a last-chance handler that persists the stack trace before the process dies. */
    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                persist(appContext, thread, throwable)
            } catch (_: Throwable) {
                // never mask the original crash with a reporter failure
            }
            previous?.uncaughtException(thread, throwable)
                ?: throw RuntimeException(throwable).also { android.os.Process.killProcess(android.os.Process.myPid()) }
        }
    }

    private fun persist(context: Context, thread: Thread, throwable: Throwable) {
        val trace = StringWriter().also { sw -> throwable.printStackTrace(PrintWriter(sw)) }.toString()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val report = buildString {
            appendLine("NEXUS 3D Studio crash report")
            appendLine("time: $stamp  thread: ${thread.name}")
            appendLine("android: ${android.os.Build.VERSION.SDK_INT}  device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine()
            append(trace)
        }
        val dir = File(context.filesDir, CRASH_DIR).apply { mkdirs() }
        File(dir, "crash_${System.currentTimeMillis()}.txt").writeText(report)
        File(context.filesDir, CRASH_FILE).writeText(report)
    }

    /** Report from a previous crash, if any. Cleared by [clearPending]. */
    fun pendingReport(context: Context): String? =
        File(context.filesDir, CRASH_FILE).takeIf { it.isFile }?.runCatching { readText() }?.getOrNull()

    fun clearPending(context: Context) {
        runCatching { File(context.filesDir, CRASH_FILE).delete() }
    }

    /** Shares the pending crash report as text/plain via the system chooser. */
    fun shareReport(context: Context): Boolean {
        val pending = File(context.filesDir, CRASH_FILE)
        if (!pending.isFile) return false
        return try {
            val uri = FileProvider.getUriForFile(context, "com.nexus.studio.fileprovider", pending)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "NEXUS 3D Studio crash report")
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, pending.readText().take(5000))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share crash report"))
            true
        } catch (_: Exception) {
            false
        }
    }
}
