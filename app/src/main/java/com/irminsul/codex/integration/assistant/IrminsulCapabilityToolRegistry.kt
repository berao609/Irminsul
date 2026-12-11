package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantAsyncToolHandler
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
import com.irminsul.codex.domain.vault.VaultRepository
import java.time.Clock
import java.util.UUID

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
    private val clock: Clock = Clock.systemUTC()
) {
    fun registrations(): List<AssistantToolRegistration> = buildList {
        add(memoryCapture())
        knowledgeGraphRepository?.let { add(knowledgeEntityPropose(it)) }
        projectRepository?.let {
            add(projectCreate(it))
            add(projectTaskCreate(it))
            add(projectTaskUpdateStatus(it))
        }
        vaultRepository?.let { add(vaultNoteCreate(it)) }
    }

    private fun memoryCapture() = registration(
        id = "memory.capture",
        description = "Save a proposed memory to the encrypted local memory store. The record is marked CANDIDATE with AI_INFERENCE provenance and is not treated as a user-confirmed fact.",
        parameters = listOf(
            stringParameter("category", MemoryCategory.entries.map { it.name }.toSet()),
            stringParameter("content", maxLength = MAX_CONTENT_CHARS)
        ),
        handler = object : BaseHandler() {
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
        handler = object : BaseHandler() {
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
        }
    )

    private fun projectCreate(repository: ProjectRepository) = registration(
        id = "project.create",
        description = "Create a project in the local Irminsul project workspace.",
        parameters = listOf(
            stringParameter("name", maxLength = 120),
            stringParameter("description", required = false, maxLength = 2_000)
        ),
        handler = object : BaseHandler() {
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
        handler = object : BaseHandler() {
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
        handler = object : BaseHandler() {
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Change task ${string(arguments, "task_id")} to ${string(arguments, "status")}."

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                val id = string(arguments, "task_id")
                val task = repository.getTask(id)
                    ?: return AssistantToolExecutionOutcome.Failure("The target task no longer exists.")
                val expected = number(arguments, "expected_updated_at_epoch_ms").toLong()
                if (task.updatedAtEpochMillis != expected) {
                    return AssistantToolExecutionOutcome.Failure("The task changed since it was read. Refresh it before retrying.")
                }
                val status = ProjectTaskStatus.valueOf(string(arguments, "status"))
                val now = maxOf(clock.millis(), task.updatedAtEpochMillis + 1)
                val updated = task.copy(
                    status = status,
                    completedAtEpochMillis = if (status == ProjectTaskStatus.COMPLETED) now else null,
                    updatedAtEpochMillis = now
                )
                repository.updateTask(updated)
                return success("Updated the task status.",
                    "task_id" to text(updated.id), "status" to text(updated.status.name))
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
        handler = object : BaseHandler() {
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Create Markdown note '${string(arguments, "name")}'" +
                    (optionalString(arguments, "parent_relative_path")?.takeIf(String::isNotBlank)?.let { " in $it" } ?: "") +
                    ". Full content to write:\n${optionalString(arguments, "content").orEmpty()}"

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                val vault = repository.currentVault()
                    ?: return AssistantToolExecutionOutcome.Failure("No vault is selected.")
                if (!vault.isAvailable || !vault.isWritable) {
                    return AssistantToolExecutionOutcome.Failure("The selected vault is unavailable or read-only.")
                }
                val file = repository.createMarkdown(
                    name = string(arguments, "name").trim(),
                    content = optionalString(arguments, "content").orEmpty(),
                    parentRelativePath = optionalString(arguments, "parent_relative_path").orEmpty().trim()
                )
                return success("Created the Markdown note in the selected vault.",
                    "document_id" to text(file.documentId), "relative_path" to text(file.relativePath))
            }
        }
    )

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
        private const val MAX_CONTENT_CHARS = 12_000
    }
}
