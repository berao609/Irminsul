package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryStatus
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.retrieval.RetrievalEvidence
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.retrieval.RetrievalMethod
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.retrieval.SemanticIndexDocument
import com.irminsul.codex.domain.retrieval.SemanticIndexingService
import com.irminsul.codex.domain.vault.VaultRepository
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant

/** Canonical repository boundary used to build and validate derived semantic records. */
interface CanonicalSemanticIndexSource {
    val source: RetrievalSource
    suspend fun snapshot(): List<SemanticIndexDocument>
    suspend fun currentRevision(sourceRecordId: String): String?

    /** Validates several hits with one source-level scan when the adapter supports it. */
    suspend fun currentRevisions(sourceRecordIds: Set<String>): Map<String, String> =
        currentRecordRevisions(sourceRecordIds)

    private suspend fun currentRecordRevisions(sourceRecordIds: Set<String>): Map<String, String> =
        sourceRecordIds.mapNotNull { id -> currentRevision(id)?.let { id to it } }.toMap()
}

class MemorySemanticIndexSource(
    private val repository: MemoryRepository
) : CanonicalSemanticIndexSource {
    override val source = RetrievalSource.MEMORY

    override suspend fun snapshot(): List<SemanticIndexDocument> =
        repository.exportAllPaged(MemoryRepository.MAX_PAGE_SIZE).map { record ->
            val revision = memoryRevision(record)
            semanticDocument(
                id = "memory:${record.id}",
                sourceRecordId = record.id,
                source = source,
                title = record.category.name,
                text = record.content,
                revision = revision,
                capturedAt = record.provenance.capturedAtEpochMillis,
                updatedAt = record.updatedAtEpochMillis,
                state = when (record.status) {
                    MemoryStatus.ACCEPTED -> RetrievalEvidenceState.ACCEPTED
                    MemoryStatus.DISPUTED -> RetrievalEvidenceState.DISPUTED
                    MemoryStatus.SUPERSEDED, MemoryStatus.ARCHIVED -> RetrievalEvidenceState.SUPERSEDED
                    MemoryStatus.CANDIDATE -> RetrievalEvidenceState.UNKNOWN
                },
                provenance = record.provenance.sourceType.name
            )
        }

    override suspend fun currentRevision(sourceRecordId: String): String? =
        repository.get(sourceRecordId)?.let(::memoryRevision)

    private fun memoryRevision(record: MemoryRecord) =
        "${record.updatedAtEpochMillis}:${record.revisions.last().revision}:${record.status.name}"
}

