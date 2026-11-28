package com.nexus.studio.data

import android.content.Context
import java.io.File

/** Internal-storage project layout. Nothing leaves the device; .nexus3d is a ZIP container (see ProjectFormat). */
object ProjectFiles {
    fun projectsDir(context: Context): File = File(context.filesDir, "projects").apply { mkdirs() }
    fun thumbsDir(context: Context): File = File(context.filesDir, "thumbs").apply { mkdirs() }
    fun autosaveDir(context: Context): File = File(context.filesDir, "autosave").apply { mkdirs() }
    fun exportsDir(context: Context): File = File(context.filesDir, "exports").apply { mkdirs() }

    fun projectFile(context: Context, id: String): File = File(projectsDir(context), "$id.nexus3d")
    fun thumbnailFile(context: Context, id: String): File = File(thumbsDir(context), "$id.png")
    fun autosaveFile(context: Context, id: String): File = File(autosaveDir(context), "$id.nexus3d")
}
