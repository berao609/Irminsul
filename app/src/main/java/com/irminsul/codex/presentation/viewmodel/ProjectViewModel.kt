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
import kotlinx.coroutines.Job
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

    private var refreshJob: Job? = null
    private var selectionJob: Job? = null
    private var selectionRequestId: String? = null

    init {
        refresh()
    }

    fun refresh() {
        if (_uiState.value.isLoading || _uiState.value.isSaving) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                reloadProjectData(_uiState.value.selectedProject?.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = "Could not load your projects. Existing data was not changed."
                    )
                }
            }
        }
    }

    fun createProject(name: String, description: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || !beginSaving()) return
        save {
            val now = System.currentTimeMillis()
            repository.createProject(
                Project(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    description = description.trim().ifEmpty { null },
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now
                )
            )
            _uiState.update { it.copy(message = "Project created on this device.") }
            reloadProjectData(selectedProjectId = null)
        }
    }

    fun closeProject() {
        selectionJob?.cancel()
        selectionRequestId = null
        _uiState.update {
            it.copy(selectedProject = null, tasks = emptyList(), error = null, message = null)
        }
    }

    fun selectProject(id: String) {
        selectionRequestId = id
        selectionJob?.cancel()
        selectionJob = viewModelScope.launch {
            try {
                val project = repository.getProject(id) ?: return@launch
                val tasks = repository.tasksForProject(id)
                if (selectionRequestId != id) return@launch
                _uiState.update {
                    it.copy(selectedProject = project, tasks = tasks, error = null, message = null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (selectionRequestId == id) {
                    _uiState.update { it.copy(error = "Could not open this project's tasks.") }
                }
            }
        }
    }

    fun createTask(title: String, description: String, priority: ProjectTaskPriority, dueAtEpochMillis: Long? = null, parentTaskId: String? = null) {
        val project = _uiState.value.selectedProject ?: return
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty() || !beginSaving()) return
        save {
            val now = System.currentTimeMillis()
            repository.createTask(
                ProjectTask(
                    id = UUID.randomUUID().toString(),
                    projectId = project.id,
                    title = cleanTitle,
                    description = description.trim().ifEmpty { null },
                    priority = priority,
                    dueAtEpochMillis = dueAtEpochMillis,
                    parentTaskId = parentTaskId,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now
                )
            )
            _uiState.update { it.copy(message = "Task added.") }
            reloadProjectData(project.id)
        }
    }

    fun updateTaskDetails(task: ProjectTask, title: String, description: String, priority: ProjectTaskPriority, dueAtEpochMillis: Long?) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty() || !beginSaving()) return
        save {
            repository.updateTask(
                task.copy(
                    title = cleanTitle,
                    description = description.trim().ifEmpty { null },
                    priority = priority,
                    dueAtEpochMillis = dueAtEpochMillis,
                    updatedAtEpochMillis = System.currentTimeMillis()
                )
            )
            _uiState.update { it.copy(message = "Task updated.") }
            reloadProjectData(task.projectId)
        }
    }

    fun cycleTaskStatus(task: ProjectTask) {
        if (!beginSaving()) return
        val next = when (task.status) {
            ProjectTaskStatus.NOT_STARTED -> ProjectTaskStatus.IN_PROGRESS
            ProjectTaskStatus.IN_PROGRESS -> ProjectTaskStatus.BLOCKED
            ProjectTaskStatus.BLOCKED -> ProjectTaskStatus.COMPLETED
            ProjectTaskStatus.COMPLETED, ProjectTaskStatus.CANCELLED -> ProjectTaskStatus.NOT_STARTED
        }
        save {
            val now = System.currentTimeMillis()
            repository.updateTask(
                task.copy(
                    status = next,
                    completedAtEpochMillis = if (next == ProjectTaskStatus.COMPLETED) now else null,
                    updatedAtEpochMillis = now
                )
            )
            reloadProjectData(task.projectId)
        }
    }

    fun deleteTask(task: ProjectTask) {
        if (!beginSaving()) return
        save {
            repository.deleteTask(task.id)
            _uiState.update { it.copy(message = "Task deleted.") }
            reloadProjectData(task.projectId)
        }
    }

    fun updateProjectStatus(status: ProjectStatus) {
        val project = _uiState.value.selectedProject ?: return
        if (!beginSaving()) return
        save {
            repository.updateProject(
                project.copy(status = status, updatedAtEpochMillis = System.currentTimeMillis())
            )
            reloadProjectData(project.id)
        }
    }

    /**
     * Reloads the list and, when requested, its selected project's current record and tasks.
     * All reads complete in this coroutine so callers cannot race a nested selection job.
     */
    private suspend fun reloadProjectData(selectedProjectId: String?) {
        val projects = repository.recentProjects()
        val selectedProject = selectedProjectId
            ?.let { id -> projects.firstOrNull { it.id == id }?.let { repository.getProject(id) } }
        val tasks = selectedProject?.let { repository.tasksForProject(it.id) }.orEmpty()

        selectionJob?.cancel()
        selectionRequestId = selectedProject?.id
        _uiState.update {
            it.copy(
                projects = projects,
                selectedProject = selectedProject,
                tasks = tasks,
                isLoading = false,
                error = null
            )
        }
    }

    private fun beginSaving(): Boolean {
        while (true) {
            val current = _uiState.value
            if (current.isSaving) return false
            if (_uiState.compareAndSet(current, current.copy(isSaving = true, error = null, message = null))) {
                return true
            }
        }
    }

    private fun save(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                _uiState.update { it.copy(isSaving = false) }
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isSaving = false) }
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = "Could not save this change. Existing project data was left unchanged."
                    )
                }
            }
        }
    }

    class Factory(private val repository: ProjectRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(ProjectViewModel::class.java)) {
                "Unknown ViewModel class: " + modelClass.name
            }
            return ProjectViewModel(repository) as T
        }
    }
}
