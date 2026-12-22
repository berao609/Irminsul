package com.irminsul.codex.integration.project

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.data.project.TaskStatusUndoReceipt
import com.irminsul.codex.domain.project.*
import com.irminsul.codex.integration.security.ProjectCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.security.GeneralSecurityException

class RoomProjectRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomProjectRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java).build()
        repository = RoomProjectRepository(database.projectDao(), ProjectCipher(context))
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun projectAndTaskRoundTripKeepsSensitiveFieldsEncrypted() = runBlocking {
        val project = project("project-1", "Confidential initiative")
        repository.createProject(project)
        val task = task("task-1", project.id, "Private task title")
        repository.createTask(task)

        val projectRow = database.projectDao().getProject(project.id)!!
        val taskRow = database.projectDao().getTask(task.id)!!
        assertFalse(projectRow.encryptedPayload.contains(project.name))
        assertFalse(taskRow.encryptedPayload.contains(task.title))
        assertEquals(project, repository.getProject(project.id))
        assertEquals(task, repository.getTask(task.id))
        assertEquals(listOf(task), repository.tasksForProject(project.id))
    }

    @Test
    fun semanticSnapshotPagesAllProjectsAndTasks() = runBlocking {
        val projects = (0 until 205).map { project("paged-project-$it", "Project $it") }
        projects.forEach { repository.createProject(it) }
        val tasks = projects.mapIndexed { index, item -> task("paged-task-$index", item.id, "Task $index") }
        tasks.forEach { repository.createTask(it) }

        val (pagedProjects, pagedTasks) = repository.allForSemanticIndex(pageSize = 29)

        assertEquals(205, pagedProjects.size)
        assertEquals(205, pagedTasks.size)
        assertEquals(projects.map { it.id }.toSet(), pagedProjects.map { it.id }.toSet())
        assertEquals(tasks.map { it.id }.toSet(), pagedTasks.map { it.id }.toSet())
    }

    @Test
    fun taskRequiresExistingProjectAndParentInSameProject() {
        runBlocking {
            repository.createProject(project("one", "One"))
            repository.createProject(project("two", "Two"))
            repository.createTask(task("parent", "one", "Parent"))

            assertThrows(SQLiteConstraintException::class.java) {
                runBlocking { repository.createTask(task("orphan", "missing", "Orphan")) }
            }
            assertThrows(SQLiteConstraintException::class.java) {
                runBlocking { repository.createTask(task("cross-project-child", "two", "Child", "parent")) }
            }
        }
    }

    @Test
    fun deletingProjectOrParentTaskCascadesDependentTasks() = runBlocking {
        repository.createProject(project("project", "Project"))
        repository.createTask(task("parent", "project", "Parent"))
        repository.createTask(task("child", "project", "Child", "parent"))

        repository.deleteTask("parent")
        assertNull(repository.getTask("child"))

        repository.createTask(task("remaining", "project", "Remaining"))
        repository.deleteProject("project")
        assertNull(repository.getTask("remaining"))
        assertNull(repository.getProject("project"))
    }

    @Test
    fun indexedMetadataTamperingAndCiphertextMovementAreRejected() {
        runBlocking {
            val project = project("bound-project", "Bound project")
            repository.createProject(project)
            val row = database.projectDao().getProject(project.id)!!
            database.projectDao().updateProject(row.copy(updatedAtEpochMillis = 999))
            assertThrows(GeneralSecurityException::class.java) {
                runBlocking { repository.getProject(project.id) }
            }
        }
    }

    @Test
    fun taskCannotBeMovedToAnotherProjectOrParentByChangingMetadata() {
        runBlocking {
            repository.createProject(project("first", "First"))
            repository.createProject(project("second", "Second"))
            val task = task("bound-task", "first", "Bound task")
            repository.createTask(task)
            val row = database.projectDao().getTask(task.id)!!
            database.projectDao().updateTask(row.copy(projectId = "second"))
            assertThrows(GeneralSecurityException::class.java) {
                runBlocking { repository.getTask(task.id) }
            }
        }
    }


    @Test
    fun taskStatusMutationIsAtomicAndIdempotentAcrossRedelivery() = runBlocking {
        repository.createProject(project("status-project", "Status project"))
        val original = task("status-task", "status-project", "Status task")
        repository.createTask(original)
        val updated = original.copy(
            status = ProjectTaskStatus.COMPLETED,
            completedAtEpochMillis = 901,
            updatedAtEpochMillis = 901
        )

        assertTrue(repository.updateTaskStatusIdempotently(updated, original.updatedAtEpochMillis, original.status, original.completedAtEpochMillis, "run:step:call"))
        val persisted = repository.getTask(original.id)!!
        assertEquals(ProjectTaskStatus.COMPLETED, persisted.status)
        assertEquals(901L, persisted.updatedAtEpochMillis)

        // A retry may reconstruct a different candidate timestamp. The durable receipt
        // resolves it to the original committed mutation, not a second update.
        val replay = updated.copy(updatedAtEpochMillis = 1_500, completedAtEpochMillis = 1_500)
        assertTrue(repository.updateTaskStatusIdempotently(replay, original.updatedAtEpochMillis, persisted.status, persisted.completedAtEpochMillis, "run:step:call"))
        assertEquals(persisted, repository.getTask(original.id))

        val conflicting = updated.copy(
            status = ProjectTaskStatus.IN_PROGRESS,
            completedAtEpochMillis = null
        )
        assertFalse(repository.updateTaskStatusIdempotently(conflicting, original.updatedAtEpochMillis, original.status, original.completedAtEpochMillis, "run:step:call"))
        val changedContent = updated.copy(title = "Different task content")
        assertFalse(repository.updateTaskStatusIdempotently(changedContent, original.updatedAtEpochMillis, original.status, original.completedAtEpochMillis, "run:step:call"))
        assertEquals(persisted, repository.getTask(original.id))
    }

    @Test
    fun taskStatusMutationRejectsSameRevisionContentChangeBeforeCommit() = runBlocking {
        repository.createProject(project("status-race-project", "Status race project"))
        val original = task("status-race-task", "status-race-project", "Original task")
        repository.createTask(original)
        val candidate = original.copy(status = ProjectTaskStatus.IN_PROGRESS, updatedAtEpochMillis = 901)
        val intervening = original.copy(title = "Concurrent edit with same revision")
        repository.updateTask(intervening)

        assertFalse(
            repository.updateTaskStatusIdempotently(
                candidate,
                original.updatedAtEpochMillis,
                original.status,
                original.completedAtEpochMillis,
                "same-revision-race"
            )
        )
        assertEquals(intervening, repository.getTask(original.id))
    }

    @Test
    fun guardedTaskStatusUndoRequiresExactPostStateAndIsIdempotent() = runBlocking {
        repository.createProject(project("undo-project", "Undo project"))
        val original = task("undo-task", "undo-project", "Undo task")
        repository.createTask(original)
        val post = original.copy(
            status = ProjectTaskStatus.COMPLETED,
            completedAtEpochMillis = 901,
            updatedAtEpochMillis = 901
        )
        assertTrue(repository.updateTaskStatusIdempotently(post, original.updatedAtEpochMillis, original.status, original.completedAtEpochMillis, "original-operation"))
        val request = TaskStatusUndoRequest(
            originalOperationKey = "original-operation",
            undoIdempotencyKey = "undo-operation",
            originalBeforeRevisionEpochMillis = original.updatedAtEpochMillis,
            expectedPostMutation = post,
            restoreBefore = original.copy(updatedAtEpochMillis = 902)
        )

        assertEquals(TaskStatusUndoResult.APPLIED, repository.undoTaskStatusMutation(request))
        assertEquals(request.restoreBefore, repository.getTask(original.id))
        val reloadedContext = ApplicationProvider.getApplicationContext<Context>()
        val reloadedRepository = RoomProjectRepository(database.projectDao(), ProjectCipher(reloadedContext))
        assertEquals(TaskStatusUndoResult.ALREADY_APPLIED, reloadedRepository.undoTaskStatusMutation(request))
        assertEquals(request.restoreBefore, reloadedRepository.getTask(original.id))
        assertEquals(
            TaskStatusUndoResult.CONFLICT,
            repository.undoTaskStatusMutation(request.copy(restoreBefore = request.restoreBefore.copy(title = "Different request")))
        )
        assertEquals(request.restoreBefore, repository.getTask(original.id))
    }

    @Test
    fun guardedTaskStatusUndoRejectsInterveningEditAndMissingOriginalReceipt() = runBlocking {
        repository.createProject(project("undo-conflict-project", "Undo conflict project"))
        val original = task("undo-conflict-task", "undo-conflict-project", "Undo conflict task")
        repository.createTask(original)
        val post = original.copy(
            status = ProjectTaskStatus.IN_PROGRESS,
            updatedAtEpochMillis = 901
        )
        assertTrue(repository.updateTaskStatusIdempotently(post, original.updatedAtEpochMillis, original.status, original.completedAtEpochMillis, "original-conflict-operation"))
        val request = TaskStatusUndoRequest(
            originalOperationKey = "original-conflict-operation",
            undoIdempotencyKey = "undo-conflict-operation",
            originalBeforeRevisionEpochMillis = original.updatedAtEpochMillis,
            expectedPostMutation = post,
            restoreBefore = original.copy(updatedAtEpochMillis = 902)
        )
        val intervening = post.copy(title = "Edited by user", updatedAtEpochMillis = 903)
        repository.updateTask(intervening)
        assertEquals(TaskStatusUndoResult.CONFLICT, repository.undoTaskStatusMutation(request))
        assertEquals(intervening, repository.getTask(original.id))

        val missingReceipt = request.copy(originalOperationKey = "not-a-real-operation", undoIdempotencyKey = "another-undo")
        assertEquals(TaskStatusUndoResult.CONFLICT, repository.undoTaskStatusMutation(missingReceipt))
        assertEquals(intervening, repository.getTask(original.id))
    }

    @Test
    fun guardedUndoRollsBackReceiptWhenExactEncryptedPostStateDoesNotMatch() = runBlocking {
        repository.createProject(project("undo-cas-project", "Undo CAS project"))
        val original = task("undo-cas-task", "undo-cas-project", "Undo CAS task")
        repository.createTask(original)
        val post = original.copy(status = ProjectTaskStatus.IN_PROGRESS, updatedAtEpochMillis = 901)
        assertTrue(repository.updateTaskStatusIdempotently(post, original.updatedAtEpochMillis, original.status, original.completedAtEpochMillis, "undo-cas-original"))
        val receipt = TaskStatusUndoReceipt(
            idempotencyKey = "undo-cas-key",
            originalOperationKey = "undo-cas-original",
            taskId = original.id,
            originalBeforeRevisionEpochMillis = original.updatedAtEpochMillis,
            expectedPostRevision = post.updatedAtEpochMillis,
            encryptedRequestFingerprint = "not-a-real-ciphertext",
            resultingUpdatedAtEpochMillis = 902
        )

        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                database.projectDao().applyTaskStatusUndo(
                    receipt,
                    expectedPostEncryptedPayload = "not-the-current-ciphertext",
                    restoreEncryptedPayload = "unused-because-cas-fails"
                )
            }
        }
        assertNull(database.projectDao().getTaskStatusUndoReceipt("undo-cas-key"))
        assertEquals(post, repository.getTask(original.id))
    }

    private fun project(id: String, name: String) = Project(
        id = id, name = name, description = "Private project description",
        status = ProjectStatus.ACTIVE, createdAtEpochMillis = 100, updatedAtEpochMillis = 200
    )

    private fun task(id: String, projectId: String, title: String, parentId: String? = null) =
        ProjectTask(
            id = id, projectId = projectId, parentTaskId = parentId, title = title,
            description = "Private task description", status = ProjectTaskStatus.NOT_STARTED,
            priority = ProjectTaskPriority.HIGH, dueAtEpochMillis = 500,
            createdAtEpochMillis = 300, updatedAtEpochMillis = 400
        )
}