class KnowledgeGraphSemanticIndexSource(
    private val repository: KnowledgeGraphRepository
) : CanonicalSemanticIndexSource {
    override val source = RetrievalSource.KNOWLEDGE_GRAPH

    override suspend fun snapshot(): List<SemanticIndexDocument> {
        val (entities, relationships) =
            repository.allForSemanticIndex(KnowledgeGraphRepository.MAX_PAGE_SIZE)
        val byId = entities.associateBy { it.id }
        val entityDocuments = entities.map { entity ->
            semanticDocument(
                id = "knowledge:entity:${entity.id}",
                sourceRecordId = "entity:${entity.id}",
                source = source,
                title = entity.name,
                text = listOfNotNull(entity.name, entity.description, entity.type.name).joinToString("\n"),
                revision = entityRevision(entity),
                capturedAt = entity.provenance.capturedAtEpochMillis,
                updatedAt = entity.updatedAtEpochMillis,
                graphLinked = true,
                state = when (entity.provenance.sourceType.name) {
                    "USER_CONFIRMED" -> RetrievalEvidenceState.USER_CONFIRMED
                    "IMPORTED", "EXTERNAL_REFERENCE" -> RetrievalEvidenceState.IMPORTED
                    "DETERMINISTIC_RESULT" -> RetrievalEvidenceState.ACCEPTED
                    "AI_INFERENCE" -> RetrievalEvidenceState.INFERRED
                    else -> RetrievalEvidenceState.UNKNOWN
                },
                provenance = entity.provenance.sourceType.name
            )
        }
        val relationshipDocuments = relationships.map { relationship ->
                val from = checkNotNull(byId[relationship.fromEntityId]) {
                    "Knowledge relationship references a missing source entity in the consistent snapshot."
                }
                val to = checkNotNull(byId[relationship.toEntityId]) {
                    "Knowledge relationship references a missing target entity in the consistent snapshot."
                }
                semanticDocument(
                    id = "knowledge:relationship:${relationship.id}",
                    sourceRecordId = "relationship:${relationship.id}",
                    source = source,
                    title = "${from.name} ${relationship.type.name.lowercase().replace('_', ' ')} ${to.name}",
                    text = "${from.name}\n${relationship.type.name}\n${to.name}",
                    revision = relationshipRevision(relationship),
                    capturedAt = relationship.provenance.capturedAtEpochMillis,
                    updatedAt = relationship.recordedAtEpochMillis,
                    effectiveAt = relationship.validFromEpochMillis,
                    validUntil = relationship.validUntilEpochMillis,
                    hasValidityInterval = true,
                    graphLinked = true,
                    state = when {
                        relationship.status.name == "DISPUTED" -> RetrievalEvidenceState.DISPUTED
                        relationship.status.name == "SUPERSEDED" || relationship.status.name == "ARCHIVED" ->
                            RetrievalEvidenceState.SUPERSEDED
                        relationship.provenance.sourceType.name == "AI_INFERENCE" ->
                            RetrievalEvidenceState.INFERRED
                        relationship.provenance.sourceType.name == "USER_CONFIRMED" ->
                            RetrievalEvidenceState.USER_CONFIRMED
                        relationship.provenance.sourceType.name == "IMPORTED" ||
                            relationship.provenance.sourceType.name == "EXTERNAL_REFERENCE" ->
                            RetrievalEvidenceState.IMPORTED
                        else -> RetrievalEvidenceState.ACCEPTED
                    },
                    provenance = relationship.provenance.sourceType.name
                )
            }
        check(entityDocuments.size + relationshipDocuments.size <= MAX_SOURCE_RECORDS) {
            "Knowledge graph semantic scan reached its record limit; prior index must be retained."
        }
        return entityDocuments + relationshipDocuments
    }

    override suspend fun currentRevision(sourceRecordId: String): String? = when {
        sourceRecordId.startsWith("entity:") ->
            repository.getEntity(sourceRecordId.removePrefix("entity:"))?.let(::entityRevision)
        sourceRecordId.startsWith("relationship:") ->
            repository.getRelationship(sourceRecordId.removePrefix("relationship:"))?.let(::relationshipRevision)
        else -> null
    }

    private fun entityRevision(value: com.irminsul.codex.domain.knowledge.KnowledgeEntity) =
        digest("${value.id}\n${value.type}\n${value.name}\n${value.description}\n${value.updatedAtEpochMillis}\n${value.provenance}")

    private fun relationshipRevision(value: KnowledgeRelationship) =
        digest("${value.id}\n${value.fromEntityId}\n${value.toEntityId}\n${value.type}\n${value.status}\n${value.recordedAtEpochMillis}\n${value.validFromEpochMillis}\n${value.validUntilEpochMillis}\n${value.provenance}")
}

class ProjectSemanticIndexSource(
    private val repository: ProjectRepository
) : CanonicalSemanticIndexSource {
    override val source = RetrievalSource.PROJECTS

    override suspend fun snapshot(): List<SemanticIndexDocument> {
        val (projects, tasks) = repository.allForSemanticIndex(ProjectRepository.MAX_PAGE_SIZE)
        val documents = mutableListOf<SemanticIndexDocument>()
        val projectById = projects.associateBy { it.id }
        projects.forEach { project ->
            documents += semanticDocument(
                id = "project:${project.id}",
                sourceRecordId = "project:${project.id}",
                source = source,
                title = project.name,
                text = listOfNotNull(project.name, project.description, project.status.name).joinToString("\n"),
                revision = projectRevision(project),
                capturedAt = project.createdAtEpochMillis,
                updatedAt = project.updatedAtEpochMillis,
                state = if (project.status.name == "ARCHIVED") RetrievalEvidenceState.HISTORICAL else RetrievalEvidenceState.ACCEPTED,
                provenance = "LOCAL_PROJECT"
            )
        }
        tasks.forEach { task ->
            check(projectById.containsKey(task.projectId)) {
                "Project task references a project missing from the consistent semantic snapshot."
            }
            documents += semanticDocument(
                id = "project-task:${task.id}",
                sourceRecordId = "task:${task.id}",
                source = source,
                title = task.title,
                text = listOfNotNull(task.title, task.description, task.status.name, task.priority.name).joinToString("\n"),
                revision = taskRevision(task),
                capturedAt = task.createdAtEpochMillis,
                updatedAt = task.updatedAtEpochMillis,
                state = if (task.status.name == "CANCELLED") RetrievalEvidenceState.HISTORICAL else RetrievalEvidenceState.ACCEPTED,
                provenance = "LOCAL_PROJECT_TASK"
            )
        }
        check(documents.size <= MAX_SOURCE_RECORDS) {
            "Project semantic scan reached its record limit; prior index must be retained."
        }
        return documents
    }

    private fun projectRevision(value: com.irminsul.codex.domain.project.Project) =
        digest("${value.id}\n${value.name}\n${value.description}\n${value.status}\n${value.updatedAtEpochMillis}")

    private fun taskRevision(value: com.irminsul.codex.domain.project.ProjectTask) =
        digest("${value.id}\n${value.projectId}\n${value.title}\n${value.description}\n${value.status}\n${value.priority}\n${value.dueAtEpochMillis}\n${value.updatedAtEpochMillis}")

    override suspend fun currentRevision(sourceRecordId: String): String? = when {
        sourceRecordId.startsWith("project:") ->
            repository.getProject(sourceRecordId.removePrefix("project:"))?.let(::projectRevision)
        sourceRecordId.startsWith("task:") ->
            repository.getTask(sourceRecordId.removePrefix("task:"))?.let(::taskRevision)
        else -> null
    }
}

