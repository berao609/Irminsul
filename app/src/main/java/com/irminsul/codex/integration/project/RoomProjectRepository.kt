package com.irminsul.codex.integration.project

import com.irminsul.codex.data.project.*
import com.irminsul.codex.domain.project.*
import com.irminsul.codex.integration.security.ProjectCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException

class RoomProjectRepository(
    private val dao: ProjectDao,
    private val cipher: ProjectCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ProjectRepository {
    override suspend fun createProject(project: Project) = withContext(ioDispatcher) {
        dao.insertProject(ProjectRecord(project.id, project.createdAtEpochMillis,
            project.updatedAtEpochMillis, cipher.encryptProject(project)))
    }

    override suspend fun updateProject(project: Project) = withContext(ioDispatcher) {
        check(dao.updateProject(ProjectRecord(project.id, project.createdAtEpochMillis,
            project.updatedAtEpochMillis, cipher.encryptProject(project))) == 1) {
            "Project '${project.id}' no longer exists."
        }
    }

    override suspend fun getProject(id: String): Project? = withContext(ioDispatcher) {
        dao.getProject(id)?.let(cipher::decryptProject)
    }

    override suspend fun recentProjects(limit: Int): List<Project> = withContext(ioDispatcher) {
        require(limit in 1..ProjectRepository.MAX_PAGE_SIZE)
        dao.recentProjects(limit).map(cipher::decryptProject)
    }

    override suspend fun deleteProject(id: String) = withContext(ioDispatcher) {
        dao.deleteProject(id); Unit
    }

    override suspend fun createTask(task: ProjectTask) = withContext(ioDispatcher) {
        dao.insertTask(task.toRecord())
    }

    override suspend fun updateTask(task: ProjectTask) = withContext(ioDispatcher) {
        val current = dao.getTask(task.id) ?: throw ProjectTaskNotFoundException(task.id)
        require(current.projectId == task.projectId && current.parentTaskId == task.parentTaskId) {
            "A task's project and parent cannot be changed after creation."
        }
        check(dao.updateTask(task.toRecord()) == 1) { "Project task '${task.id}' no longer exists." }
    }

    override suspend fun updateTaskStatusIdempotently(
        task: ProjectTask,
        expectedBefore: ProjectTask,
        idempotencyKey: String
    ): Boolean = withContext(ioDispatcher) {
        require(idempotencyKey.isNotBlank())
        require(task.id == expectedBefore.id && task.projectId == expectedBefore.projectId &&
            task.parentTaskId == expectedBefore.parentTaskId &&
            task.createdAtEpochMillis == expectedBefore.createdAtEpochMillis
        ) { "A task-status mutation cannot change task identity or ownership." }
        require(task.updatedAtEpochMillis > expectedBefore.updatedAtEpochMillis) {
            "A task-status mutation must advance the task revision."
        }
        val expectedMutation = expectedBefore.copy(
            status = task.status,
            completedAtEpochMillis = task.completedAtEpochMillis,
            updatedAtEpochMillis = task.updatedAtEpochMillis
        )
        if (task != expectedMutation) return@withContext false

        val receipt = TaskStatusOperationReceipt(
            idempotencyKey, task.id, expectedBefore.updatedAtEpochMillis, task.status.name,
            task.updatedAtEpochMillis
        )
        dao.getTaskStatusReceipt(idempotencyKey)?.let { prior ->
            if (prior.taskId != receipt.taskId ||
                prior.expectedUpdatedAtEpochMillis != receipt.expectedUpdatedAtEpochMillis ||
                prior.requestedStatus != receipt.requestedStatus
            ) return@withContext false
            val currentTask = dao.getTask(task.id)?.let(cipher::decryptTask) ?: return@withContext false
            val expectedReplay = task.copy(
                completedAtEpochMillis = if (task.status == ProjectTaskStatus.COMPLETED) {
                    prior.resultingUpdatedAtEpochMillis
                } else null,
                updatedAtEpochMillis = prior.resultingUpdatedAtEpochMillis
            )
            return@withContext currentTask == expectedReplay
        }

        val currentRecord = dao.getTask(task.id) ?: throw ProjectTaskNotFoundException(task.id)
        val current = cipher.decryptTask(currentRecord)
        if (current != expectedBefore) return@withContext false
        dao.applyTaskStatusUpdate(
            receipt,
            expectedEncryptedPayload = currentRecord.encryptedPayload,
            encryptedPayload = cipher.encryptTask(task)
        )
    }

    override suspend fun checkTaskStatusUndoReceipt(request: TaskStatusUndoRequest): TaskStatusUndoResult? = withContext(ioDispatcher) {
        dao.getTaskStatusUndoReceipt(request.undoIdempotencyKey)?.let { prior ->
            if (undoReceiptMatches(prior, request)) TaskStatusUndoResult.ALREADY_APPLIED else TaskStatusUndoResult.CONFLICT
        }
    }

    override suspend fun undoTaskStatusMutation(request: TaskStatusUndoRequest): TaskStatusUndoResult = withContext(ioDispatcher) {
        val expected = request.expectedPostMutation
        val restore = request.restoreBefore
        val receipt = TaskStatusUndoReceipt(
            idempotencyKey = request.undoIdempotencyKey,
            originalOperationKey = request.originalOperationKey,
            taskId = expected.id,
            originalBeforeRevisionEpochMillis = request.originalBeforeRevisionEpochMillis,
            expectedPostRevision = expected.updatedAtEpochMillis,
            encryptedRequestFingerprint = cipher.encryptTaskUndoFingerprint(
                request.undoIdempotencyKey, undoRequestFingerprint(request)
            ),
            resultingUpdatedAtEpochMillis = restore.updatedAtEpochMillis
        )
        val originalReceipt = dao.getTaskStatusReceipt(request.originalOperationKey)
            ?: return@withContext TaskStatusUndoResult.CONFLICT
        if (originalReceipt.taskId != expected.id ||
            originalReceipt.expectedUpdatedAtEpochMillis != request.originalBeforeRevisionEpochMillis ||
            originalReceipt.requestedStatus != expected.status.name ||
            originalReceipt.resultingUpdatedAtEpochMillis != expected.updatedAtEpochMillis
        ) return@withContext TaskStatusUndoResult.CONFLICT
        dao.getTaskStatusUndoReceipt(request.undoIdempotencyKey)?.let { prior ->
            return@withContext if (undoReceiptMatches(prior, request)) TaskStatusUndoResult.ALREADY_APPLIED else TaskStatusUndoResult.CONFLICT
        }
        val currentRecord = dao.getTask(expected.id) ?: return@withContext TaskStatusUndoResult.CONFLICT
        val current = cipher.decryptTask(currentRecord)
        if (current != expected) return@withContext TaskStatusUndoResult.CONFLICT
        if (current.projectId != restore.projectId || current.parentTaskId != restore.parentTaskId) {
            return@withContext TaskStatusUndoResult.CONFLICT
        }
        try {
            val applied = dao.applyTaskStatusUndo(
                receipt,
                expectedPostEncryptedPayload = currentRecord.encryptedPayload,
                restoreEncryptedPayload = cipher.encryptTask(restore)
            )
            if (applied) TaskStatusUndoResult.APPLIED else {
                val prior = dao.getTaskStatusUndoReceipt(request.undoIdempotencyKey)
                if (prior != null && undoReceiptMatches(prior, request)) TaskStatusUndoResult.ALREADY_APPLIED else TaskStatusUndoResult.CONFLICT
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalStateException) {
            val prior = dao.getTaskStatusUndoReceipt(request.undoIdempotencyKey)
            if (prior != null && undoReceiptMatches(prior, request)) TaskStatusUndoResult.ALREADY_APPLIED else TaskStatusUndoResult.CONFLICT
        }
    }

    private fun undoReceiptMatches(receipt: TaskStatusUndoReceipt, request: TaskStatusUndoRequest): Boolean {
        if (receipt.idempotencyKey != request.undoIdempotencyKey ||
            receipt.originalOperationKey != request.originalOperationKey ||
            receipt.taskId != request.expectedPostMutation.id ||
            receipt.originalBeforeRevisionEpochMillis != request.originalBeforeRevisionEpochMillis ||
            receipt.expectedPostRevision != request.expectedPostMutation.updatedAtEpochMillis ||
            receipt.resultingUpdatedAtEpochMillis != request.restoreBefore.updatedAtEpochMillis
        ) return false
        return try {
            cipher.decryptTaskUndoFingerprint(request.undoIdempotencyKey, receipt.encryptedRequestFingerprint) ==
                undoRequestFingerprint(request)
        } catch (_: Exception) {
            false
        }
    }

    private fun undoRequestFingerprint(request: TaskStatusUndoRequest): String {
        fun fields(task: ProjectTask) = listOf(
            task.id, task.projectId, task.parentTaskId, task.title, task.description,
            task.status.name, task.priority.name, task.dueAtEpochMillis?.toString(),
            task.completedAtEpochMillis?.toString(), task.createdAtEpochMillis.toString(),
            task.updatedAtEpochMillis.toString()
        )
        val values = listOf(request.originalOperationKey, request.originalBeforeRevisionEpochMillis.toString()) +
            fields(request.expectedPostMutation) + fields(request.restoreBefore)
        val canonical = buildString {
            values.forEach { value ->
                append(value?.length ?: -1).append(':').append(value.orEmpty()).append(';')
            }
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    override suspend fun getTask(id: String): ProjectTask? = withContext(ioDispatcher) {
        dao.getTask(id)?.let(cipher::decryptTask)
    }

    override suspend fun tasksForProject(projectId: String, limit: Int): List<ProjectTask> =
        withContext(ioDispatcher) {
            require(limit in 1..ProjectRepository.MAX_PAGE_SIZE)
            dao.tasksForProject(projectId, limit).map(cipher::decryptTask)
        }

    override suspend fun allForSemanticIndex(
        pageSize: Int
    ): Pair<List<Project>, List<ProjectTask>> = withContext(ioDispatcher) {
        require(pageSize in 1..ProjectRepository.MAX_PAGE_SIZE)
        val (projects, tasks) = dao.getProjectTaskSnapshotPaged(pageSize)
        projects.map(cipher::decryptProject) to tasks.map(cipher::decryptTask)
    }

    override suspend fun deleteTask(id: String) = withContext(ioDispatcher) {
        dao.deleteTask(id); Unit
    }

    private fun ProjectTask.toRecord() = ProjectTaskRecord(id, projectId, parentTaskId,
        createdAtEpochMillis, updatedAtEpochMillis, dueAtEpochMillis, cipher.encryptTask(this))
}
