package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantAsyncToolHandler
import com.irminsul.codex.domain.assistant.AssistantDurableAsyncToolHandler
import com.irminsul.codex.domain.assistant.AssistantExternalEffectReconciler
import com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
import com.irminsul.codex.domain.agent.AgentExternalEffectReconciliationResult
import com.irminsul.codex.domain.assistant.AssistantToolExecutionIdentity
import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.assistant.AssistantToolDefinition
import com.irminsul.codex.domain.assistant.AssistantToolExecutionOutcome
import com.irminsul.codex.domain.assistant.AssistantToolParameter
import com.irminsul.codex.domain.assistant.AssistantToolRegistration
import com.irminsul.codex.domain.assistant.AssistantToolRisk
import com.irminsul.codex.domain.assistant.AssistantToolStateValidation
import com.irminsul.codex.domain.assistant.AssistantToolValueType
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeEntityType
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeProvenance
import com.irminsul.codex.domain.knowledge.KnowledgeSourceType
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.memory.MemoryStatus
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.project.Project
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.project.ProjectStatus
import com.irminsul.codex.domain.project.ProjectTask
import com.irminsul.codex.domain.project.ProjectTaskPriority
import com.irminsul.codex.domain.project.ProjectTaskStatus
import com.irminsul.codex.domain.project.TaskStatusUndoRequest
import com.irminsul.codex.domain.project.TaskStatusUndoResult
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.vault.VaultCreateResult
import com.irminsul.codex.domain.vault.VaultMutationReconciliation
import java.time.Clock
import java.util.UUID
import org.json.JSONObject
import kotlinx.coroutines.CancellationException

/**
 * Shared catalog of real Irminsul operations. Assistant chat and internal agents
 * receive these same registrations through AssistantConversationServiceImpl.
 *
 * Every mutation requires exact-call confirmation. AI-created memory and graph
 * records retain AI_INFERENCE provenance rather than becoming user-confirmed facts.
 */
