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

 
/** Durable receipt for one idempotent task-status mutation. */
@Entity(tableName = "task_status_operation_receipts")
data class TaskStatusOperationReceipt(
    @PrimaryKey val idempotencyKey: String,
    val taskId: String,
    val expectedUpdatedAtEpochMillis: Long,
    val requestedStatus: String,
    val resultingUpdatedAtEpochMillis: Long
)


/** Durable idempotency receipt for a guarded task-status undo. */
@Entity(tableName = "task_status_undo_receipts")
data class TaskStatusUndoReceipt(
    @PrimaryKey val idempotencyKey: String,
    val originalOperationKey: String,
    val taskId: String,
    val originalBeforeRevisionEpochMillis: Long,
    val expectedPostRevision: Long,
    val expectedPostDigest: String,
    val restoreDigest: String,
    val resultingUpdatedAtEpochMillis: Long
)
