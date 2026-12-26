package com.irminsul.codex.domain.project

enum class TaskStatusUndoResult { APPLIED, ALREADY_APPLIED, CONFLICT, UNSUPPORTED }

data class TaskStatusUndoRequest(
    val originalOperationKey: String,
    val undoIdempotencyKey: String,
    val originalBeforeRevisionEpochMillis: Long,
    val expectedPostMutation: ProjectTask,
    val restoreBefore: ProjectTask
) {
    init {
        require(originalOperationKey.isNotBlank() && undoIdempotencyKey.isNotBlank())
        require(originalOperationKey != undoIdempotencyKey)
        require(originalBeforeRevisionEpochMillis >= 0)
        require(expectedPostMutation.updatedAtEpochMillis > originalBeforeRevisionEpochMillis)
        require(expectedPostMutation.id == restoreBefore.id)
        require(expectedPostMutation.projectId == restoreBefore.projectId)
        require(expectedPostMutation.parentTaskId == restoreBefore.parentTaskId)
        require(expectedPostMutation.createdAtEpochMillis == restoreBefore.createdAtEpochMillis)
        require(restoreBefore.updatedAtEpochMillis > expectedPostMutation.updatedAtEpochMillis)
    }
}

/** Persistence boundary for user-owned projects and their tasks. */
interface ProjectRepository {
    suspend fun createProject(project: Project)

    suspend fun updateProject(project: Project)

    suspend fun getProject(id: String): Project?

    suspend fun recentProjects(limit: Int = DEFAULT_PAGE_SIZE): List<Project>

    suspend fun deleteProject(id: String)

    suspend fun createTask(task: ProjectTask)

    suspend fun updateTask(task: ProjectTask)

    suspend fun updateTaskStatusIdempotently(
        task: ProjectTask,
        expectedUpdatedAtEpochMillis: Long,
        expectedBeforeStatus: ProjectTaskStatus,
        expectedBeforeCompletedAtEpochMillis: Long?,
        idempotencyKey: String
    ): Boolean = false

    /** Reconciles an existing undo receipt before attempting a retry. Null means no receipt exists. */
    suspend fun checkTaskStatusUndoReceipt(request: TaskStatusUndoRequest): TaskStatusUndoResult? = null

    /** Atomically restores a task only when its complete current state matches the recorded post-state. */
    suspend fun undoTaskStatusMutation(request: TaskStatusUndoRequest): TaskStatusUndoResult =
        TaskStatusUndoResult.UNSUPPORTED

    suspend fun getTask(id: String): ProjectTask?

    suspend fun tasksForProject(
        projectId: String,
        limit: Int = DEFAULT_PAGE_SIZE
    ): List<ProjectTask>

    /** Complete, consistent project/task snapshot for derived indexing. */
    suspend fun allForSemanticIndex(
        pageSize: Int = MAX_PAGE_SIZE
    ): Pair<List<Project>, List<ProjectTask>> {
        require(pageSize in 1..MAX_PAGE_SIZE)
        val projects = recentProjects(pageSize)
        check(projects.size < pageSize) {
            "Project implementation does not support complete paged scans."
        }
        val tasks = projects.flatMap { tasksForProject(it.id, pageSize) }
        check(tasks.size < pageSize) {
            "Project task implementation does not support complete paged scans."
        }
        return projects to tasks
    }

    suspend fun deleteTask(id: String)

    companion object {
        const val DEFAULT_PAGE_SIZE = 50
        const val MAX_PAGE_SIZE = 200
    }
}

class ProjectNotFoundException(id: String) :
    IllegalArgumentException("Project '$id' does not exist.")

class ProjectTaskNotFoundException(id: String) :
    IllegalArgumentException("Project task '$id' does not exist.")
