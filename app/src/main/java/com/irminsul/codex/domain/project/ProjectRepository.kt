package com.irminsul.codex.domain.project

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
        idempotencyKey: String
    ): Boolean = false

    suspend fun getTask(id: String): ProjectTask?

    suspend fun tasksForProject(
        projectId: String,
        limit: Int = DEFAULT_PAGE_SIZE
    ): List<ProjectTask>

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
