package com.nexus.studio.data.room

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val filePath: String,
    val thumbnailPath: String?,
    val createdAt: Long,
    val modifiedAt: Long,
    val sizeBytes: Long
)