class DocumentSemanticIndexSource(
    private val repository: DocumentRepository
) : CanonicalSemanticIndexSource {
    override val source = RetrievalSource.DOCUMENTS

    override suspend fun snapshot(): List<SemanticIndexDocument> {
        val documents = repository.allForSemanticIndex(DocumentRepository.MAX_PAGE_SIZE)
        val passageCount = documents.sumOf { it.passages.size }
        check(passageCount <= MAX_SOURCE_RECORDS) {
            "Document semantic scan reached its record limit; prior index must be retained."
        }
        return documents.flatMap { document ->
            val revision = digest(
                document.title + "\n" + document.mediaType + "\n" +
                    document.passages.joinToString("\n") { it.text }
            )
            document.passages.map { passage ->
                semanticDocument(
                    id = "document:${document.id}:${passage.ordinal}",
                    sourceRecordId = document.id,
                    source = source,
                    title = document.title,
                    text = passage.text,
                    revision = revision,
                    capturedAt = document.importedAtEpochMillis,
                    updatedAt = document.importedAtEpochMillis,
                    state = RetrievalEvidenceState.IMPORTED,
                    provenance = document.mediaType
                )
            }
        }
    }

    override suspend fun currentRevision(sourceRecordId: String): String? =
        repository.get(sourceRecordId)?.let { document ->
            digest(document.title + "\n" + document.mediaType + "\n" +
                document.passages.joinToString("\n") { it.text })
        }
}

class ConversationSemanticIndexSource(
    private val repository: AssistantConversationRepository
) : CanonicalSemanticIndexSource {
    override val source = RetrievalSource.CONVERSATIONS

    override suspend fun snapshot(): List<SemanticIndexDocument> {
        val messages = repository.allMessagesForSemanticIndex(
            AssistantConversationRepository.MAX_SEMANTIC_INDEX_PAGE_SIZE
        )
        check(messages.size <= MAX_SOURCE_RECORDS) {
            "Conversation semantic scan reached its record limit; prior index must be retained."
        }
        return messages.map { item ->
            val message = item.message
            semanticDocument(
                id = "conversation:${item.conversationId}:${message.id}",
                sourceRecordId = message.id,
                source = source,
                title = item.conversationTitle,
                text = message.text.take(SemanticIndexDocument.MAX_DOCUMENT_TEXT_LENGTH),
                revision = conversationRevision(item.conversationId, item.conversationTitle, message),
                capturedAt = message.createdAtEpochMillis,
                updatedAt = message.createdAtEpochMillis,
                state = when (message.role) {
                    StoredAssistantMessageRole.USER -> RetrievalEvidenceState.USER_CONFIRMED
                    StoredAssistantMessageRole.ASSISTANT -> RetrievalEvidenceState.UNKNOWN
                    StoredAssistantMessageRole.TOOL_ACTIVITY -> RetrievalEvidenceState.UNKNOWN
                },
                provenance = "CONVERSATION_${message.role.name}"
            )
        }
    }

    override suspend fun currentRevision(sourceRecordId: String): String? =
        repository.findMessage(sourceRecordId)?.let { item ->
            conversationRevision(item.conversationId, item.conversationTitle, item.message)
        }

    private fun conversationRevision(
        conversationId: String,
        title: String,
        message: com.irminsul.codex.domain.assistant.StoredAssistantMessage
    ) = digest("$conversationId\n$title\n${message.role}\n${message.state}\n${message.createdAtEpochMillis}\n${message.text}")
}