class IrminsulCapabilityToolRegistry(
    private val memoryRepository: MemoryRepository,
    private val knowledgeGraphRepository: KnowledgeGraphRepository?,
    private val projectRepository: ProjectRepository?,
    private val vaultRepository: VaultRepository?,
    private val clock: Clock = Clock.systemUTC(),
    private val executionJournal: AgentExecutionJournal? = null
) {
    fun registrations(): List<AssistantToolRegistration> = buildList {
        add(memoryCapture())
        knowledgeGraphRepository?.let { add(knowledgeEntityPropose(it)) }
        projectRepository?.let {
            add(projectList(it))
            add(projectCreate(it))
            add(projectTaskCreate(it))
            add(projectTaskUpdateStatus(it))
            executionJournal?.let { journal -> add(projectTaskUndoStatus(it, journal)) }
        }
        vaultRepository?.let {
            add(vaultNoteRead(it))
            add(vaultNoteCreate(it))
            add(vaultNoteUpdate(it))
        }
    }

    private fun memoryCapture() = registration(
        id = "memory.capture",
        description = "Save a proposed memory to the encrypted local memory store. The record is marked CANDIDATE with AI_INFERENCE provenance and is not treated as a user-confirmed fact.",
        parameters = listOf(
            stringParameter("category", MemoryCategory.entries.map { it.name }.toSet()),
            stringParameter("content", maxLength = MAX_CONTENT_CHARS)
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
            override val retrySafety = com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override val effectAdapterId = "irminsul.project.task.undo_status"
            override val effectAdapterVersion = "2"
            override val effectAdapterId = "irminsul.project.task.update_status"
            override val effectAdapterVersion = "2"
            override val effectAdapterId = "irminsul.project.task.create"
            override val effectAdapterVersion = "2"
            override val effectAdapterId = "irminsul.project.create"
            override val effectAdapterVersion = "2"
            override val effectAdapterId = "irminsul.knowledge.entity.propose"
            override val effectAdapterVersion = "2"
            override val effectAdapterId = "irminsul.memory.capture"
            override val effectAdapterVersion = "2"
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Save a candidate memory in ${string(arguments, "category")}: ${string(arguments, "content").trim()}"

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                val now = clock.millis()
                val category = MemoryCategory.valueOf(string(arguments, "category"))
                val record = MemoryRecord(
                    id = UUID.randomUUID().toString(),
                    category = category,
                    content = string(arguments, "content").trim(),
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    provenance = MemoryProvenance(
                        sourceType = MemorySourceType.AI_INFERENCE,
                        sourceId = "assistant-tool",
                        capturedAtEpochMillis = now
                    ),
                    status = MemoryStatus.CANDIDATE
                )
                memoryRepository.create(record)
                return success("Saved a candidate memory. Review and accept it in Memory before treating it as established knowledge.",
                    "record_id" to text(record.id), "status" to text(record.status.name))
            }

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue, identity: AssistantToolExecutionIdentity): AssistantToolExecutionOutcome {
                val now = clock.millis(); val category = MemoryCategory.valueOf(string(arguments, "category"))
                val content = string(arguments, "content").trim(); val id = stableId(identity)
                val record = MemoryRecord(id = id, category = category, content = content, createdAtEpochMillis = now,
                    updatedAtEpochMillis = now, provenance = MemoryProvenance(MemorySourceType.AI_INFERENCE, "assistant-tool", now), status = MemoryStatus.CANDIDATE)
                val committed = createIdempotently({ memoryRepository.get(id) }, { memoryRepository.create(record) }) {
                    it.category == category && it.content == content && it.status == MemoryStatus.CANDIDATE &&
                        it.provenance.sourceType == MemorySourceType.AI_INFERENCE && it.provenance.sourceId == "assistant-tool"
                }
                return when (committed) {
                    CreateVerification.VERIFIED -> success(
                        "Saved and independently verified the same candidate memory operation.",
                        "record_id" to text(id), "status" to text(MemoryStatus.CANDIDATE.name)
                    )
                    CreateVerification.CONFLICT -> AssistantToolExecutionOutcome.Failure(
                        "The idempotency key is already associated with different memory content."
                    )
                    CreateVerification.UNKNOWN -> AssistantToolExecutionOutcome.OutcomeUnknown(
                        "The memory create returned without a verifiable canonical record. Do not retry with a new execution key."
                    )
                }
            }
        }
    )

    private fun knowledgeEntityPropose(repository: KnowledgeGraphRepository) = registration(
        id = "knowledge.entity.propose",
        description = "Create a proposed knowledge-graph entity. The entity is marked AI_INFERENCE with provenance so it is not presented as user-confirmed.",
        parameters = listOf(
            stringParameter("type", KnowledgeEntityType.entries.map { it.name }.toSet()),
            stringParameter("name", maxLength = 160),
            stringParameter("description", required = false, maxLength = 2_000)
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
            override val retrySafety = com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Add a proposed ${string(arguments, "type")} entity: ${string(arguments, "name")}" + (optionalString(arguments, "description")?.let { " — $it" } ?: "")

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                val now = clock.millis()
                val entity = KnowledgeEntity(
                    id = UUID.randomUUID().toString(),
                    type = KnowledgeEntityType.valueOf(string(arguments, "type")),
                    name = string(arguments, "name").trim(),
                    description = optionalString(arguments, "description")?.trim()?.takeIf(String::isNotBlank),
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    provenance = KnowledgeProvenance(
                        sourceType = KnowledgeSourceType.AI_INFERENCE,
                        sourceId = "assistant-tool",
                        capturedAtEpochMillis = now
                    )
                )
                repository.createEntity(entity)
                return success("Created an AI-inferred graph entity. Its provenance remains unconfirmed.",
                    "entity_id" to text(entity.id), "provenance" to text(entity.provenance.sourceType.name))
            }

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue, identity: AssistantToolExecutionIdentity): AssistantToolExecutionOutcome {
                val now = clock.millis(); val type = KnowledgeEntityType.valueOf(string(arguments, "type"))
                val name = string(arguments, "name").trim(); val description = optionalString(arguments, "description")?.trim()?.takeIf(String::isNotBlank)
                val id = stableId(identity)
                val entity = KnowledgeEntity(id, type, name, description, now, now,
                    KnowledgeProvenance(KnowledgeSourceType.AI_INFERENCE, "assistant-tool", now))
                val committed = createIdempotently({ repository.getEntity(id) }, { repository.createEntity(entity) }) {
                    it.type == type && it.name == name && it.description == description &&
                        it.provenance.sourceType == KnowledgeSourceType.AI_INFERENCE && it.provenance.sourceId == "assistant-tool"
                }
                return when (committed) {
                    CreateVerification.VERIFIED -> success(
                        "Created and independently verified the same proposed graph entity.",
                        "entity_id" to text(id), "provenance" to text(KnowledgeSourceType.AI_INFERENCE.name)
                    )
                    CreateVerification.CONFLICT -> AssistantToolExecutionOutcome.Failure(
                        "The idempotency key is already associated with different graph content."
                    )
                    CreateVerification.UNKNOWN -> AssistantToolExecutionOutcome.OutcomeUnknown(
                        "The graph entity create returned without a verifiable canonical record. Do not retry with a new execution key."
                    )
                }
            }
        }
    )

    private fun projectList(repository: ProjectRepository) = registration(
        id = "project.list",
        description = "Read the local project workspace and its tasks. This shares the returned project and task details with the selected provider only after confirmation.",
        parameters = emptyList(),
        handler = object : BaseHandler() {
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Share up to 20 local projects and up to 20 tasks per project with the selected AI provider."

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                val projects = repository.recentProjects(20)
                val payload = StructuredData.ObjectValue(
                    mapOf("projects" to StructuredData.ArrayValue(projects.map { project ->
                        val tasks = repository.tasksForProject(project.id, 20)
                        StructuredData.ObjectValue(
                            mapOf(
                                "project_id" to text(project.id),
                                "name" to text(project.name),
                                "description" to (project.description?.let(::text) ?: StructuredData.NullValue),
                                "status" to text(project.status.name),
                                "tasks" to StructuredData.ArrayValue(tasks.map { task ->
                                    StructuredData.ObjectValue(
                                        mapOf(
                                            "task_id" to text(task.id),
                                            "title" to text(task.title),
                                            "description" to (task.description?.let(::text) ?: StructuredData.NullValue),
                                            "status" to text(task.status.name),
                                            "priority" to text(task.priority.name),
                                            "updated_at_epoch_ms" to StructuredData.NumberValue(task.updatedAtEpochMillis.toString()),
                                            "due_at_epoch_ms" to (task.dueAtEpochMillis?.let { StructuredData.NumberValue(it.toString()) } ?: StructuredData.NullValue)
                                        )
                                    )
                                })
                            )
                        )
                    }))
                )
                return AssistantToolExecutionOutcome.Success(
                    "Shared ${projects.size} local projects and their bounded task lists with the selected provider.",
                    payload
                )
            }
        }
    )

    private fun projectCreate(repository: ProjectRepository) = registration(
        id = "project.create",
        description = "Create a project in the local Irminsul project workspace.",
        parameters = listOf(
            stringParameter("name", maxLength = 120),
            stringParameter("description", required = false, maxLength = 2_000)
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
            override val retrySafety = com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Create project '${string(arguments, "name")}'" +
                    (optionalString(arguments, "description")?.let { " — $it" } ?: "")

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                val now = clock.millis()
                val project = Project(
                    id = UUID.randomUUID().toString(),
                    name = string(arguments, "name").trim(),
                    description = optionalString(arguments, "description")?.trim()?.takeIf(String::isNotBlank),
                    status = ProjectStatus.ACTIVE,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now
                )
                repository.createProject(project)
                return success("Created the project in the local workspace.",
                    "project_id" to text(project.id), "name" to text(project.name))
            }

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue, identity: AssistantToolExecutionIdentity): AssistantToolExecutionOutcome {
                val id = stableId(identity); val name = string(arguments, "name").trim()
                val description = optionalString(arguments, "description")?.trim()?.takeIf(String::isNotBlank); val now = clock.millis()
                val project = Project(id, name, description, ProjectStatus.ACTIVE, now, now)
                val committed = createIdempotently({ repository.getProject(id) }, { repository.createProject(project) }) {
                    it.name == name && it.description == description && it.status == ProjectStatus.ACTIVE
                }
                return when (committed) {
                    CreateVerification.VERIFIED -> success(
                        "Created and independently verified the same project operation.",
                        "project_id" to text(id), "name" to text(name)
                    )
                    CreateVerification.CONFLICT -> AssistantToolExecutionOutcome.Failure(
                        "The idempotency key is already associated with different project content."
                    )
                    CreateVerification.UNKNOWN -> AssistantToolExecutionOutcome.OutcomeUnknown(
                        "The project create returned without a verifiable canonical record. Do not retry with a new execution key."
                    )
                }
            }
        }
    )

    private fun projectTaskCreate(repository: ProjectRepository) = registration(
        id = "project.task.create",
        description = "Create a task under an existing local Irminsul project.",
        parameters = listOf(
            stringParameter("project_id", maxLength = 128),
            stringParameter("title", maxLength = 200),
            stringParameter("description", required = false, maxLength = 2_000),
            stringParameter("priority", required = false, allowed = ProjectTaskPriority.entries.map { it.name }.toSet())
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
            override val retrySafety = com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Create task '${string(arguments, "title")}' in project ${string(arguments, "project_id")}."

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                val projectId = string(arguments, "project_id")
                if (repository.getProject(projectId) == null) {
                    return AssistantToolExecutionOutcome.Failure("The target project no longer exists.")
                }
                val now = clock.millis()
                val task = ProjectTask(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    title = string(arguments, "title").trim(),
                    description = optionalString(arguments, "description")?.trim()?.takeIf(String::isNotBlank),
                    priority = optionalString(arguments, "priority")?.let(ProjectTaskPriority::valueOf)
                        ?: ProjectTaskPriority.NORMAL,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now
                )
                repository.createTask(task)
                return success("Created the task in the selected project.",
                    "task_id" to text(task.id), "project_id" to text(projectId))
            }

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue, identity: AssistantToolExecutionIdentity): AssistantToolExecutionOutcome {
                val projectId = string(arguments, "project_id")
                if (repository.getProject(projectId) == null) return AssistantToolExecutionOutcome.Failure("The target project no longer exists.")
                val id = stableId(identity); val title = string(arguments, "title").trim()
                val description = optionalString(arguments, "description")?.trim()?.takeIf(String::isNotBlank)
                val priority = optionalString(arguments, "priority")?.let(ProjectTaskPriority::valueOf) ?: ProjectTaskPriority.NORMAL
                val now = clock.millis()
                val task = ProjectTask(id = id, projectId = projectId, title = title, description = description,
                    priority = priority, createdAtEpochMillis = now, updatedAtEpochMillis = now)
                val committed = createIdempotently({ repository.getTask(id) }, { repository.createTask(task) }) {
                    it.projectId == projectId && it.title == title && it.description == description && it.priority == priority
                }
                return when (committed) {
                    CreateVerification.VERIFIED -> success(
                        "Created and independently verified the same task operation.",
                        "task_id" to text(id), "project_id" to text(projectId)
                    )
                    CreateVerification.CONFLICT -> AssistantToolExecutionOutcome.Failure(
                        "The idempotency key is already associated with different task content."
                    )
                    CreateVerification.UNKNOWN -> AssistantToolExecutionOutcome.OutcomeUnknown(
                        "The task create returned without a verifiable canonical record. Do not retry with a new execution key."
                    )
                }
            }
        }
    )

    private fun projectTaskUpdateStatus(repository: ProjectRepository) = registration(
        id = "project.task.update_status",
        description = "Change the status of an existing task. Supply its last-seen updated_at_epoch_ms to prevent overwriting a task changed since it was read.",
        parameters = listOf(
            stringParameter("task_id", maxLength = 128),
            numberParameter("expected_updated_at_epoch_ms", integer = true, minimum = "0"),
            stringParameter("status", ProjectTaskStatus.entries.map { it.name }.toSet())
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
            override val retrySafety = com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Change task ${string(arguments, "task_id")} to ${string(arguments, "status")}."

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue, identity: AssistantToolExecutionIdentity): AssistantToolExecutionOutcome {
                val id = string(arguments, "task_id")
                val task = repository.getTask(id) ?: return AssistantToolExecutionOutcome.Failure("The target task no longer exists.")
                val expected = number(arguments, "expected_updated_at_epoch_ms").toLong()
                val status = ProjectTaskStatus.valueOf(string(arguments, "status"))
                if (task.updatedAtEpochMillis != expected && task.status != status) {
                    return AssistantToolExecutionOutcome.Failure("The task changed since it was read. Refresh it before retrying.")
                }
                val minimumRevision = try {
                    Math.addExact(task.updatedAtEpochMillis, 1L)
                } catch (_: ArithmeticException) {
                    return AssistantToolExecutionOutcome.Failure("The task revision cannot be advanced safely.")
                }
                val now = maxOf(clock.millis(), minimumRevision)
                val updated = task.copy(status = status,
                    completedAtEpochMillis = if (status == ProjectTaskStatus.COMPLETED) now else null,
                    updatedAtEpochMillis = now)
                identity.recordMutationBeforeImage(
                    JSONObject().apply {
                        put("schema", "irminsul.mutation.before-image.v2")
                        put("run_id", identity.runId)
                        put("step_id", identity.stepId)
                        put("call_id", identity.callId)
                        put("idempotency_key", identity.idempotencyKey)
                        put("resource_type", "project_task")
                        put("resource_id", task.id)
                        put("resource_revision_epoch_ms", task.updatedAtEpochMillis)
                        put("operation", "update_status")
                        put("before", JSONObject().apply {
                            put("id", task.id)
                            put("project_id", task.projectId)
                            put("parent_task_id", task.parentTaskId ?: JSONObject.NULL)
                            put("title", task.title)
                            put("description", task.description ?: JSONObject.NULL)
                            put("status", task.status.name)
                            put("priority", task.priority.name)
                            put("due_at_epoch_ms", task.dueAtEpochMillis ?: JSONObject.NULL)
                            put("completed_at_epoch_ms", task.completedAtEpochMillis ?: JSONObject.NULL)
                            put("created_at_epoch_ms", task.createdAtEpochMillis)
                            put("updated_at_epoch_ms", task.updatedAtEpochMillis)
                        })
                    }.toString()
                )
                val applied = try {
                    repository.updateTaskStatusIdempotently(updated, expected, task.status, task.completedAtEpochMillis, identity.idempotencyKey)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IllegalStateException) {
                    return AssistantToolExecutionOutcome.Failure("The task changed during the update. Refresh it before retrying.")
                }
                if (!applied) return AssistantToolExecutionOutcome.Failure("The idempotency key was already used for a different task update.")
                val observed = try {
                    repository.getTask(id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return AssistantToolExecutionOutcome.OutcomeUnknown(
                        "The task update was accepted by the repository, but its postcondition could not be independently verified. Do not repeat the operation with a new execution key."
                    )
                }
                if (observed != updated) {
                    return AssistantToolExecutionOutcome.OutcomeUnknown(
                        "The task update returned, but the canonical task state does not match the expected postcondition. The result remains uncertain; refresh before taking further action."
                    )
                }
                return success("Updated and independently verified the same durable task-status operation.",
                    "task_id" to text(updated.id), "status" to text(updated.status.name),
                    "updated_at_epoch_ms" to StructuredData.NumberValue(updated.updatedAtEpochMillis.toString()))
            }
        }
    )

    private fun projectTaskUndoStatus(
        repository: ProjectRepository,
        journal: AgentExecutionJournal
    ) = registration(
        id = "project.task.undo_status",
        description = "Undo a successful project-task status update only when its original journal record is complete and the task still exactly matches that update.",
        parameters = listOf(
            stringParameter("original_run_id", maxLength = 128),
            stringParameter("original_step_id", maxLength = 128),
            stringParameter("original_call_id", maxLength = 128),
            stringParameter("task_id", maxLength = 128)
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
            override val retrySafety = com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Undo the recorded status change for task ${string(arguments, "task_id")}."

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported

            override suspend fun executeAsync(
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantToolExecutionOutcome {
                val originalRunId = string(arguments, "original_run_id")
                val originalStepId = string(arguments, "original_step_id")
                val originalCallId = string(arguments, "original_call_id")
                val taskId = string(arguments, "task_id")
                val original = try {
                    journal.getStep(originalStepId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return AssistantToolExecutionOutcome.Failure("The original mutation record could not be verified.")
                } ?: return AssistantToolExecutionOutcome.Failure("The original mutation record is missing.")
                if (original.runId != originalRunId || original.id != originalStepId ||
                    original.toolCallId != originalCallId || original.toolName != "project.task.update_status" ||
                    original.status != AgentExecutionStepStatus.SUCCEEDED || original.resultJson.isNullOrBlank() ||
                    original.mutationBeforeImageJson.isNullOrBlank() ||
                    original.idempotencyKey.isBlank() || original.idempotencyKey == identity.idempotencyKey
                ) return AssistantToolExecutionOutcome.Failure("The original mutation history is incomplete or does not match the supplied identity.")

                val beforeImage: JSONObject
                val before: ProjectTask
                val originalArguments: JSONObject
                val originalRequestedStatus: String
                val recordedResult: JSONObject
                try {
                    beforeImage = JSONObject(original.mutationBeforeImageJson)
                    if (beforeImage.requiredString("schema") != "irminsul.mutation.before-image.v2" ||
                        beforeImage.requiredString("run_id") != originalRunId ||
                        beforeImage.requiredString("step_id") != originalStepId ||
                        beforeImage.requiredString("call_id") != originalCallId ||
                        beforeImage.requiredString("idempotency_key") != original.idempotencyKey ||
                        beforeImage.requiredString("resource_type") != "project_task" ||
                        beforeImage.requiredString("resource_id") != taskId ||
                        beforeImage.requiredString("operation") != "update_status"
                    ) return AssistantToolExecutionOutcome.Failure("The original before-image identity is invalid.")
                    val beforeJson = beforeImage.getJSONObject("before")
                    if (!listOf(
                        "id", "project_id", "parent_task_id", "title", "description", "status",
                        "priority", "due_at_epoch_ms", "completed_at_epoch_ms",
                        "created_at_epoch_ms", "updated_at_epoch_ms"
                    ).all(beforeJson::has)
                    ) return AssistantToolExecutionOutcome.Failure("The original before-image does not contain the complete task snapshot.")
                    before = ProjectTask(
                        id = beforeJson.requiredString("id"),
                        projectId = beforeJson.requiredString("project_id"),
                        parentTaskId = beforeJson.optionalNullableString("parent_task_id"),
                        title = beforeJson.requiredString("title"),
                        description = beforeJson.optionalNullableString("description"),
                        status = ProjectTaskStatus.valueOf(beforeJson.requiredString("status")),
                        priority = ProjectTaskPriority.valueOf(beforeJson.requiredString("priority")),
                        dueAtEpochMillis = beforeJson.optionalNullableLong("due_at_epoch_ms"),
                        completedAtEpochMillis = beforeJson.optionalNullableLong("completed_at_epoch_ms"),
                        createdAtEpochMillis = beforeJson.requiredLong("created_at_epoch_ms"),
                        updatedAtEpochMillis = beforeJson.requiredLong("updated_at_epoch_ms")
                    )
                    if (before.id != taskId || beforeImage.requiredLong("resource_revision_epoch_ms") != before.updatedAtEpochMillis) {
                        return AssistantToolExecutionOutcome.Failure("The original before-image resource revision is invalid.")
                    }
                    originalArguments = JSONObject(original.argumentsJson)
                    if (originalArguments.requiredString("task_id") != taskId ||
                        originalArguments.requiredLong("expected_updated_at_epoch_ms") != before.updatedAtEpochMillis
                    ) return AssistantToolExecutionOutcome.Failure("The original call arguments do not match the before-image.")
                    originalRequestedStatus = originalArguments.requiredString("status")
                    recordedResult = JSONObject(original.resultJson)
                    if (recordedResult.requiredString("status") != "SUCCESS") {
                        return AssistantToolExecutionOutcome.Failure("The original mutation did not record a successful result.")
                    }
                } catch (_: Exception) {
                    return AssistantToolExecutionOutcome.Failure("The original mutation history is malformed or incomplete.")
                }

                val output = recordedResult.optJSONObject("output")
                    ?: return AssistantToolExecutionOutcome.Failure("The original mutation result is incomplete.")
                val postRevision = (output.opt("updated_at_epoch_ms") as? Number)?.toString()?.toLongOrNull()
                    ?: return AssistantToolExecutionOutcome.Failure("The original mutation result has an invalid task revision.")
                val outputTaskId = output.opt("task_id") as? String
                val outputStatus = output.opt("status") as? String
                val postStatus = outputStatus?.let { runCatching { ProjectTaskStatus.valueOf(it) }.getOrNull() }
                if (outputTaskId != taskId || postRevision <= before.updatedAtEpochMillis ||
                    postStatus == null || originalRequestedStatus != postStatus.name
                ) return AssistantToolExecutionOutcome.Failure("The original mutation result does not match its call identity.")

                val expectedPost = before.copy(
                    status = postStatus,
                    completedAtEpochMillis = if (postStatus == ProjectTaskStatus.COMPLETED) postRevision else null,
                    updatedAtEpochMillis = postRevision
                )
                val restoreRevision = try {
                    Math.addExact(postRevision, 1L)
                } catch (_: ArithmeticException) {
                    return AssistantToolExecutionOutcome.Failure("The task revision cannot be advanced safely for undo.")
                }
                val restore = before.copy(updatedAtEpochMillis = restoreRevision)
                val request = TaskStatusUndoRequest(
                    original.idempotencyKey, identity.idempotencyKey, before.updatedAtEpochMillis, expectedPost, restore
                )
                suspend fun verifyUndoPostcondition(): AssistantToolExecutionOutcome? {
                    val observed = try {
                        repository.getTask(taskId)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        return AssistantToolExecutionOutcome.OutcomeUnknown(
                            "The undo operation returned, but its canonical postcondition could not be read. Do not repeat it with a new execution key."
                        )
                    }
                    return if (observed == restore) null else AssistantToolExecutionOutcome.OutcomeUnknown(
                        "The undo operation returned, but the canonical task does not match the expected restored state. Its outcome remains uncertain."
                    )
                }
                val existingUndo = try {
                    repository.checkTaskStatusUndoReceipt(request)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return AssistantToolExecutionOutcome.Failure("The undo receipt could not be verified; the task was not changed.")
                }
                when (existingUndo) {
                    TaskStatusUndoResult.ALREADY_APPLIED -> {
                        verifyUndoPostcondition()?.let { return it }
                        return success(
                            "This undo operation was already applied and its canonical result was independently verified.",
                            "task_id" to text(taskId), "status" to text(restore.status.name),
                            "updated_at_epoch_ms" to StructuredData.NumberValue(restore.updatedAtEpochMillis.toString())
                        )
                    }
                    TaskStatusUndoResult.CONFLICT -> return AssistantToolExecutionOutcome.Failure(
                        "The undo idempotency key is already bound to a different request."
                    )
                    TaskStatusUndoResult.APPLIED, TaskStatusUndoResult.UNSUPPORTED, null -> Unit
                }
                val current = try {
                    repository.getTask(taskId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return AssistantToolExecutionOutcome.Failure("The current task state could not be verified; undo was not applied.")
                } ?: return AssistantToolExecutionOutcome.Failure("The task no longer exists; undo was not applied.")
                if (current != expectedPost) {
                    return AssistantToolExecutionOutcome.Failure("The task has changed since the original mutation; guarded undo was rejected.")
                }

                try {
                    identity.recordMutationBeforeImage(
                        JSONObject().apply {
                            put("schema", "irminsul.mutation.before-image.v2")
                            put("run_id", identity.runId)
                            put("step_id", identity.stepId)
                            put("call_id", identity.callId)
                            put("idempotency_key", identity.idempotencyKey)
                            put("resource_type", "project_task")
                            put("resource_id", current.id)
                            put("resource_revision_epoch_ms", current.updatedAtEpochMillis)
                            put("operation", "undo_update_status")
                            put("before", JSONObject().apply {
                                put("id", current.id); put("project_id", current.projectId)
                                put("parent_task_id", current.parentTaskId ?: JSONObject.NULL)
                                put("title", current.title); put("description", current.description ?: JSONObject.NULL)
                                put("status", current.status.name); put("priority", current.priority.name)
                                put("due_at_epoch_ms", current.dueAtEpochMillis ?: JSONObject.NULL)
                                put("completed_at_epoch_ms", current.completedAtEpochMillis ?: JSONObject.NULL)
                                put("created_at_epoch_ms", current.createdAtEpochMillis)
                                put("updated_at_epoch_ms", current.updatedAtEpochMillis)
                            })
                        }.toString()
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return AssistantToolExecutionOutcome.Failure("The undo journal could not be persisted; no task change was attempted.")
                }

                return when (repository.undoTaskStatusMutation(request)) {
                    TaskStatusUndoResult.APPLIED, TaskStatusUndoResult.ALREADY_APPLIED -> {
                        verifyUndoPostcondition()?.let { return it }
                        success(
                            "Restored the task's pre-mutation state and independently verified the canonical result.",
                            "task_id" to text(taskId), "status" to text(restore.status.name),
                            "updated_at_epoch_ms" to StructuredData.NumberValue(restore.updatedAtEpochMillis.toString())
                        )
                    }
                    TaskStatusUndoResult.CONFLICT -> AssistantToolExecutionOutcome.Failure(
                        "The task or undo receipt changed. No restore was applied."
                    )
                    TaskStatusUndoResult.UNSUPPORTED -> AssistantToolExecutionOutcome.DurableExecutionUnsupported
                }
            }
        }
    )

    private fun JSONObject.requiredString(name: String): String =
        get(name) as? String ?: throw IllegalArgumentException("Expected string field '$name'.")

    private fun JSONObject.requiredLong(name: String): Long {
        val value = get(name)
        require(value is Number) { "Expected integer field '$name'." }
        return value.toString().toLongOrNull()
            ?: throw IllegalArgumentException("Expected integer field '$name'.")
    }

    private fun JSONObject.optionalNullableString(name: String): String? {
        val value = get(name)
        return if (value == JSONObject.NULL) null else value as? String
            ?: throw IllegalArgumentException("Expected nullable string field '$name'.")
    }

    private fun JSONObject.optionalNullableLong(name: String): Long? {
        val value = get(name)
        if (value == JSONObject.NULL) return null
        require(value is Number) { "Expected nullable integer field '$name'." }
        return value.toString().toLongOrNull()
            ?: throw IllegalArgumentException("Expected nullable integer field '$name'.")
    }


    private suspend fun reconcileVaultMutation(
        repository: VaultRepository,
        identity: AgentExternalEffectIdentity
    ): AgentExternalEffectReconciliationResult =
        when (val result = repository.reconcileMutation(identity.idempotencyKey, identity.resourceIdentitySha256)) {
            is VaultMutationReconciliation.ConfirmedSuccess ->
                AgentExternalEffectReconciliationResult.ConfirmedSuccess(
                    result.receiptPayloadJson, result.observedAtEpochMillis, result.resourceRevision
                )
            is VaultMutationReconciliation.ConfirmedFailure ->
                AgentExternalEffectReconciliationResult.ConfirmedFailure(
                    result.receiptPayloadJson, result.observedAtEpochMillis,
                    result.reason, result.resourceRevision
                )
            is VaultMutationReconciliation.StillUnknown ->
                AgentExternalEffectReconciliationResult.StillUnknown(
                    result.observedAtEpochMillis, result.reason
                )
            is VaultMutationReconciliation.Unsupported ->
                AgentExternalEffectReconciliationResult.Unsupported(
                    clock.millis().coerceAtLeast(0), result.reason
                )
        }

    private fun vaultNoteRead(repository: VaultRepository) = registration(
        id = "vault.note.read",
        description = "Read a Markdown note from the selected vault. The note content is shared with the selected provider only after explicit confirmation.",
        parameters = listOf(stringParameter("relative_path", maxLength = 500)),
        handler = object : BaseHandler() {
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Read and share the Markdown note at '${string(arguments, "relative_path")}' with the selected AI provider."

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                val vault = repository.currentVault()
                    ?: return AssistantToolExecutionOutcome.Failure("No vault is selected.")
                if (!vault.isAvailable) return AssistantToolExecutionOutcome.Failure("The selected vault is unavailable.")
                val path = string(arguments, "relative_path")
                val file = repository.listMarkdownFiles().firstOrNull { it.relativePath == path }
                    ?: return AssistantToolExecutionOutcome.Failure("The requested note no longer exists in the selected vault.")
                val note = repository.readMarkdown(file, MAX_SHARED_NOTE_BYTES)
                return AssistantToolExecutionOutcome.Success(
                    "Read the note. Its content is included in the tool result for this approved turn.",
                    StructuredData.ObjectValue(
                        mapOf(
                            "relative_path" to text(note.file.relativePath),
                            "revision" to text(note.revision),
                            "content" to text(note.content)
                        )
                    )
                )
            }
        }
    )

    private fun vaultNoteUpdate(repository: VaultRepository) = registration(
        id = "vault.note.update",
        description = "Replace a Markdown note in the selected writable vault. Requires the last-seen SHA-256 revision and a durable provider operation receipt for safe redelivery.",
        parameters = listOf(
            stringParameter("relative_path", maxLength = 500),
            stringParameter("expected_revision", maxLength = 64),
            stringParameter("content", maxLength = MAX_CONTENT_CHARS)
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler, AssistantExternalEffectReconciler {
            override val retrySafety = com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
            override val effectAdapterId = VAULT_MUTATION_RECONCILIATION_ADAPTER_ID
            override val effectAdapterVersion = VAULT_MUTATION_RECONCILIATION_ADAPTER_VERSION
            override val reconciliationAdapterId = VAULT_MUTATION_RECONCILIATION_ADAPTER_ID
            override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) =
                "vault.note.update\u0000${string(arguments, "relative_path").trim()}"
            override suspend fun reconcileExternalEffect(identity: AgentExternalEffectIdentity) =
                reconcileVaultMutation(repository, identity)
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Replace '${string(arguments, "relative_path")}' at revision ${string(arguments, "expected_revision")}. Full replacement content:\\n${string(arguments, "content")}"

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported

            override suspend fun executeAsync(
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantToolExecutionOutcome {
                val vault = repository.currentVault()
                    ?: return AssistantToolExecutionOutcome.Failure("No vault is selected.")
                if (!vault.isAvailable || !vault.isWritable) {
                    return AssistantToolExecutionOutcome.Failure("The selected vault is unavailable or read-only.")
                }
                val path = string(arguments, "relative_path")
                val file = repository.listMarkdownFiles().firstOrNull { it.relativePath == path }
                    ?: return AssistantToolExecutionOutcome.Failure("The requested note no longer exists in the selected vault.")
                val expectedRevision = string(arguments, "expected_revision")
                val resourceIdentity = identity.resourceIdentitySha256
                    ?: return AssistantToolExecutionOutcome.DurableExecutionUnsupported
                val updated = repository.updateMarkdownIdempotently(
                    file, expectedRevision, string(arguments, "content"), identity.idempotencyKey,
                    resourceIdentity
                ) ?: return AssistantToolExecutionOutcome.DurableExecutionUnsupported
                return success(
                    "Updated or reconciled the same Markdown note operation.",
                    "relative_path" to text(updated.file.relativePath),
                    "revision" to text(updated.revision)
                )
            }
        }
    )

    private fun vaultNoteCreate(repository: VaultRepository) = registration(
        id = "vault.note.create",
        description = "Create a Markdown note in the currently selected writable vault. This writes canonical content to the user's selected document provider.",
        parameters = listOf(
            stringParameter("name", maxLength = 100),
            stringParameter("content", required = false, maxLength = MAX_CONTENT_CHARS),
            stringParameter("parent_relative_path", required = false, maxLength = 500)
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler, AssistantExternalEffectReconciler {
            override val retrySafety = com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
            override val effectAdapterId = VAULT_MUTATION_RECONCILIATION_ADAPTER_ID
            override val effectAdapterVersion = VAULT_MUTATION_RECONCILIATION_ADAPTER_VERSION
            override val reconciliationAdapterId = VAULT_MUTATION_RECONCILIATION_ADAPTER_ID
            override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) =
                "vault.note.create\u0000${optionalString(arguments, "parent_relative_path").orEmpty().trim()}\u0000${string(arguments, "name").trim()}"
            override suspend fun reconcileExternalEffect(identity: AgentExternalEffectIdentity) =
                reconcileVaultMutation(repository, identity)
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Create Markdown note '${string(arguments, "name")}'" +
                    (optionalString(arguments, "parent_relative_path")?.takeIf(String::isNotBlank)?.let { " in $it" } ?: "") +
                    ". Full content to write:\n${optionalString(arguments, "content").orEmpty()}"

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported

            override suspend fun executeAsync(
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantToolExecutionOutcome {
                val vault = repository.currentVault()
                    ?: return AssistantToolExecutionOutcome.Failure("No vault is selected.")
                if (!vault.isAvailable || !vault.isWritable) {
                    return AssistantToolExecutionOutcome.Failure("The selected vault is unavailable or read-only.")
                }
                val resourceIdentity = identity.resourceIdentitySha256
                    ?: return AssistantToolExecutionOutcome.DurableExecutionUnsupported
                return when (val result = repository.createMarkdownIdempotently(
                    name = string(arguments, "name").trim(),
                    content = optionalString(arguments, "content").orEmpty(),
                    parentRelativePath = optionalString(arguments, "parent_relative_path").orEmpty().trim(),
                    idempotencyKey = identity.idempotencyKey,
                    resourceIdentitySha256 = resourceIdentity
                )) {
                    is VaultCreateResult.Created -> success(
                        "Created the Markdown note in the selected vault.",
                        "document_id" to text(result.file.documentId),
                        "relative_path" to text(result.file.relativePath),
                        "revision" to text(result.revision),
                        "reconciled" to StructuredData.BooleanValue(false)
                    )
                    is VaultCreateResult.AlreadyCreated -> success(
                        "Reconciled the same Markdown note creation; no second file was created.",
                        "document_id" to text(result.file.documentId),
                        "relative_path" to text(result.file.relativePath),
                        "revision" to text(result.revision),
                        "reconciled" to StructuredData.BooleanValue(true)
                    )
                    VaultCreateResult.Conflict -> AssistantToolExecutionOutcome.Failure(
                        "The note creation conflicts with an existing document or a different request using this execution key. Existing vault content was preserved."
                    )
                    VaultCreateResult.OutcomeUnknown -> AssistantToolExecutionOutcome.OutcomeUnknown(
                        "The storage provider may have created the note, but its outcome cannot be proven. Do not retry with a new execution key; inspect the vault before proceeding."
                    )
                    VaultCreateResult.Unsupported -> AssistantToolExecutionOutcome.DurableExecutionUnsupported
                }
            }
        }
    )

    private fun stableId(identity: AssistantToolExecutionIdentity): String = UUID.nameUUIDFromBytes(
        ("irminsul-assistant-operation:" + identity.idempotencyKey).toByteArray(Charsets.UTF_8)
    ).toString()

    private enum class CreateVerification { VERIFIED, CONFLICT, UNKNOWN }

    /**
     * A successful repository call is not itself proof of a committed canonical record.
     * Always read back the stable ID and compare the full operation identity. Any read
     * failure or missing postcondition after a write remains uncertain, never success.
     */
    private suspend fun <T> createIdempotently(
        load: suspend () -> T?, create: suspend () -> Unit, matches: (T) -> Boolean
    ): CreateVerification {
        val existing = try {
            load()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return CreateVerification.UNKNOWN
        }
        if (existing != null) return if (matches(existing)) {
            CreateVerification.VERIFIED
        } else {
            CreateVerification.CONFLICT
        }

        try {
            create()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The write may have committed before the repository/provider failed.
            // The canonical read below is the only acceptable way to resolve it.
        }

        val committed = try {
            load()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return CreateVerification.UNKNOWN
        } ?: return CreateVerification.UNKNOWN

        return if (matches(committed)) CreateVerification.VERIFIED else CreateVerification.CONFLICT
    }

    private abstract class BaseHandler : AssistantAsyncToolHandler {
        override fun validateCurrentState(arguments: StructuredData.ObjectValue): AssistantToolStateValidation =
            AssistantToolStateValidation.Valid
    }

    private fun registration(
        id: String,
        description: String,
        parameters: List<AssistantToolParameter>,
        handler: AssistantAsyncToolHandler
    ) = AssistantToolRegistration(
        AssistantToolDefinition(id, description, parameters, AssistantToolRisk.PERSISTENT),
        handler
    )

    private fun stringParameter(
        name: String,
        allowed: Set<String> = emptySet(),
        required: Boolean = true,
        maxLength: Int = 2_000
    ) = AssistantToolParameter(
        name = name,
        type = AssistantToolValueType.STRING,
        required = required,
        allowedValues = allowed,
        maxLength = maxLength
    )

    private fun numberParameter(name: String, integer: Boolean, minimum: String? = null) =
        AssistantToolParameter(
            name = name,
            type = if (integer) AssistantToolValueType.INTEGER else AssistantToolValueType.NUMBER,
            minimum = minimum
        )

    private fun string(arguments: StructuredData.ObjectValue, name: String) =
        (arguments.fields[name] as StructuredData.StringValue).value

    private fun optionalString(arguments: StructuredData.ObjectValue, name: String) =
        (arguments.fields[name] as? StructuredData.StringValue)?.value

    private fun number(arguments: StructuredData.ObjectValue, name: String) =
        (arguments.fields[name] as StructuredData.NumberValue).value

    private fun text(value: String) = StructuredData.StringValue(value)

    private fun success(message: String, vararg fields: Pair<String, StructuredData>) =
        AssistantToolExecutionOutcome.Success(message, StructuredData.ObjectValue(fields.toMap()))

    companion object {
        private const val VAULT_MUTATION_RECONCILIATION_ADAPTER_ID = "irminsul.android-saf.vault-mutation-receipt.v1"
        private const val VAULT_MUTATION_RECONCILIATION_ADAPTER_VERSION = "saf-markdown-reconciler-v1"
        private const val MAX_CONTENT_CHARS = 12_000
        private const val MAX_SHARED_NOTE_BYTES = 32 * 1024L
    }
}
