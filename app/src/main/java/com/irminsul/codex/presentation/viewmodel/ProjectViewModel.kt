package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.project.Project
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.project.ProjectStatus
import com.irminsul.codex.domain.project.ProjectTask
import com.irminsul.codex.domain.project.ProjectTaskPriority
import com.irminsul.codex.domain.project.ProjectTaskStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ProjectUiState(
    val projects: List<Project> = emptyList(),
    val selectedProject: Project? = null,
    val tasks: List<ProjectTask> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

class ProjectViewModel(private val repository: ProjectRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(ProjectUiState())
    val uiState: StateFlow<ProjectUiState> = _uiState.asStateFlow()

    init { refresh() }

    fun refresh() {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val projects = repository.recentProjects()
                val selectedId = _uiState.value.selectedProject?.id
                _uiState.update { it.copy(projects = projects, isLoading = false) }
                selectedId?.let { id -> projects.firstOrNull { it.id == id }?.let { selectProject(id) } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoading = false, error = "Could not load your projects. Existing data was not changed.") }
            }
        }
    }

    fun createProject(name: String, description: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || _uiState.value.isSaving) return
        save {
            val now = System.currentTimeMillis()
            repository.createProject(Project(
                id = UUID.randomUUID().toString(),
                name = cleanName,
                description = description.trim().ifEmpty { null },
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            ))
            _uiState.update { it.copy(message = "Project created on this device.") }
            refresh()
        }
    }

    fun closeProject() {\n        _uiState.update { it.copy(selectedProject = null, tasks = emptyList(), error = null, message = null) }\n    }\n\n    fun selectProject(id: String) {
        viewModelScope.launch {
            try {
                val project = repository.getProject(id) ?: return@launch
                val tasks = repository.tasksForProject(id)
                _uiState.update { it.copy(selectedProject = project, tasks = tasks, error = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "Could not open this project's tasks.") }
            }
        }
    }

    fun createTask(title: String, description: String, priority: ProjectTaskPriority) {
        val project = _uiState.value.selectedProject ?: return
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty() || _uiState.value.isSaving) return
        save {
            val now = System.currentTimeMillis()
            repository.createTask(ProjectTask(
                id = UUID.randomUUID().toString(),
                projectId = project.id,
                title = cleanTitle,
                description = description.trim().ifEmpty { null },
                priority = priority,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            ))
            _uiState.update { it.copy(message = "Task added.") }
            selectProject(project.id)
        }
    }

    fun cycleTaskStatus(task: ProjectTask) {
        val next = when (task.status) {
            ProjectTaskStatus.NOT_STARTED -> ProjectTaskStatus.IN_PROGRESS
            ProjectTaskStatus.IN_PROGRESS -> ProjectTaskStatus.BLOCKED
            ProjectTaskStatus.BLOCKED -> ProjectTaskStatus.COMPLETED
            ProjectTaskStatus.COMPLETED, ProjectTaskStatus.CANCELLED -> ProjectTaskStatus.NOT_STARTED
        }
        save {
            val now = System.currentTimeMillis()
            repository.updateTask(task.copy(
                status = next,
                completedAtEpochMillis = if (next == ProjectTaskStatus.COMPLETED) now else null,
                updatedAtEpochMillis = now
            ))
            selectProject(task.projectId)
        }
    }

    fun deleteTask(task: ProjectTask) {
        save {
            repository.deleteTask(task.id)
            _uiState.update { it.copy(message = "Task deleted.") }
            selectProject(task.projectId)
        }
    }

    fun updateProjectStatus(status: ProjectStatus) {
        val project = _uiState.value.selectedProject ?: return
        save {
            repository.updateProject(project.copy(status = status, updatedAtEpochMillis = System.currentTimeMillis()))
            selectProject(project.id)
        }
    }

    private fun save(block: suspend () -> Unit) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                block()
                _uiState.update { it.copy(isSaving = false) }
                refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "Could not save this change. Existing project data was left unchanged.") }
            }
        }
    }

    class Factory(private val repository: ProjectRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(ProjectViewModel::class.java)) { "Unknown ViewModel class: " + modelClass.name }
            return ProjectViewModel(repository) as T
        }
    }
}
