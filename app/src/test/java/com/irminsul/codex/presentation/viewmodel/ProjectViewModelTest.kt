package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.project.Project
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.project.ProjectTask
import com.irminsul.codex.domain.project.ProjectTaskPriority
import com.irminsul.codex.domain.project.ProjectTaskStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class ProjectViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun taskCreationReloadsSelectedProjectAndTasksBeforeFinishingSave() = runTest {
        val repository = FakeProjectRepository()
        repository.createProject(project())
        val viewModel = ProjectViewModel(repository)
        advanceUntilIdle()

        viewModel.selectProject("project-1")
        advanceUntilIdle()
        viewModel.createTask("  Draft plan  ", "  First step  ", ProjectTaskPriority.HIGH)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("project-1", state.selectedProject?.id)
        assertEquals(1, state.tasks.size)
        assertEquals("Draft plan", state.tasks.single().title)
        assertEquals("First step", state.tasks.single().description)
        assertFalse(state.isSaving)
        assertNull(state.error)
    }

    @Test
    fun duplicateSaveRequestsAreRejectedWhileFirstWriteIsInFlight() = runTest {
        val repository = FakeProjectRepository()
        val gate = CompletableDeferred<Unit>()
        repository.createGate = gate
        val viewModel = ProjectViewModel(repository)
        advanceUntilIdle()

        viewModel.createProject("First", "")
        viewModel.createProject("Second", "")
        runCurrent()

        assertEquals(1, repository.createProjectCalls)
        assertTrue(viewModel.uiState.value.isSaving)

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("First"), viewModel.uiState.value.projects.map { it.name })
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun taskEditingPersistsTitleDescriptionPriorityAndDueDate() = runTest {
        val repository = FakeProjectRepository()
        repository.createProject(project())
        repository.createTask(task())
        val viewModel = ProjectViewModel(repository)
        advanceUntilIdle()
        viewModel.selectProject("project-1")
        advanceUntilIdle()

        val existing = viewModel.uiState.value.tasks.single()
        viewModel.updateTaskDetails(existing, "Updated task", "More detail", ProjectTaskPriority.URGENT, 900L)
        advanceUntilIdle()

        val updated = viewModel.uiState.value.tasks.single()
        assertEquals("Updated task", updated.title)
        assertEquals("More detail", updated.description)
        assertEquals(ProjectTaskPriority.URGENT, updated.priority)
        assertEquals(900L, updated.dueAtEpochMillis)
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun taskCreationPreservesSubtaskParentAndDueDate() = runTest {
        val repository = FakeProjectRepository()
        repository.createProject(project())
        repository.createTask(task())
        val viewModel = ProjectViewModel(repository)
        advanceUntilIdle()
        viewModel.selectProject("project-1")
        advanceUntilIdle()

        viewModel.createTask("Child task", "", ProjectTaskPriority.HIGH, 700L, "task-1")
        advanceUntilIdle()

        val child = viewModel.uiState.value.tasks.single { it.title == "Child task" }
        assertEquals("task-1", child.parentTaskId)
        assertEquals(700L, child.dueAtEpochMillis)
    }

    @Test
    fun failedMutationKeepsLastKnownProjectAndTaskState() = runTest {
        val repository = FakeProjectRepository()
        repository.createProject(project())
        repository.createTask(task())
        val viewModel = ProjectViewModel(repository)
        advanceUntilIdle()
        viewModel.selectProject("project-1")
        advanceUntilIdle()
        repository.failTaskUpdates = true

        viewModel.cycleTaskStatus(viewModel.uiState.value.tasks.single())
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("project-1", state.selectedProject?.id)
        assertEquals(ProjectTaskStatus.NOT_STARTED, state.tasks.single().status)
        assertNotNull(state.error)
        assertFalse(state.isSaving)
    }

    private fun project() = Project(
        id = "project-1",
        name = "Project One",
        createdAtEpochMillis = 100,
        updatedAtEpochMillis = 100
    )

    private fun task() = ProjectTask(
        id = "task-1",
        projectId = "project-1",
        title = "Existing task",
        createdAtEpochMillis = 200,
        updatedAtEpochMillis = 200
    )

    private class FakeProjectRepository : ProjectRepository {
        private val projects = linkedMapOf<String, Project>()
        private val tasks = linkedMapOf<String, ProjectTask>()
        var createProjectCalls = 0
        var createGate: CompletableDeferred<Unit>? = null
        var failTaskUpdates = false

        override suspend fun createProject(project: Project) {
            createProjectCalls++
            createGate?.await()
            projects[project.id] = project
        }

        override suspend fun updateProject(project: Project) {
            projects[project.id] = project
        }

        override suspend fun getProject(id: String): Project? = projects[id]

        override suspend fun recentProjects(limit: Int): List<Project> =
            projects.values.sortedByDescending { it.updatedAtEpochMillis }.take(limit)

        override suspend fun deleteProject(id: String) {
            projects.remove(id)
            tasks.values.filter { it.projectId == id }.map { it.id }.forEach(tasks::remove)
        }

        override suspend fun createTask(task: ProjectTask) {
            tasks[task.id] = task
        }

        override suspend fun updateTask(task: ProjectTask) {
            if (failTaskUpdates) error("Simulated storage failure")
            tasks[task.id] = task
        }

        override suspend fun getTask(id: String): ProjectTask? = tasks[id]

        override suspend fun tasksForProject(projectId: String, limit: Int): List<ProjectTask> =
            tasks.values.filter { it.projectId == projectId }.take(limit)

        override suspend fun deleteTask(id: String) {
            tasks.remove(id)
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = StandardTestDispatcher()
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
