package com.irminsul.codex.domain.project

/**
 * A user-owned workspace for goals, plans, and related tasks.
 * Identity is stable and independent of the editable display name.
 */
data class Project(
    val id: String,
    val name: String,
    val description: String? = null,
    val status: ProjectStatus = ProjectStatus.ACTIVE,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long
) {
    init {
        require(id.isNotBlank()) { "Project ID must not be blank." }
        require(name.isNotBlank()) { "Project name must not be blank." }
        require(description == null || description.isNotBlank()) {
            "Project description must be null or non-blank."
        }
        require(createdAtEpochMillis >= 0) {
            "Project creation time must be a non-negative epoch timestamp."
        }
        require(updatedAtEpochMillis >= createdAtEpochMillis) {
            "Project update time must not precede creation time."
        }
    }
}

enum class ProjectStatus {
    ACTIVE,
    ON_HOLD,
    COMPLETED,
    ARCHIVED
}

/** A task belongs to one project and may be nested under another task. */
data class ProjectTask(
    val id: String,
    val projectId: String,
    val parentTaskId: String? = null,
    val title: String,
    val description: String? = null,
    val status: ProjectTaskStatus = ProjectTaskStatus.NOT_STARTED,
    val priority: ProjectTaskPriority = ProjectTaskPriority.NORMAL,
    val dueAtEpochMillis: Long? = null,
    val completedAtEpochMillis: Long? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long
) {
    init {
        require(id.isNotBlank()) { "Task ID must not be blank." }
        require(projectId.isNotBlank()) { "Task project ID must not be blank." }
        require(parentTaskId == null || parentTaskId.isNotBlank()) {
            "Parent task ID must be null or non-blank."
        }
        require(parentTaskId != id) { "A task cannot be its own parent." }
        require(title.isNotBlank()) { "Task title must not be blank." }
        require(description == null || description.isNotBlank()) {
            "Task description must be null or non-blank."
        }
        require(dueAtEpochMillis == null || dueAtEpochMillis >= 0) {
            "Task due time must be a non-negative epoch timestamp."
        }
        require(createdAtEpochMillis >= 0) {
            "Task creation time must be a non-negative epoch timestamp."
        }
        require(updatedAtEpochMillis >= createdAtEpochMillis) {
            "Task update time must not precede creation time."
        }
        require(completedAtEpochMillis == null || completedAtEpochMillis >= createdAtEpochMillis) {
            "Task completion time must not precede creation time."
        }
        require(
            (status == ProjectTaskStatus.COMPLETED) == (completedAtEpochMillis != null)
        ) {
            "Completed tasks require a completion time; other statuses must not have one."
        }
    }
}

enum class ProjectTaskStatus {
    NOT_STARTED,
    IN_PROGRESS,
    BLOCKED,
    COMPLETED,
    CANCELLED
}

enum class ProjectTaskPriority {
    LOW,
    NORMAL,
    HIGH,
    URGENT
}
