package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.project.Project
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.project.ProjectTask
import com.irminsul.codex.domain.project.ProjectTaskPriority
import com.irminsul.codex.domain.project.ProjectTaskStatus
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectRetrievalProviderTest {
    @Test
    fun findsMatchingTaskEvenWhenItsProjectNameDoesNotMatch() = runBlocking {
        val repository = FakeProjectRepository()
        val provider = ProjectRetrievalProvider(repository)

        val results = provider.retrieve(
            RetrievalQuery("graph index", setOf(RetrievalSource.PROJECTS), limit = 5)
        )

        assertEquals(listOf("project-task:task-1"), results.map { it.id })
        assertEquals(RetrievalEvidenceState.USER_CONFIRMED, results.single().state)
        assertTrue(repository.requestedTaskLimit in 1..ProjectRepository.MAX_PAGE_SIZE)
    }

    @Test
    fun substringOnlyTermsDoNotMatchProjectsOrTasks() = runBlocking {
        val results = ProjectRetrievalProvider(FakeProjectRepository()).retrieve(
            RetrievalQuery("raph", setOf(RetrievalSource.PROJECTS), limit = 5)
        )
        assertTrue(results.isEmpty())
    }

    @Test
    fun completedProjectAndTasksAreMarkedHistorical() = runBlocking {
        val project = sampleProject().copy(
            status = com.irminsul.codex.domain.project.ProjectStatus.COMPLETED
        )
        val repository = FakeProjectRepository(projects = listOf(project), tasks = emptyList())
        val results = ProjectRetrievalProvider(repository).retrieve(
            RetrievalQuery("workspace planning", setOf(RetrievalSource.PROJECTS), limit = 5)
        )

        assertEquals(RetrievalEvidenceState.HISTORICAL, results.single().state)
    }

    private class FakeProjectRepository(
        private val projects: List<Project> = listOf(sampleProject()),
        private val tasks: List<ProjectTask> = listOf(sampleTask())
    ) : ProjectRepository {
        var requestedTaskLimit = 0

        override suspend fun createProject(project: Project) = Unit
        override suspend fun updateProject(project: Project) = Unit
        override suspend fun getProject(id: String): Project? = projects.firstOrNull { it.id == id }
        override suspend fun recentProjects(limit: Int): List<Project> = projects.take(limit)
        override suspend fun deleteProject(id: String) = Unit
        override suspend fun createTask(task: ProjectTask) = Unit
        override suspend fun updateTask(task: ProjectTask) = Unit
        override suspend fun getTask(id: String): ProjectTask? = tasks.firstOrNull { it.id == id }
        override suspend fun tasksForProject(projectId: String, limit: Int): List<ProjectTask> {
            requestedTaskLimit = limit
            return tasks.filter { it.projectId == projectId }.take(limit)
        }
        override suspend fun deleteTask(id: String) = Unit
    }

    companion object {
        private fun sampleProject() = Project(
            id = "project-1",
            name = "Personal workspace",
            description = "Organize weekly planning",
            createdAtEpochMillis = 1_000,
            updatedAtEpochMillis = 2_000
        )

        private fun sampleTask() = ProjectTask(
            id = "task-1",
            projectId = "project-1",
            title = "Build graph index",
            description = "Implement local retrieval",
            priority = ProjectTaskPriority.HIGH,
            status = ProjectTaskStatus.IN_PROGRESS,
            createdAtEpochMillis = 1_000,
            updatedAtEpochMillis = 2_000
        )
    }
}
