package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantAsyncToolHandler
import com.irminsul.codex.domain.assistant.AssistantDurableAsyncToolHandler
import com.irminsul.codex.domain.assistant.AssistantToolExecutionIdentity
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
            add(projectList(it))
            add(projectCreate(it))
            add(projectTaskCreate(it))
            add(projectTaskUpdateStatus(it))
        }
        vaultRepository?.let {
            add(vaultNoteRead(it))
            add(vaultNoteCreate(it))
            add(vaultNoteUpdate(it))
            add(vaultNoteRename(it))
            add(vaultNoteDelete(it))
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
                if (!committed) return AssistantToolExecutionOutcome.Failure("The idempotency key is already associated with different memory content.")
                return success("Saved or recovered the same candidate memory operation.", "record_id" to text(id), "status" to text(MemoryStatus.CANDIDATE.name))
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
                if (!committed) return AssistantToolExecutionOutcome.Failure("The idempotency key is already associated with different graph content.")
                return success("Created or recovered the same proposed graph entity.", "entity_id" to text(id), "provenance" to text(KnowledgeSourceType.AI_INFERENCE.name))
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
                if (!committed) return AssistantToolExecutionOutcome.Failure("The idempotency key is already associated with different project content.")
                return success("Created or recovered the same project operation.", "project_id" to text(id), "name" to text(name))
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
                if (!committed) return AssistantToolExecutionOutcome.Failure("The idempotency key is already associated with different task content.")
                return success("Created or recovered the same task operation.", "task_id" to text(id), "project_id" to text(projectId))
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
                val now = maxOf(clock.millis(), task.updatedAtEpochMillis + 1)
                val updated = task.copy(status = status,
                    completedAtEpochMillis = if (status == ProjectTaskStatus.COMPLETED) now else null,
                    updatedAtEpochMillis = now)
                val applied = try {
                    repository.updateTaskStatusIdempotently(updated, expected, identity.idempotencyKey)
                } catch (_: IllegalStateException) {
                    return AssistantToolExecutionOutcome.Failure("The task changed during the update. Refresh it before retrying.")
                }
                if (!applied) return AssistantToolExecutionOutcome.Failure("The idempotency key was already used for a different task update.")
                return success("Updated or recovered the same durable task-status operation.",
                    "task_id" to text(updated.id), "status" to text(updated.status.name))
            }
        }
    )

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
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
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
                val updated = repository.updateMarkdownIdempotently(
                    file, expectedRevision, string(arguments, "content"), identity.idempotencyKey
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
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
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
                val file = repository.createMarkdownIdempotently(
                    name = string(arguments, "name").trim(),
                    content = optionalString(arguments, "content").orEmpty(),
                    parentRelativePath = optionalString(arguments, "parent_relative_path").orEmpty().trim(),
                    idempotencyKey = identity.idempotencyKey
                ) ?: return AssistantToolExecutionOutcome.DurableExecutionUnsupported
                return success("Created the Markdown note in the selected vault.",
                    "document_id" to text(file.documentId), "relative_path" to text(file.relativePath))
            }
        }
    )

    private fun vaultNoteRename(repository: VaultRepository) = registration(
        id = "vault.note.rename",
        description = "Rename a Markdown note in the selected vault using its last-seen content revision.",
        parameters = listOf(
            stringParameter("relative_path", maxLength = 500),
            stringParameter("expected_revision", maxLength = 64),
            stringParameter("new_name", maxLength = 100)
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Rename '${string(arguments, "relative_path")}' to '${string(arguments, "new_name")}'."

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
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
                    ?: return AssistantToolExecutionOutcome.Failure("The requested note no longer exists.")
                val renamed = repository.renameMarkdownIdempotently(
                    file, string(arguments, "expected_revision"), string(arguments, "new_name"),
                    identity.idempotencyKey
                ) ?: return AssistantToolExecutionOutcome.DurableExecutionUnsupported
                return success("Renamed or reconciled the same Markdown note operation.",
                    "document_id" to text(renamed.documentId), "relative_path" to text(renamed.relativePath))
            }
        }
    )

    private fun vaultNoteDelete(repository: VaultRepository) = registration(
        id = "vault.note.delete",
        description = "Delete a Markdown note from the selected vault after verifying its last-seen content revision.",
        parameters = listOf(
            stringParameter("relative_path", maxLength = 500),
            stringParameter("expected_revision", maxLength = 64)
        ),
        handler = object : BaseHandler(), AssistantDurableAsyncToolHandler {
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                "Delete '${string(arguments, "relative_path")}' from the selected vault. This cannot be undone by Irminsul."

            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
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
                    ?: return AssistantToolExecutionOutcome.Failure("The requested note no longer exists.")
                val deleted = repository.deleteMarkdownIdempotently(
                    file, string(arguments, "expected_revision"), identity.idempotencyKey
                ) ?: return AssistantToolExecutionOutcome.DurableExecutionUnsupported
                return if (deleted) success("Deleted the Markdown note.", "relative_path" to text(path))
                else AssistantToolExecutionOutcome.Failure("The provider did not verify the delete operation.")
            }
        }
    )

    private fun stableId(identity: AssistantToolExecutionIdentity): String = UUID.nameUUIDFromBytes(
        ("irminsul-assistant-operation:" + identity.idempotencyKey).toByteArray(Charsets.UTF_8)
    ).toString()

    private suspend fun <T> createIdempotently(
        load: suspend () -> T?, create: suspend () -> Unit, matches: (T) -> Boolean
    ): Boolean {
        val existing = load()
        if (existing != null) return matches(existing)
        return try { create(); true } catch (error: Exception) {
            val committed = load() ?: throw error
            matches(committed)
        }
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
        private const val MAX_CONTENT_CHARS = 12_000
        private const val MAX_SHARED_NOTE_BYTES = 32 * 1024L
    }
}
