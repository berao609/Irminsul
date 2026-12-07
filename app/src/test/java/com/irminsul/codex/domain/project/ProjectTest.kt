package com.irminsul.codex.domain.project

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProjectTest {
    @Test
    fun projectIdentityIsIndependentOfItsName() {
        val project = project()

        assertEquals("project-1", project.id)
        assertEquals("Irminsul", project.name)
    }

    @Test
    fun projectRejectsBlankIdentityAndInvalidChronology() {
        assertThrows(IllegalArgumentException::class.java) {
            project(id = " ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            project(createdAt = 200, updatedAt = 100)
        }
    }

    @Test
    fun taskPreservesProjectParentStatusPriorityAndDueDate() {
        val task = task(
            parent = "task-parent",
            status = ProjectTaskStatus.IN_PROGRESS,
            priority = ProjectTaskPriority.HIGH,
            dueAt = 500
        )

        assertEquals("project-1", task.projectId)
        assertEquals("task-parent", task.parentTaskId)
        assertEquals(ProjectTaskStatus.IN_PROGRESS, task.status)
        assertEquals(ProjectTaskPriority.HIGH, task.priority)
        assertEquals(500L, task.dueAtEpochMillis)
    }

    @Test
    fun completedTaskRequiresACompletionTimestamp() {
        assertThrows(IllegalArgumentException::class.java) {
            task(status = ProjectTaskStatus.COMPLETED)
        }
        assertThrows(IllegalArgumentException::class.java) {
            task(completedAt = 300)
        }
        val completed = task(
            status = ProjectTaskStatus.COMPLETED,
            completedAt = 400
        )
        assertEquals(400L, completed.completedAtEpochMillis)
    }

    @Test
    fun taskRejectsBlankReferencesSelfParentAndInvalidTimes() {
        assertThrows(IllegalArgumentException::class.java) {
            task(projectId = "")
        }
        assertThrows(IllegalArgumentException::class.java) {
            task(parent = "task-1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            task(dueAt = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            task(createdAt = 200, updatedAt = 100)
        }
    }

    private fun project(
        id: String = "project-1",
        createdAt: Long = 100,
        updatedAt: Long = 100
    ) = Project(
        id = id,
        name = "Irminsul",
        createdAtEpochMillis = createdAt,
        updatedAtEpochMillis = updatedAt
    )

    private fun task(
        projectId: String = "project-1",
        parent: String? = null,
        status: ProjectTaskStatus = ProjectTaskStatus.NOT_STARTED,
        priority: ProjectTaskPriority = ProjectTaskPriority.NORMAL,
        dueAt: Long? = null,
        completedAt: Long? = null,
        createdAt: Long = 100,
        updatedAt: Long = 100
    ) = ProjectTask(
        id = "task-1",
        projectId = projectId,
        parentTaskId = parent,
        title = "Build the next slice",
        status = status,
        priority = priority,
        dueAtEpochMillis = dueAt,
        completedAtEpochMillis = completedAt,
        createdAtEpochMillis = createdAt,
        updatedAtEpochMillis = updatedAt
    )
}
