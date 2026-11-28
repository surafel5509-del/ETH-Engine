package com.nexus.studio.data

import android.content.Context
import nexus.core.anim.AnimationClip
import nexus.core.scene.Scene
import nexus.core.serialization.ProjectFormat
import com.nexus.studio.data.room.NexusDatabase
import com.nexus.studio.data.room.ProjectEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class LoadedProject(val id: String, val scene: Scene, val clips: List<AnimationClip>)

/** CRUD over Room metadata + on-disk .nexus3d containers. */
class ProjectRepository(private val context: Context) {
    private val dao = NexusDatabase.get(context).projectDao()

    fun observeProjects(): Flow<List<ProjectEntity>> = dao.observeAll().flowOn(Dispatchers.IO)

    suspend fun createProject(name: String, scene: Scene, clips: List<AnimationClip>): ProjectEntity = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val file = ProjectFiles.projectFile(context, id)
        file.writeBytes(ProjectFormat.saveToBytes(scene.apply { this.name = name }, clips))
        val now = System.currentTimeMillis()
        ProjectEntity(id, name, file.absolutePath, null, now, now, file.length()).also { dao.upsert(it) }
    }

    suspend fun saveProject(id: String, name: String, scene: Scene, clips: List<AnimationClip>, thumbnail: ByteArray?) = withContext(Dispatchers.IO) {
        val file = ProjectFiles.projectFile(context, id)
        file.writeBytes(ProjectFormat.saveToBytes(scene.apply { this.name = name }, clips))
        val meta = dao.find(id)
        val thumbPath = thumbnail?.let {
            val thumb = ProjectFiles.thumbnailFile(context, id)
            thumb.writeBytes(it)
            thumb.absolutePath
        } ?: meta?.thumbnailPath
        val now = System.currentTimeMillis()
        dao.upsert(ProjectEntity(id, name, file.absolutePath, thumbPath, meta?.createdAt ?: now, now, file.length()))
    }

    /** Autosave slot (separate rolling file; promoted on explicit save / recovered on reopen). */
    suspend fun autosave(id: String, scene: Scene, clips: List<AnimationClip>) = withContext(Dispatchers.IO) {
        val file = ProjectFiles.autosaveFile(context, id)
        file.writeBytes(ProjectFormat.saveToBytes(scene, clips))
    }

    fun autosaveFile(id: String): File = ProjectFiles.autosaveFile(context, id)

    suspend fun discardAutosave(id: String) = withContext(Dispatchers.IO) { ProjectFiles.autosaveFile(context, id).delete() }

    suspend fun promoteAutosave(id: String): Boolean = withContext(Dispatchers.IO) {
        val auto = ProjectFiles.autosaveFile(context, id)
        if (!auto.exists()) return@withContext false
        auto.copyTo(ProjectFiles.projectFile(context, id), overwrite = true)
        true
    }

    suspend fun loadProject(id: String, useAutosaveIfNewer: Boolean = false): LoadedProject? = withContext(Dispatchers.IO) {
        val meta = dao.find(id) ?: return@withContext null
        var file = File(meta.filePath)
        val auto = ProjectFiles.autosaveFile(context, id)
        if (useAutosaveIfNewer && auto.exists() && auto.lastModified() > file.lastModified()) file = auto
        if (!file.exists()) return@withContext null
        val data = ProjectFormat.loadFromBytes(file.readBytes())
        LoadedProject(id, data.scene, data.clips)
    }

    suspend fun duplicateProject(sourceId: String, newName: String): ProjectEntity? = withContext(Dispatchers.IO) {
        val meta = dao.find(sourceId) ?: return@withContext null
        val src = File(meta.filePath)
        if (!src.exists()) return@withContext null
        val id = UUID.randomUUID().toString()
        val dst = ProjectFiles.projectFile(context, id)
        src.copyTo(dst)
        val now = System.currentTimeMillis()
        ProjectEntity(id, newName, dst.absolutePath, meta.thumbnailPath, now, now, dst.length()).also { dao.upsert(it) }
    }

    suspend fun renameProject(id: String, name: String) = withContext(Dispatchers.IO) {
        dao.rename(id, name, System.currentTimeMillis())
    }

    suspend fun deleteProject(id: String) = withContext(Dispatchers.IO) {
        dao.deleteById(id)
        ProjectFiles.projectFile(context, id).delete()
        ProjectFiles.thumbnailFile(context, id).delete()
        ProjectFiles.autosaveFile(context, id).delete()
    }

    suspend fun importProjectArchive(name: String, bytes: ByteArray): ProjectEntity = withContext(Dispatchers.IO) {
        val data = ProjectFormat.loadFromBytes(bytes)   // validates it is really a .nexus3d
        val id = UUID.randomUUID().toString()
        val file = ProjectFiles.projectFile(context, id)
        file.writeBytes(bytes)
        val now = System.currentTimeMillis()
        ProjectEntity(id, name.ifBlank { data.scene.name }, file.absolutePath, null, now, now, file.length()).also { dao.upsert(it) }
    }

    fun exportArchive(id: String): File? {
        val file = ProjectFiles.projectFile(context, id)
        return if (file.exists()) file else null
    }
}
