package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.assistant.AssistantToolCall
import com.irminsul.codex.domain.assistant.AssistantToolConfirmation
import com.irminsul.codex.domain.assistant.AssistantToolDispatcher
import com.irminsul.codex.domain.assistant.AssistantToolDispatchStatus
import com.irminsul.codex.domain.assistant.AssistantToolExecutionPolicy
import com.irminsul.codex.domain.assistant.AssistantToolExecutionIdentity
import com.irminsul.codex.domain.assistant.AssistantToolExecutionOutcome
import com.irminsul.codex.domain.assistant.AssistantDurableAsyncToolHandler
import com.irminsul.codex.domain.assistant.AssistantExternalEffectReconciler
import com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
import com.irminsul.codex.domain.agent.AgentExternalEffectReconciliationResult
import com.irminsul.codex.domain.assistant.AssistantAsyncToolHandler
import com.irminsul.codex.domain.assistant.AssistantToolRegistry
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.project.Project
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.project.ProjectTask
import com.irminsul.codex.domain.project.ProjectTaskStatus
import com.irminsul.codex.domain.project.TaskStatusUndoRequest
import com.irminsul.codex.domain.project.TaskStatusUndoResult
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.vault.VaultCreateResult
import com.irminsul.codex.domain.vault.VaultMutationReconciliation
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolder
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultNote
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IrminsulCapabilityToolRegistryTest {
    private val clock = Clock.fixed(Instant.ofEpochMilli(10_000), ZoneOffset.UTC)

    @Test
    fun retryGuaranteesAreExplicitAndExternalVaultEffectsRequireReconciliation() {
        val registrations = IrminsulCapabilityToolRegistry(
            memoryRepository = FakeMemoryRepository(),
            knowledgeGraphRepository = null,
            projectRepository = FakeProjectRepository(),
            vaultRepository = FakeVaultRepository(),
            clock = clock,
            executionJournal = FakeExecutionJournal(AgentExecutionStep(
                id = "seed-step", runId = "seed-run", sequence = 0, toolCallId = "seed-call",
                idempotencyKey = "seed-key", toolName = "seed.tool", argumentsJson = "{}",
                status = AgentExecutionStepStatus.SUCCEEDED, createdAtEpochMillis = 1, updatedAtEpochMillis = 1
            ))
        ).registrations()
        val dispatcher = AssistantToolDispatcher(AssistantToolRegistry(registrations), clock)

        assertEquals(AgentExecutionRetrySafety.LOCAL_IDEMPOTENT, dispatcher.retrySafety("memory.capture"))
        assertEquals(AgentExecutionRetrySafety.LOCAL_IDEMPOTENT, dispatcher.retrySafety("project.create"))
        assertEquals(AgentExecutionRetrySafety.LOCAL_IDEMPOTENT, dispatcher.retrySafety("project.task.create"))
        assertEquals(AgentExecutionRetrySafety.LOCAL_IDEMPOTENT, dispatcher.retrySafety("project.task.update_status"))
        assertEquals(AgentExecutionRetrySafety.LOCAL_IDEMPOTENT, dispatcher.retrySafety("project.task.undo_status"))
        assertEquals(
            AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            dispatcher.retrySafety("vault.note.create")
        )
        assertEquals(
            AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            dispatcher.retrySafety("vault.note.update")
        )
        assertEquals(AgentExecutionRetrySafety.NEVER, dispatcher.retrySafety("project.list"))
        assertEquals(AgentExecutionRetrySafety.NEVER, dispatcher.retrySafety("missing.tool"))

        val recoveredStep = AgentExecutionStep(
            id = "recovery-step", runId = "recovery-run", sequence = 0,
            toolCallId = "recovery-call", idempotencyKey = "recovery-key",
            toolName = "project.create", argumentsJson = """{"name":"Recovered"}""",
            status = AgentExecutionStepStatus.RECOVERY_PENDING,
            failureReason = "Fresh approval required.",
            createdAtEpochMillis = 10, updatedAtEpochMillis = 11,
            retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
            effectAdapterId = "irminsul.project.create",
            effectAdapterVersion = "2"
        )
        assertTrue(dispatcher.isRecoveryEligible(recoveredStep))
        assertFalse(dispatcher.isRecoveryEligible(recoveredStep.copy(toolName = "vault.note.create")))
        assertFalse(dispatcher.isRecoveryEligible(recoveredStep.copy(toolName = "missing.tool")))

        val revokedRegistry = AssistantToolDispatcher(
            AssistantToolRegistry(registrations.filterNot { it.definition.id == "project.create" }),
            clock
        )
        assertFalse(revokedRegistry.isRecoveryEligible(recoveredStep))
    }

    @Test
    fun projectCreationRequiresConfirmationAndWritesToCanonicalRepository() = runTest {
        val projects = FakeProjectRepository()
        val dispatcher = dispatcher(projects)
        val call = call(
            "project.create",
            "name" to text("Research workspace"),
            "description" to text("A local project")
        )

        val preview = dispatcher.dispatchAsync(call, allowedPolicy())
        assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
        assertTrue(preview.confirmationSummary.orEmpty().contains("Research workspace"))
        assertTrue(projects.projects.isEmpty())

        val result = dispatcher.dispatchAsync(
            call,
            allowedPolicy(),
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        )

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals(1, projects.projects.size)
        assertEquals("Research workspace", projects.projects.values.single().name)
    }

    @Test
    fun taskCreationChecksProjectAndTaskStatusUsesOptimisticRevision() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("project-1", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        val dispatcher = dispatcher(projects)

        val create = call(
            "project.task.create",
            "project_id" to text(project.id),
            "title" to text("Implement tool registry"),
            "priority" to text("HIGH")
        )
        val createResult = dispatcher.dispatchAsync(
            create, allowedPolicy(),
            AssistantToolConfirmation.Approved(create.callId, create.arguments)
        )
        assertEquals(AssistantToolDispatchStatus.SUCCESS, createResult.status)
        val task = projects.tasks.values.single()
        assertEquals("Implement tool registry", task.title)
        assertEquals("HIGH", task.priority.name)

        val update = call(
            "project.task.update_status",
            "task_id" to text(task.id),
            "expected_updated_at_epoch_ms" to number(task.updatedAtEpochMillis.toString()),
            "status" to text("COMPLETED")
        )
        val mutationBeforeImages = mutableListOf<String>()
        val updateResult = dispatcher.dispatchAsync(
            update, allowedPolicy(),
            AssistantToolConfirmation.Approved(update.callId, update.arguments),
            AssistantToolExecutionIdentity("test-run", "task-update-step", update.callId, "task-update-key") {
                mutationBeforeImages += it
                projects.mutationEvents += "before-image"
            }
        )
        assertEquals(AssistantToolDispatchStatus.SUCCESS, updateResult.status)
        assertEquals(ProjectTaskStatus.COMPLETED, projects.tasks.getValue(task.id).status)
        assertNotNull(projects.tasks.getValue(task.id).completedAtEpochMillis)
        assertEquals(1, mutationBeforeImages.size)
        val beforeImage = mutationBeforeImages.single()
        assertTrue(beforeImage.contains("\"schema\":\"irminsul.mutation.before-image.v2\""))
        assertTrue(beforeImage.contains("\"run_id\":\"test-run\""))
        assertTrue(beforeImage.contains("\"step_id\":\"task-update-step\""))
        assertTrue(beforeImage.contains("\"call_id\":\"${update.callId}\""))
        assertTrue(beforeImage.contains("\"idempotency_key\":\"task-update-key\""))
        assertTrue(beforeImage.contains("\"resource_id\":\"${task.id}\""))
        assertTrue(beforeImage.contains("\"resource_revision_epoch_ms\":${task.updatedAtEpochMillis}"))
        assertTrue(beforeImage.contains("\"project_id\":\"${task.projectId}\""))
        assertTrue(beforeImage.contains("\"title\":\"${task.title}\""))
        assertTrue(beforeImage.contains("\"status\":\"NOT_STARTED\""))
        assertTrue(beforeImage.contains("\"priority\":\"${task.priority.name}\""))
        assertTrue(beforeImage.contains("\"created_at_epoch_ms\":${task.createdAtEpochMillis}"))
        assertTrue(beforeImage.contains("\"updated_at_epoch_ms\":${task.updatedAtEpochMillis}"))
        assertEquals(listOf("before-image", "task-update"), projects.mutationEvents)

        val stale = update.copy(
            callId = "stale-call",
            arguments = objectValue(
                "task_id" to text(task.id),
                "expected_updated_at_epoch_ms" to number("1"),
                "status" to text("IN_PROGRESS")
            )
        )
        val staleResult = dispatcher.dispatchAsync(
            stale, allowedPolicy(),
            AssistantToolConfirmation.Approved(stale.callId, stale.arguments),
            AssistantToolExecutionIdentity("test-run", "task-stale-step", stale.callId, "task-stale-key") {
                mutationBeforeImages += it
            }
        )
        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, staleResult.status)
        assertEquals(ProjectTaskStatus.COMPLETED, projects.tasks.getValue(task.id).status)
    }


    @Test
    fun taskCreateIsOutcomeUnknownWhenCanonicalReadbackIsMissing() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("create-verify-project", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        projects.overridePostCreateTaskRead = true
        projects.postCreateTaskReadResult = null
        val dispatcher = dispatcher(projects)
        val call = call(
            "project.task.create",
            "project_id" to text(project.id),
            "title" to text("Verify durable create")
        )

        val result = dispatcher.dispatchAsync(
            call,
            allowedPolicy(),
            AssistantToolConfirmation.Approved(call.callId, call.arguments),
            AssistantToolExecutionIdentity("create-verify-run", "create-verify-step", call.callId, "create-verify-key") {}
        )

        assertEquals(AssistantToolDispatchStatus.OUTCOME_UNKNOWN, result.status)
        assertEquals(1, projects.tasks.size)
        assertEquals("Verify durable create", projects.tasks.values.single().title)
    }

    @Test
    fun taskCreateRecoversAmbiguousWriteOnlyAfterMatchingCanonicalReadback() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("create-recover-project", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        projects.throwAfterTaskCreate = true
        val dispatcher = dispatcher(projects)
        val call = call(
            "project.task.create",
            "project_id" to text(project.id),
            "title" to text("Recover committed create")
        )

        val result = dispatcher.dispatchAsync(
            call,
            allowedPolicy(),
            AssistantToolConfirmation.Approved(call.callId, call.arguments),
            AssistantToolExecutionIdentity("create-recover-run", "create-recover-step", call.callId, "create-recover-key") {}
        )

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals(1, projects.tasks.size)
        assertEquals("Recover committed create", projects.tasks.values.single().title)
    }

    @Test
    fun taskStatusMutationIsOutcomeUnknownWhenPostconditionDoesNotMatch() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("verify-project", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        val original = ProjectTask(
            id = "verify-task",
            projectId = project.id,
            title = "Verify status",
            createdAtEpochMillis = 1,
            updatedAtEpochMillis = 1
        )
        projects.createTask(original)
        projects.postMutationTaskRead = original
        val dispatcher = dispatcher(projects)
        val call = call(
            "project.task.update_status",
            "task_id" to text(original.id),
            "expected_updated_at_epoch_ms" to number(original.updatedAtEpochMillis.toString()),
            "status" to text("COMPLETED")
        )

        val result = dispatcher.dispatchAsync(
            call,
            allowedPolicy(),
            AssistantToolConfirmation.Approved(call.callId, call.arguments),
            AssistantToolExecutionIdentity("verify-run", "verify-step", call.callId, "verify-key") {}
        )

        assertEquals(AssistantToolDispatchStatus.OUTCOME_UNKNOWN, result.status)
        assertEquals(ProjectTaskStatus.COMPLETED, projects.tasks.getValue(original.id).status)
        assertEquals(original, projects.postMutationTaskRead)
    }

    @Test
    fun taskStatusMutationIsOutcomeUnknownWhenPostconditionReadFails() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("verify-read-project", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        val original = ProjectTask(
            id = "verify-read-task",
            projectId = project.id,
            title = "Verify read failure",
            createdAtEpochMillis = 1,
            updatedAtEpochMillis = 1
        )
        projects.createTask(original)
        projects.failPostMutationTaskRead = true
        val dispatcher = dispatcher(projects)
        val call = call(
            "project.task.update_status",
            "task_id" to text(original.id),
            "expected_updated_at_epoch_ms" to number(original.updatedAtEpochMillis.toString()),
            "status" to text("COMPLETED")
        )

        val result = dispatcher.dispatchAsync(
            call,
            allowedPolicy(),
            AssistantToolConfirmation.Approved(call.callId, call.arguments),
            AssistantToolExecutionIdentity("verify-read-run", "verify-read-step", call.callId, "verify-read-key") {}
        )

        assertEquals(AssistantToolDispatchStatus.OUTCOME_UNKNOWN, result.status)
        assertEquals(ProjectTaskStatus.COMPLETED, projects.tasks.getValue(original.id).status)
    }

    @Test
    fun taskStatusMutationIsAbortedWhenBeforeImageCannotBePersisted() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("project-before-image", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        val original = ProjectTask(
            id = "task-before-image",
            projectId = project.id,
            title = "Protect before-image",
            createdAtEpochMillis = 1,
            updatedAtEpochMillis = 1
        )
        projects.createTask(original)
        val dispatcher = dispatcher(projects)
        val call = call(
            "project.task.update_status",
            "task_id" to text(original.id),
            "expected_updated_at_epoch_ms" to number(original.updatedAtEpochMillis.toString()),
            "status" to text("COMPLETED")
        )

        val result = dispatcher.dispatchAsync(
            call, allowedPolicy(),
            AssistantToolConfirmation.Approved(call.callId, call.arguments),
            AssistantToolExecutionIdentity("before-image-run", "before-image-step", call.callId, "before-image-key") {
                error("Simulated durable journal write failure")
            }
        )

        assertEquals(AssistantToolDispatchStatus.OUTCOME_UNKNOWN, result.status)
        assertEquals(original, projects.tasks.getValue(original.id))
        assertTrue(projects.mutationEvents.isEmpty())
    }

    @Test
    fun taskStatusUndoRequiresSuccessfulIdentityBoundCompleteHistory() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("undo-project", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        val before = ProjectTask(
            id = "undo-task", projectId = project.id, title = "Undo task",
            createdAtEpochMillis = 1, updatedAtEpochMillis = 1
        )
        projects.createTask(before)
        val post = before.copy(
            status = ProjectTaskStatus.COMPLETED,
            completedAtEpochMillis = 10_000,
            updatedAtEpochMillis = 10_000
        )
        assertTrue(projects.updateTaskStatusIdempotently(post, before.updatedAtEpochMillis, before.status, before.completedAtEpochMillis, "original-key"))
        val beforeImage = """{"schema":"irminsul.mutation.before-image.v2","run_id":"original-run","step_id":"original-step","call_id":"original-call","idempotency_key":"original-key","resource_type":"project_task","resource_id":"undo-task","resource_revision_epoch_ms":1,"operation":"update_status","before":{"id":"undo-task","project_id":"undo-project","parent_task_id":null,"title":"Undo task","description":null,"status":"NOT_STARTED","priority":"NORMAL","due_at_epoch_ms":null,"completed_at_epoch_ms":null,"created_at_epoch_ms":1,"updated_at_epoch_ms":1}}"""
        val originalStep = AgentExecutionStep(
            id = "original-step", runId = "original-run", sequence = 0,
            toolCallId = "original-call", idempotencyKey = "original-key",
            toolName = "project.task.update_status",
            argumentsJson = """{"expected_updated_at_epoch_ms":1,"status":"COMPLETED","task_id":"undo-task"}""",
            status = AgentExecutionStepStatus.SUCCEEDED,
            resultJson = """{"status":"SUCCESS","message":"updated","output":{"status":"COMPLETED","task_id":"undo-task","updated_at_epoch_ms":10000}}""",
            createdAtEpochMillis = 1, updatedAtEpochMillis = 5,
            mutationBeforeImageJson = beforeImage
        )
        val journal = FakeExecutionJournal(originalStep)
        val dispatcher = dispatcher(projects, journal)
        val undo = call(
            "project.task.undo_status",
            "original_run_id" to text("original-run"),
            "original_step_id" to text("original-step"),
            "original_call_id" to text("original-call"),
            "task_id" to text("undo-task")
        )
        val undoBeforeImages = mutableListOf<String>()
        val preview = dispatcher.dispatchAsync(undo, allowedPolicy())
        assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
        assertEquals(post, projects.tasks.getValue(before.id))
        assertTrue(undoBeforeImages.isEmpty())
        val result = dispatcher.dispatchAsync(
            undo, allowedPolicy(),
            AssistantToolConfirmation.Approved(undo.callId, undo.arguments),
            AssistantToolExecutionIdentity("undo-run", "undo-step", undo.callId, "undo-key") {
                undoBeforeImages += it
                projects.mutationEvents += "undo-before-image"
            }
        )

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals(1, undoBeforeImages.size)
        assertTrue(undoBeforeImages.single().contains("\"run_id\":\"undo-run\""))
        assertTrue(undoBeforeImages.single().contains("\"step_id\":\"undo-step\""))
        assertTrue(undoBeforeImages.single().contains("\"call_id\":\"" + undo.callId + "\""))
        assertTrue(undoBeforeImages.single().contains("\"idempotency_key\":\"undo-key\""))
        assertTrue(undoBeforeImages.single().contains("\"operation\":\"undo_update_status\""))
        assertTrue(undoBeforeImages.single().contains("\"resource_id\":\"" + before.id + "\""))
        assertEquals(ProjectTaskStatus.NOT_STARTED, projects.tasks.getValue(before.id).status)
        assertEquals(10_001L, projects.tasks.getValue(before.id).updatedAtEpochMillis)
        assertEquals(listOf("undo-before-image", "task-undo"), projects.mutationEvents.takeLast(2))
        val duplicate = dispatcher.dispatchAsync(
            undo, allowedPolicy(), AssistantToolConfirmation.Approved(undo.callId, undo.arguments),
            AssistantToolExecutionIdentity("undo-run", "undo-step", undo.callId, "undo-key") {}
        )
        assertEquals(AssistantToolDispatchStatus.SUCCESS, duplicate.status)
        assertEquals(10_001L, projects.tasks.getValue(before.id).updatedAtEpochMillis)
    }

    @Test
    fun taskStatusUndoRejectsMismatchedRunAndMissingBeforeImage() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("undo-identity-project", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        val before = ProjectTask("undo-identity-task", project.id, title = "Original", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createTask(before)
        val post = before.copy(status = ProjectTaskStatus.IN_PROGRESS, updatedAtEpochMillis = 10_000)
        assertTrue(projects.updateTaskStatusIdempotently(post, before.updatedAtEpochMillis, before.status, before.completedAtEpochMillis, "identity-key"))
        val beforeImage = """{"schema":"irminsul.mutation.before-image.v2","run_id":"identity-run","step_id":"identity-step","call_id":"identity-call","idempotency_key":"identity-key","resource_type":"project_task","resource_id":"undo-identity-task","resource_revision_epoch_ms":1,"operation":"update_status","before":{"id":"undo-identity-task","project_id":"undo-identity-project","parent_task_id":null,"title":"Original","description":null,"status":"NOT_STARTED","priority":"NORMAL","due_at_epoch_ms":null,"completed_at_epoch_ms":null,"created_at_epoch_ms":1,"updated_at_epoch_ms":1}}"""
        val step = AgentExecutionStep(
            id = "identity-step", runId = "identity-run", sequence = 0, toolCallId = "identity-call",
            idempotencyKey = "identity-key", toolName = "project.task.update_status",
            argumentsJson = """{"expected_updated_at_epoch_ms":1,"status":"IN_PROGRESS","task_id":"undo-identity-task"}""",
            status = AgentExecutionStepStatus.SUCCEEDED,
            resultJson = """{"status":"SUCCESS","message":"updated","output":{"status":"IN_PROGRESS","task_id":"undo-identity-task","updated_at_epoch_ms":10000}}""",
            createdAtEpochMillis = 1, updatedAtEpochMillis = 5, mutationBeforeImageJson = beforeImage
        )
        val undo = call(
            "project.task.undo_status", "original_run_id" to text("identity-run"),
            "original_step_id" to text("identity-step"), "original_call_id" to text("identity-call"),
            "task_id" to text(before.id)
        )
        val wrongRun = undo.copy(arguments = objectValue(
            "original_run_id" to text("wrong-run"), "original_step_id" to text("identity-step"),
            "original_call_id" to text("identity-call"), "task_id" to text(before.id)
        ))
        val wrongRunResult = dispatcher(projects, FakeExecutionJournal(step)).dispatchAsync(
            wrongRun, allowedPolicy(), AssistantToolConfirmation.Approved(wrongRun.callId, wrongRun.arguments),
            AssistantToolExecutionIdentity("undo-run-1", "undo-step-1", wrongRun.callId, "undo-key-1") {}
        )
        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, wrongRunResult.status)
        val missingImageResult = dispatcher(projects, FakeExecutionJournal(step.copy(mutationBeforeImageJson = beforeImage.replace("\"description\":null,", "")))).dispatchAsync(
            undo, allowedPolicy(), AssistantToolConfirmation.Approved(undo.callId, undo.arguments),
            AssistantToolExecutionIdentity("undo-run-2", "undo-step-2", undo.callId, "undo-key-2") {}
        )
        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, missingImageResult.status)
        val failedOriginal = step.copy(
            status = AgentExecutionStepStatus.FAILED,
            resultJson = null,
            failureReason = "Original mutation did not commit"
        )
        val failedResult = dispatcher(projects, FakeExecutionJournal(failedOriginal)).dispatchAsync(
            undo, allowedPolicy(), AssistantToolConfirmation.Approved(undo.callId, undo.arguments),
            AssistantToolExecutionIdentity("undo-run-3", "undo-step-3", undo.callId, "undo-key-3") {}
        )
        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, failedResult.status)
        assertEquals(post, projects.tasks.getValue(before.id))
    }

    @Test
    fun taskStatusUndoIsOutcomeUnknownWhenCanonicalRestoreCannotBeVerified() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("undo-verify-project", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        val before = ProjectTask(
            id = "undo-verify-task", projectId = project.id, title = "Undo verification",
            createdAtEpochMillis = 1, updatedAtEpochMillis = 1
        )
        projects.createTask(before)
        val post = before.copy(
            status = ProjectTaskStatus.COMPLETED,
            completedAtEpochMillis = 10_000,
            updatedAtEpochMillis = 10_000
        )
        assertTrue(projects.updateTaskStatusIdempotently(
            post, before.updatedAtEpochMillis, before.status, before.completedAtEpochMillis, "undo-verify-original-key"
        ))
        val beforeImage = """{"schema":"irminsul.mutation.before-image.v2","run_id":"undo-verify-original-run","step_id":"undo-verify-original-step","call_id":"undo-verify-original-call","idempotency_key":"undo-verify-original-key","resource_type":"project_task","resource_id":"undo-verify-task","resource_revision_epoch_ms":1,"operation":"update_status","before":{"id":"undo-verify-task","project_id":"undo-verify-project","parent_task_id":null,"title":"Undo verification","description":null,"status":"NOT_STARTED","priority":"NORMAL","due_at_epoch_ms":null,"completed_at_epoch_ms":null,"created_at_epoch_ms":1,"updated_at_epoch_ms":1}}"""
        val originalStep = AgentExecutionStep(
            id = "undo-verify-original-step", runId = "undo-verify-original-run", sequence = 0,
            toolCallId = "undo-verify-original-call", idempotencyKey = "undo-verify-original-key",
            toolName = "project.task.update_status",
            argumentsJson = """{"expected_updated_at_epoch_ms":1,"status":"COMPLETED","task_id":"undo-verify-task"}""",
            status = AgentExecutionStepStatus.SUCCEEDED,
            resultJson = """{"status":"SUCCESS","message":"updated","output":{"status":"COMPLETED","task_id":"undo-verify-task","updated_at_epoch_ms":10000}}""",
            createdAtEpochMillis = 1, updatedAtEpochMillis = 5, mutationBeforeImageJson = beforeImage
        )
        val dispatcher = dispatcher(projects, FakeExecutionJournal(originalStep))
        val undo = call(
            "project.task.undo_status",
            "original_run_id" to text("undo-verify-original-run"),
            "original_step_id" to text("undo-verify-original-step"),
            "original_call_id" to text("undo-verify-original-call"),
            "task_id" to text(before.id)
        )
        // Simulate a provider returning stale canonical state after the CAS undo committed.
        projects.postUndoTaskRead = post
        val result = dispatcher.dispatchAsync(
            undo,
            allowedPolicy(),
            AssistantToolConfirmation.Approved(undo.callId, undo.arguments),
            AssistantToolExecutionIdentity("undo-verify-run", "undo-verify-step", undo.callId, "undo-verify-key") {}
        )

        assertEquals(AssistantToolDispatchStatus.OUTCOME_UNKNOWN, result.status)
        assertEquals(before.copy(updatedAtEpochMillis = 10_001), projects.tasks.getValue(before.id))
    }

    @Test
    fun taskStatusUndoRejectsInterveningTaskEditWithoutChangingIt() = runTest {
        val projects = FakeProjectRepository()
        val project = Project("undo-conflict-project", "Workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createProject(project)
        val before = ProjectTask("undo-conflict-task", project.id, title = "Original", createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        projects.createTask(before)
        val post = before.copy(status = ProjectTaskStatus.IN_PROGRESS, updatedAtEpochMillis = 10_000)
        assertTrue(projects.updateTaskStatusIdempotently(post, before.updatedAtEpochMillis, before.status, before.completedAtEpochMillis, "key"))
        projects.tasks[before.id] = post.copy(title = "User edit", updatedAtEpochMillis = 10_001)
        val beforeImage = """{"schema":"irminsul.mutation.before-image.v2","run_id":"run","step_id":"step","call_id":"call","idempotency_key":"key","resource_type":"project_task","resource_id":"undo-conflict-task","resource_revision_epoch_ms":1,"operation":"update_status","before":{"id":"undo-conflict-task","project_id":"undo-conflict-project","parent_task_id":null,"title":"Original","description":null,"status":"NOT_STARTED","priority":"NORMAL","due_at_epoch_ms":null,"completed_at_epoch_ms":null,"created_at_epoch_ms":1,"updated_at_epoch_ms":1}}"""
        val step = AgentExecutionStep(
            id = "step", runId = "run", sequence = 0, toolCallId = "call", idempotencyKey = "key",
            toolName = "project.task.update_status",
            argumentsJson = """{"expected_updated_at_epoch_ms":1,"status":"IN_PROGRESS","task_id":"undo-conflict-task"}""",
            status = AgentExecutionStepStatus.SUCCEEDED,
            resultJson = """{"status":"SUCCESS","message":"updated","output":{"status":"IN_PROGRESS","task_id":"undo-conflict-task","updated_at_epoch_ms":10000}}""",
            createdAtEpochMillis = 1, updatedAtEpochMillis = 5, mutationBeforeImageJson = beforeImage
        )
        val dispatcher = dispatcher(projects, FakeExecutionJournal(step))
        val undo = call(
            "project.task.undo_status",
            "original_run_id" to text("run"), "original_step_id" to text("step"),
            "original_call_id" to text("call"), "task_id" to text(before.id)
        )
        val result = dispatcher.dispatchAsync(
            undo, allowedPolicy(), AssistantToolConfirmation.Approved(undo.callId, undo.arguments),
            AssistantToolExecutionIdentity("undo-run", "undo-step", undo.callId, "undo-key") {}
        )
        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, result.status)
        assertEquals("User edit", projects.tasks.getValue(before.id).title)
        assertEquals(10_001L, projects.tasks.getValue(before.id).updatedAtEpochMillis)
    }

    @Test
    fun capturedMemoryRemainsCandidateWithAiInferenceProvenance() = runTest {
        val memories = FakeMemoryRepository()
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(
                IrminsulCapabilityToolRegistry(
                    memoryRepository = memories,
                    knowledgeGraphRepository = null,
                    projectRepository = null,
                    vaultRepository = null,
                    clock = clock
                ).registrations()
            ),
            clock
        )
        val call = call(
            "memory.capture",
            "category" to text("DECISION"),
            "content" to text("The user chose a local-first architecture.")
        )

        val preview = dispatcher.dispatchAsync(call, allowedPolicy())
        assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
        val result = dispatcher.dispatchAsync(
            call, allowedPolicy(),
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        )

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        val saved = memories.records.values.single()
        assertEquals("CANDIDATE", saved.status.name)
        assertEquals("AI_INFERENCE", saved.provenance.sourceType.name)
    }

    @Test
    fun projectListRequiresApprovalBeforeSharingLocalProjectAndTaskDetails() = runTest {
        val projects = FakeProjectRepository()
        projects.createProject(Project("project-list", "Private workspace", createdAtEpochMillis = 1, updatedAtEpochMillis = 1))
        projects.createTask(
            ProjectTask(
                id = "task-list",
                projectId = "project-list",
                title = "Confidential task",
                createdAtEpochMillis = 1,
                updatedAtEpochMillis = 1
            )
        )
        val dispatcher = dispatcher(projects)
        val call = call("project.list")

        val preview = dispatcher.dispatchAsync(call, allowedPolicy())
        assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
        assertTrue(preview.confirmationSummary.orEmpty().contains("20 local projects"))
        val result = dispatcher.dispatchAsync(
            call, allowedPolicy(),
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        )

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        val projectsValue = result.output?.fields?.get("projects") as StructuredData.ArrayValue
        val firstProject = projectsValue.items.single() as StructuredData.ObjectValue
        assertEquals(text("Private workspace"), firstProject.fields["name"])
        val tasks = firstProject.fields["tasks"] as StructuredData.ArrayValue
        assertEquals(1, tasks.items.size)
        val firstTask = tasks.items.single() as StructuredData.ObjectValue
        assertEquals(text("Confidential task"), firstTask.fields["title"])
        assertNotNull(firstTask.fields["updated_at_epoch_ms"])
    }

    @Test
    fun vaultNoteCreateRequiresDurableIdentityAndNeverFallsBackToOrdinaryCreate() = runTest {
        val vault = FakeVaultRepository()
        val registry = IrminsulCapabilityToolRegistry(
            memoryRepository = FakeMemoryRepository(),
            knowledgeGraphRepository = null,
            projectRepository = null,
            vaultRepository = vault,
            clock = clock
        )
        val registration = registry.registrations().single { it.definition.id == "vault.note.create" }
        val durableHandler = registration.handler as AssistantDurableAsyncToolHandler
        val asyncHandler = registration.handler as AssistantAsyncToolHandler
        val arguments = objectValue(
            "name" to text("durable note"),
            "content" to text("canonical content"),
            "parent_relative_path" to text("Research")
        )

        assertEquals(
            AssistantToolExecutionOutcome.DurableExecutionUnsupported,
            asyncHandler.executeAsync(arguments)
        )
        val identity = AssistantToolExecutionIdentity(
            "run-1", "step-1", "call-1", "stable-create-key",
            resourceIdentitySha256 = "a".repeat(64)
        )
        val result = durableHandler.executeAsync(arguments, identity)

        assertTrue(result is AssistantToolExecutionOutcome.Success)
        assertEquals(0, vault.ordinaryCreateCalls)
        assertEquals(1, vault.durableCreateCalls)
        assertEquals("stable-create-key", vault.lastIdempotencyKey)
        assertEquals("Research", vault.lastParentPath)
    }

    @Test
    fun vaultNoteCreatePreservesAmbiguousAdapterOutcome() = runTest {
        val vault = FakeVaultRepository().apply {
            createResult = VaultCreateResult.OutcomeUnknown
        }
        val registry = IrminsulCapabilityToolRegistry(
            memoryRepository = FakeMemoryRepository(),
            knowledgeGraphRepository = null,
            projectRepository = null,
            vaultRepository = vault,
            clock = clock
        )
        val handler = registry.registrations().single { it.definition.id == "vault.note.create" }
            .handler as AssistantDurableAsyncToolHandler
        val arguments = objectValue(
            "name" to text("uncertain note"),
            "content" to text("maybe committed")
        )

        val result = handler.executeAsync(
            arguments,
            AssistantToolExecutionIdentity(
                "run-unknown", "step-unknown", "call-unknown", "unknown-key",
                resourceIdentitySha256 = "a".repeat(64)
            )
        )

        assertTrue(result is AssistantToolExecutionOutcome.OutcomeUnknown)
        assertEquals(0, vault.ordinaryCreateCalls)
    }


    @Test
    fun vaultMutationHandlersExposeReceiptReconciliationBoundToStableAdapterIdentity() = runTest {
        val vault = FakeVaultRepository().apply {
            reconciliationResult = VaultMutationReconciliation.ConfirmedSuccess(
                """{"receipt":"provider-verified"}""", 900, "revision-2"
            )
        }
        val registry = IrminsulCapabilityToolRegistry(
            memoryRepository = FakeMemoryRepository(),
            knowledgeGraphRepository = null,
            projectRepository = null,
            vaultRepository = vault,
            clock = clock
        )
        val identity = AgentExternalEffectIdentity(
            "run-vault", "step-vault", "call-vault", "vault-operation-key",
            "vault.note.create", "a".repeat(64), "saf-markdown-reconciler-v1", "b".repeat(64)
        )
        listOf("vault.note.create", "vault.note.update").forEach { toolId ->
            val handler = registry.registrations().single { it.definition.id == toolId }.handler
            val durable = handler as AssistantDurableAsyncToolHandler
            val reconciler = handler as AssistantExternalEffectReconciler
            assertEquals("irminsul.android-saf.vault-mutation-receipt.v1", durable.effectAdapterId)
            assertEquals(durable.effectAdapterId, reconciler.reconciliationAdapterId)
            assertEquals(
                AgentExternalEffectReconciliationResult.ConfirmedSuccess(
                    """{"receipt":"provider-verified"}""", 900, "revision-2"
                ),
                reconciler.reconcileExternalEffect(identity.copy(toolName = toolId))
            )
        }
        assertEquals(2, vault.reconciliationCalls)
        assertEquals("b".repeat(64), vault.lastResourceIdentitySha256)
        assertEquals(0, vault.durableCreateCalls)
        assertEquals(0, vault.ordinaryCreateCalls)
    }

    @Test
    fun taskStatusUndoIsNotAdvertisedWithoutDurableExecutionJournal() {
        val registry = IrminsulCapabilityToolRegistry(
            memoryRepository = FakeMemoryRepository(),
            knowledgeGraphRepository = null,
            projectRepository = FakeProjectRepository(),
            vaultRepository = null,
            clock = clock
        )
        assertTrue(registry.registrations().none { it.definition.id == "project.task.undo_status" })
    }

    @Test
    fun registryExposesOnlyCapabilitiesWhoseRepositoriesAreWired() {
        val registry = IrminsulCapabilityToolRegistry(
            memoryRepository = FakeMemoryRepository(),
            knowledgeGraphRepository = null,
            projectRepository = null,
            vaultRepository = null,
            clock = clock
        )
        assertEquals(listOf("memory.capture"), registry.registrations().map { it.definition.id })
    }

    private fun dispatcher(projects: ProjectRepository, journal: AgentExecutionJournal? = null) = AssistantToolDispatcher(
        AssistantToolRegistry(
            IrminsulCapabilityToolRegistry(
                memoryRepository = FakeMemoryRepository(),
                knowledgeGraphRepository = null,
                projectRepository = projects,
                vaultRepository = null,
                clock = clock,
                executionJournal = journal
            ).registrations()
        ),
        clock
    )

    private fun call(toolId: String, vararg fields: Pair<String, StructuredData>) =
        AssistantToolCall("call-${toolId.replace('.', '-')}", toolId, objectValue(*fields))

    private fun allowedPolicy() = AssistantToolExecutionPolicy(canExecuteActions = true)
    private fun objectValue(vararg fields: Pair<String, StructuredData>) = StructuredData.ObjectValue(fields.toMap())
    private fun text(value: String) = StructuredData.StringValue(value)
    private fun number(value: String) = StructuredData.NumberValue(value)

    private class FakeVaultRepository : VaultRepository {
        var ordinaryCreateCalls = 0
        var durableCreateCalls = 0
        var lastIdempotencyKey: String? = null
        var lastParentPath: String? = null
        private val file = VaultFile("doc-1", "durable note.md", "Research/durable note.md", 17, 1, true)
        var reconciliationResult: VaultMutationReconciliation = VaultMutationReconciliation.Unsupported("not configured")
        var reconciliationCalls = 0
        var lastResourceIdentitySha256: String? = null
        var createResult: VaultCreateResult = VaultCreateResult.Created(file, "revision")

        override suspend fun currentVault() = VaultLocation("content://test/tree/root", "Test vault", true, true)
        override suspend fun selectVault(treeUri: String) = Unit
        override suspend fun clearVault() = Unit
        override suspend fun listMarkdownFiles() = listOf(file)
        override suspend fun listFolders(): List<VaultFolder> = emptyList()
        override suspend fun listAttachments(): List<VaultAttachment> = emptyList()
        override suspend fun readMarkdown(file: VaultFile) = VaultNote(file, "content", "revision")
        override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String) =
            VaultNote(file, content, "revision")
        override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile {
            ordinaryCreateCalls++
            return file
        }
        override suspend fun reconcileMutation(idempotencyKey: String): VaultMutationReconciliation {
            reconciliationCalls++
            return reconciliationResult
        }

        override suspend fun reconcileMutation(
            idempotencyKey: String,
            resourceIdentitySha256: String
        ): VaultMutationReconciliation {
            reconciliationCalls++
            lastResourceIdentitySha256 = resourceIdentitySha256
            return reconciliationResult
        }

        override suspend fun createMarkdownIdempotently(
            name: String,
            content: String,
            parentRelativePath: String,
            idempotencyKey: String
        ): VaultCreateResult {
            durableCreateCalls++
            lastIdempotencyKey = idempotencyKey
            lastParentPath = parentRelativePath
            return createResult
        }

        override suspend fun createMarkdownIdempotently(
            name: String,
            content: String,
            parentRelativePath: String,
            idempotencyKey: String,
            resourceIdentitySha256: String
        ): VaultCreateResult {
            durableCreateCalls++
            lastIdempotencyKey = idempotencyKey
            lastParentPath = parentRelativePath
            lastResourceIdentitySha256 = resourceIdentitySha256
            return createResult
        }

        override suspend fun updateMarkdownIdempotently(
            file: VaultFile,
            expectedRevision: String,
            content: String,
            idempotencyKey: String,
            resourceIdentitySha256: String
        ): VaultNote? {
            lastIdempotencyKey = idempotencyKey
            lastResourceIdentitySha256 = resourceIdentitySha256
            return VaultNote(file, content, "revision")
        }
        override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String) = file
        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) = Unit
    }

    private class FakeExecutionJournal(initial: AgentExecutionStep) : AgentExecutionJournal {
        private val steps = linkedMapOf(initial.id to initial)
        override suspend fun createStep(step: AgentExecutionStep) { steps[step.id] = step }
        override suspend fun updateStep(step: AgentExecutionStep) { steps[step.id] = step }
        override suspend fun getStep(id: String) = steps[id]
        override suspend fun listSteps(runId: String, limit: Int) = steps.values.filter { it.runId == runId }.take(limit)
        override suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long) = Unit
    }

    private class FakeProjectRepository : ProjectRepository {
        val projects = linkedMapOf<String, Project>()
        val tasks = linkedMapOf<String, ProjectTask>()
        val mutationEvents = mutableListOf<String>()
        var postMutationTaskRead: ProjectTask? = null
        var failPostMutationTaskRead: Boolean = false
        var postUndoTaskRead: ProjectTask? = null
        var overridePostCreateTaskRead: Boolean = false
        var postCreateTaskReadResult: ProjectTask? = null
        var throwAfterTaskCreate: Boolean = false
        private val createdTaskIds = mutableSetOf<String>()
        override suspend fun createProject(project: Project) { projects[project.id] = project }
        override suspend fun updateProject(project: Project) { projects[project.id] = project }
        override suspend fun getProject(id: String) = projects[id]
        override suspend fun recentProjects(limit: Int) = projects.values.take(limit)
        override suspend fun deleteProject(id: String) { projects.remove(id) }
        override suspend fun createTask(task: ProjectTask) {
            tasks[task.id] = task
            createdTaskIds += task.id
            if (throwAfterTaskCreate) error("Simulated repository failure after durable task create.")
        }
        override suspend fun updateTask(task: ProjectTask) { tasks[task.id] = task }
        private val taskUpdateReceipts = linkedMapOf<String, ProjectTask>()
        private val taskUpdateBeforeRevisions = linkedMapOf<String, Long>()
        private val undoReceipts = linkedMapOf<String, TaskStatusUndoRequest>()
        override suspend fun updateTaskStatusIdempotently(
            task: ProjectTask,
            expectedUpdatedAtEpochMillis: Long,
            expectedBeforeStatus: ProjectTaskStatus,
            expectedBeforeCompletedAtEpochMillis: Long?,
            idempotencyKey: String
        ): Boolean {
            taskUpdateReceipts[idempotencyKey]?.let { return it == task }
            val current = tasks[task.id] ?: return false
            val expectedBefore = task.copy(
                status = expectedBeforeStatus,
                completedAtEpochMillis = expectedBeforeCompletedAtEpochMillis,
                updatedAtEpochMillis = expectedUpdatedAtEpochMillis
            )
            if (current != expectedBefore) return false
            mutationEvents += "task-update"
            tasks[task.id] = task
            taskUpdateReceipts[idempotencyKey] = task
            taskUpdateBeforeRevisions[idempotencyKey] = expectedUpdatedAtEpochMillis
            return true
        }
        override suspend fun checkTaskStatusUndoReceipt(request: TaskStatusUndoRequest): TaskStatusUndoResult? =
            undoReceipts[request.undoIdempotencyKey]?.let {
                if (it == request) TaskStatusUndoResult.ALREADY_APPLIED else TaskStatusUndoResult.CONFLICT
            }
        override suspend fun undoTaskStatusMutation(request: TaskStatusUndoRequest): TaskStatusUndoResult {
            undoReceipts[request.undoIdempotencyKey]?.let {
                return if (it == request) TaskStatusUndoResult.ALREADY_APPLIED else TaskStatusUndoResult.CONFLICT
            }
            val original = taskUpdateReceipts[request.originalOperationKey] ?: return TaskStatusUndoResult.CONFLICT
            if (original != request.expectedPostMutation ||
                taskUpdateBeforeRevisions[request.originalOperationKey] != request.originalBeforeRevisionEpochMillis ||
                tasks[request.expectedPostMutation.id] != request.expectedPostMutation
            ) return TaskStatusUndoResult.CONFLICT
            mutationEvents += "task-undo"
            tasks[request.restoreBefore.id] = request.restoreBefore
            undoReceipts[request.undoIdempotencyKey] = request
            return TaskStatusUndoResult.APPLIED
        }
        override suspend fun getTask(id: String): ProjectTask? {
            if (id in createdTaskIds && overridePostCreateTaskRead) return postCreateTaskReadResult
            if ("task-undo" in mutationEvents) {
                postUndoTaskRead?.let { return it }
            }
            if ("task-update" in mutationEvents) {
                if (failPostMutationTaskRead) error("Simulated canonical read failure after task update.")
                postMutationTaskRead?.let { return it }
            }
            return tasks[id]
        }
        override suspend fun tasksForProject(projectId: String, limit: Int) =
            tasks.values.filter { it.projectId == projectId }.take(limit)
        override suspend fun deleteTask(id: String) { tasks.remove(id) }
    }

    private class FakeMemoryRepository : MemoryRepository {
        val records = linkedMapOf<String, MemoryRecord>()
        override suspend fun create(record: MemoryRecord) { records[record.id] = record }
        override suspend fun get(id: String) = records[id]
        override suspend fun recent(limit: Int) = records.values.take(limit)
        override suspend fun search(query: String, limit: Int) = records.values.filter { it.content.contains(query, true) }.take(limit)
        override suspend fun exportAll() = records.values.toList()
        override suspend fun importAll(records: List<MemoryRecord>) { records.forEach { this.records[it.id] = it } }
        override suspend fun appendRevision(
            id: String,
            expectedRevision: Int,
            content: String,
            recordedAtEpochMillis: Long,
            provenance: MemoryProvenance
        ): MemoryRecord {
            val current = records.getValue(id)
            val updated = current.appendRevision(content, recordedAtEpochMillis, provenance)
            records[id] = updated
            return updated
        }
    }
}
