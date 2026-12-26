package com.irminsul.codex.data.project

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Transaction

@Dao
interface ProjectDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTaskStatusReceipt(receipt: TaskStatusOperationReceipt): Long

    @Query("SELECT * FROM task_status_operation_receipts WHERE idempotencyKey = :key")
    suspend fun getTaskStatusReceipt(key: String): TaskStatusOperationReceipt?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTaskStatusUndoReceipt(receipt: TaskStatusUndoReceipt): Long

    @Query("SELECT * FROM task_status_undo_receipts WHERE idempotencyKey = :key")
    suspend fun getTaskStatusUndoReceipt(key: String): TaskStatusUndoReceipt?

    @Query("UPDATE project_tasks SET updatedAtEpochMillis = :updatedAtEpochMillis, encryptedPayload = :encryptedPayload WHERE id = :taskId AND updatedAtEpochMillis = :expectedUpdatedAtEpochMillis AND encryptedPayload = :expectedEncryptedPayload")
    suspend fun updateTaskStatusIfUnchanged(taskId: String, expectedUpdatedAtEpochMillis: Long, updatedAtEpochMillis: Long, expectedEncryptedPayload: String, encryptedPayload: String): Int

    @Transaction
    suspend fun applyTaskStatusUpdate(
        receipt: TaskStatusOperationReceipt,
        expectedEncryptedPayload: String,
        encryptedPayload: String
    ): Boolean {
        if (insertTaskStatusReceipt(receipt) == -1L) return false
        check(updateTaskStatusIfUnchanged(receipt.taskId, receipt.expectedUpdatedAtEpochMillis,
            receipt.resultingUpdatedAtEpochMillis, expectedEncryptedPayload, encryptedPayload) == 1) {
            "Task changed before the durable status update could commit."
        }
        return true
    }

    /** Receipt insertion and exact-revision restore commit or roll back as one transaction. */
    @Transaction
    suspend fun applyTaskStatusUndo(
        receipt: TaskStatusUndoReceipt,
        expectedPostEncryptedPayload: String,
        restoreEncryptedPayload: String
    ): Boolean {
        if (insertTaskStatusUndoReceipt(receipt) == -1L) return false
        check(updateTaskStatusIfPayloadUnchanged(
            receipt.taskId,
            receipt.expectedPostRevision,
            receipt.resultingUpdatedAtEpochMillis,
            expectedPostEncryptedPayload,
            restoreEncryptedPayload
        ) == 1) { "Task changed before the guarded undo could commit." }
        return true
    }

    @Query("UPDATE project_tasks SET updatedAtEpochMillis = :updatedAtEpochMillis, encryptedPayload = :restoreEncryptedPayload WHERE id = :taskId AND updatedAtEpochMillis = :expectedPostRevision AND encryptedPayload = :expectedPostEncryptedPayload")
    suspend fun updateTaskStatusIfPayloadUnchanged(
        taskId: String,
        expectedPostRevision: Long,
        updatedAtEpochMillis: Long,
        expectedPostEncryptedPayload: String,
        restoreEncryptedPayload: String
    ): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProject(project: ProjectRecord)

    @Update
    suspend fun updateProject(project: ProjectRecord): Int

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun getProject(id: String): ProjectRecord?

    @Query("SELECT * FROM projects ORDER BY updatedAtEpochMillis DESC, id ASC LIMIT :limit")
    suspend fun recentProjects(limit: Int): List<ProjectRecord>

    @Query("SELECT * FROM projects ORDER BY updatedAtEpochMillis DESC, id ASC LIMIT :limit OFFSET :offset")
    suspend fun projectPage(limit: Int, offset: Int): List<ProjectRecord>

    @Query("SELECT * FROM project_tasks ORDER BY updatedAtEpochMillis DESC, id ASC LIMIT :limit OFFSET :offset")
    suspend fun taskPage(limit: Int, offset: Int): List<ProjectTaskRecord>

    /** One Room read transaction spans all project and task pages. */
    @Transaction
    suspend fun getProjectTaskSnapshotPaged(
        pageSize: Int
    ): Pair<List<ProjectRecord>, List<ProjectTaskRecord>> {
        require(pageSize in 1..200)
        val projects = mutableListOf<ProjectRecord>()
        var projectOffset = 0
        while (true) {
            val page = projectPage(pageSize, projectOffset)
            projects.addAll(page)
            if (page.size < pageSize) break
            projectOffset += page.size
        }
        val tasks = mutableListOf<ProjectTaskRecord>()
        var taskOffset = 0
        while (true) {
            val page = taskPage(pageSize, taskOffset)
            tasks.addAll(page)
            if (page.size < pageSize) break
            taskOffset += page.size
        }
        return projects to tasks
    }

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteProject(id: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTask(task: ProjectTaskRecord)

    @Update
    suspend fun updateTask(task: ProjectTaskRecord): Int

    @Query("SELECT * FROM project_tasks WHERE id = :id")
    suspend fun getTask(id: String): ProjectTaskRecord?

    @Query("""
        SELECT * FROM project_tasks
        WHERE projectId = :projectId
        ORDER BY updatedAtEpochMillis DESC, id ASC
        LIMIT :limit
    """)
    suspend fun tasksForProject(projectId: String, limit: Int): List<ProjectTaskRecord>

    @Query("DELETE FROM project_tasks WHERE id = :id")
    suspend fun deleteTask(id: String): Int
}
