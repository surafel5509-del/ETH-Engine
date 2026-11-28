@file:Suppress("unused")

package com.nexus.studio.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Export destinations + share intent for user-initiated file sharing. */
object Exports {
    private const val AUTHORITY = "com.nexus.studio.fileprovider"

    fun exportsDir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "exports").apply { mkdirs() }

    fun newExportFile(context: Context, baseName: String, extension: String): File {
        val safe = baseName.replace(Regex("[^A-Za-z0-9._-]+"), "_").ifBlank { "export" }
        var candidate = File(exportsDir(context), "$safe.$extension")
        var counter = 1
        while (candidate.exists()) {
            candidate = File(exportsDir(context), "${safe}_$counter.$extension")
            counter++
        }
        return candidate
    }

    fun shareFile(context: Context, file: File, mimeType: String, title: String = "Share from NEXUS 3D Studio") {
        val uri = FileProvider.getUriForFile(context, AUTHORITY, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            setType(mimeType)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }
}