class VaultSemanticIndexSource(
    private val repository: VaultRepository
) : CanonicalSemanticIndexSource {
    override val source = RetrievalSource.VAULT

    override suspend fun snapshot(): List<SemanticIndexDocument> {
        val vault = repository.currentVault() ?: return emptyList()
        check(vault.isAvailable) { "The selected vault provider is temporarily unavailable." }
        val scope = digest(vault.treeUri)
        val result = mutableListOf<SemanticIndexDocument>()
        val files = repository.listMarkdownFiles()
        check(files.size <= MAX_VAULT_FILES) {
            "Vault scan exceeded its file limit; prior index must be retained."
        }
        files.forEach { file ->
            val note = try {
                repository.readMarkdown(file, MAX_VAULT_NOTE_BYTES.toLong())
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                throw IllegalStateException("Vault note scan incomplete; prior index must be retained.", failure)
            }
            val chunks = note.content.chunked(SemanticIndexDocument.MAX_DOCUMENT_TEXT_LENGTH)
                .filter(String::isNotBlank)
            chunks.forEachIndexed { index, chunk ->
                result += semanticDocument(
                    id = "vault:$scope:${file.documentId}:$index",
                    sourceRecordId = "$scope:${file.documentId}",
                    source = source,
                    title = file.displayName,
                    text = chunk,
                    revision = vaultSemanticRevision(file, note.revision),
                    capturedAt = file.lastModifiedMillis ?: 0L,
                    updatedAt = file.lastModifiedMillis ?: 0L,
                    state = RetrievalEvidenceState.IMPORTED,
                    provenance = "USER_SELECTED_VAULT"
                )
            }
        }
        check(result.size <= MAX_SOURCE_RECORDS) {
            "Vault semantic scan reached its record limit; prior index must be retained."
        }
        return result
    }

    override suspend fun currentRevision(sourceRecordId: String): String? =
        currentRevisions(setOf(sourceRecordId))[sourceRecordId]

    override suspend fun currentRevisions(sourceRecordIds: Set<String>): Map<String, String> {
        if (sourceRecordIds.isEmpty()) return emptyMap()
        val scope = sourceRecordIds.first().substringBefore(':')
        if (scope.length != 64 || sourceRecordIds.any { it.substringBefore(':') != scope }) {
            return emptyMap()
        }
        val documentIds = sourceRecordIds.mapNotNull { id ->
            id.substringAfter(':', "").takeIf(String::isNotBlank)
        }.toSet()
        if (documentIds.size != sourceRecordIds.size) return emptyMap()
        val vault = repository.currentVault()?.takeIf { it.isAvailable } ?: return emptyMap()
        if (digest(vault.treeUri) != scope) return emptyMap()

        // One provider traversal per retrieval request, rather than one traversal
        // for every semantic hit from the same selected vault.
        val filesById = repository.listMarkdownFiles()
            .asSequence()
            .filter { it.documentId in documentIds }
            .associateBy { it.documentId }
        val revisions = mutableMapOf<String, String>()
        filesById.forEach { (documentId, file) ->
            try {
                revisions["$scope:$documentId"] = vaultSemanticRevision(
                    file,
                    repository.readMarkdown(file, MAX_VAULT_NOTE_BYTES.toLong()).revision
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A missing/unreadable note is never accepted as a fresh semantic hit.
            }
        }
        return revisions
    }
}

internal fun vaultSemanticRevision(file: com.irminsul.codex.domain.vault.VaultFile, noteRevision: String): String =
    digest(noteRevision + "\n" + file.displayName)

private fun semanticDocument(
    id: String,
    sourceRecordId: String,
    source: RetrievalSource,
    title: String,
    text: String,
    revision: String,
    capturedAt: Long,
    updatedAt: Long,
    state: RetrievalEvidenceState,
    provenance: String,
    effectiveAt: Long? = null,
    validUntil: Long? = null,
    hasValidityInterval: Boolean = false,
    graphLinked: Boolean = false
): SemanticIndexDocument {
    val boundedTitle = title.take(240).ifBlank { source.name }
    val boundedText = text.take(SemanticIndexDocument.MAX_DOCUMENT_TEXT_LENGTH).ifBlank { boundedTitle }
    return SemanticIndexDocument(
        evidence = RetrievalEvidence(
            id = id,
            source = source,
            sourceRecordId = sourceRecordId,
            title = boundedTitle,
            excerpt = boundedText.take(1_200),
            method = RetrievalMethod.SEMANTIC,
            score = 0f,
            state = state,
            capturedAt = capturedAt.takeIf { it > 0 }?.let(Instant::ofEpochMilli),
            effectiveAt = effectiveAt?.let(Instant::ofEpochMilli),
            validUntil = validUntil?.let(Instant::ofEpochMilli),
            hasValidityInterval = hasValidityInterval,
            updatedAt = updatedAt.takeIf { it > 0 }?.let(Instant::ofEpochMilli),
            provenance = provenance.take(240).ifBlank { "LOCAL_SOURCE" },
            graphLinked = graphLinked
        ),
        sourceRevision = revision,
        text = "$boundedTitle\n$boundedText".take(SemanticIndexDocument.MAX_DOCUMENT_TEXT_LENGTH)
    )
}

private fun digest(value: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

private const val MAX_SOURCE_RECORDS = SemanticIndexingService.MAX_DOCUMENTS_PER_REBUILD
private const val MAX_VAULT_FILES = 500
private const val MAX_VAULT_NOTE_BYTES = 64 * 1024
