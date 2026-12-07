package com.irminsul.codex.data.project

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectRecord(
    @PrimaryKey val id: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val encryptedPayload: String
)

@Entity(
    tableName = "project_tasks",
    foreignKeys = [
        ForeignKey(
            entity = ProjectRecord::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ProjectTaskRecord::class,
            parentColumns = ["id", "projectId"],
            childColumns = ["parentTaskId", "projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["projectId", "updatedAtEpochMillis"]),
        Index(value = ["id", "projectId"], unique = true),
        Index(value = ["parentTaskId", "projectId"])
    ]
)
data class ProjectTaskRecord(
    @PrimaryKey val id: String,
    val projectId: String,
    val parentTaskId: String?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val dueAtEpochMillis: Long?,
    val encryptedPayload: String
)
