package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeSourceFamily
import com.irminsul.codex.domain.knowledge.KnowledgeSourceReference
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryStatus
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.project.Project
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.project.ProjectStatus
import com.irminsul.codex.domain.project.ProjectTask
import com.irminsul.codex.domain.project.ProjectTaskStatus
import com.irminsul.codex.domain.retrieval.RetrievalEvidence
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.retrieval.RetrievalMethod
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.vault.VaultReadLimitException
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import java.time.Instant

/**
 * One graph link plus the trust state of the complete path used to reach it.
 */
data class GraphReferenceCandidate(
    val reference: KnowledgeSourceReference,
    val linkedEntityId: String,
    val linkState: RetrievalEvidenceState
)

/**
 * Resolves graph locators against their canonical repositories.
 */
class KnowledgeGraphReferenceResolver(
    private val memoryRepository: MemoryRepository,
    private val knowledgeRepository: KnowledgeGraphRepository,
    private val projectRepository: ProjectRepository,
    private val documentRepository: DocumentRepository,
    private val conversationRepository: AssistantConversationRepository,
    private val vaultRepository: VaultRepository
) {
    suspend fun resolve(
        references: List<GraphReferenceCandidate>,
        query: RetrievalQuery
    ): List<RetrievalEvidence> {
        val resolved = mutableListOf<RetrievalEvidence>()
        references.asSequence()
            .filter { it.reference.source.toRetrievalSource() in query.allowedSources }
            .filter { query.includeUnverified || it.linkState in TRUSTED_LINK_STATES }
            .groupBy { listOf(it.reference.source, it.reference.recordId, it.reference.revision, it.reference.sourceScopeId) }
            .values
            .mapNotNull { candidates ->
                candidates.maxByOrNull { it.linkState.trustPriority() }
            }
            .take(MAX_REFERENCES_PER_QUERY)
            .forEach { candidate ->
                try {
                    resolveOne(candidate.reference, query)?.let { target ->
                        resolved += target.copy(
                            state = target.state.restrictBy(candidate.linkState),
                            provenance = "${target.provenance}; linked from knowledge entity ${candidate.linkedEntityId}; graph link ${candidate.linkState.name}",
                            graphLinked = true
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (integrityFailure: SecurityException) {
                    // Do not turn authenticated-payload or metadata integrity failures into misses.
                    throw integrityFailure
                } catch (_: Exception) {
                    // A single unavailable or deleted source record must not suppress other evidence.
                }
            }
        return resolved.distinctBy { it.id }
    }

    private suspend fun resolveOne(
        reference: KnowledgeSourceReference,
        query: RetrievalQuery
    ): RetrievalEvidence? = when (reference.source) {
        KnowledgeSourceFamily.MEMORY -> memoryRepository.get(reference.recordId)
            ?.takeIf { reference.matches(it.revisions.last().revision.toString()) }
            ?.toEvidence()
        KnowledgeSourceFamily.KNOWLEDGE_GRAPH -> knowledgeRepository.getEntity(reference.recordId)
            ?.takeIf { reference.matches(it.revisionToken()) }
            ?.toEvidence()
        KnowledgeSourceFamily.PROJECTS -> resolveProject(reference)
        KnowledgeSourceFamily.DOCUMENTS -> documentRepository.get(reference.recordId)
            ?.takeIf { reference.matches(it.revisionToken()) }
            ?.toEvidence(query)
        KnowledgeSourceFamily.CONVERSATIONS -> resolveConversation(reference)
        KnowledgeSourceFamily.VAULT -> resolveVault(reference, query)
    }

    private suspend fun resolveProject(
        reference: KnowledgeSourceReference
    ): RetrievalEvidence? {
        val project = projectRepository.getProject(reference.recordId)
        val task = projectRepository.getTask(reference.recordId)
        // Project and task IDs occupy separate tables. Refuse ambiguous identities.
        if (project != null && task != null) return null
        return when {
            project != null && reference.matches(project.revisionToken()) ->
                project.toEvidence()
            task != null && reference.matches(task.revisionToken()) -> {
                val parent = projectRepository.getProject(task.projectId) ?: return null
                task.toEvidence(parent)
            }
            else -> null
        }
    }

    private suspend fun resolveConversation(
        reference: KnowledgeSourceReference
    ): RetrievalEvidence? {
        // The repository performs an exact ID lookup and decrypts only this record.
        val candidate = conversationRepository.findMessage(reference.recordId) ?: return null
        if (!reference.matches(candidate.message.revisionToken())) return null
        val message = candidate.message
        val userMessage = message.role == StoredAssistantMessageRole.USER
        return RetrievalEvidence(
            id = "conversation:${candidate.conversationId}:message:${message.id}",
            source = RetrievalSource.CONVERSATIONS,
            sourceRecordId = message.id,
            title = candidate.conversationTitle.take(MAX_TITLE_LENGTH),
            excerpt = message.text.take(MAX_EXCERPT_LENGTH),
            method = RetrievalMethod.GRAPH,
            score = GRAPH_REFERENCE_SCORE,
            state = if (userMessage) RetrievalEvidenceState.USER_CONFIRMED else RetrievalEvidenceState.INFERRED,
            capturedAt = Instant.ofEpochMilli(message.createdAtEpochMillis),
            updatedAt = Instant.ofEpochMilli(message.createdAtEpochMillis),
            provenance = "Exact linked encrypted conversation message; graph reference; ${message.role.name}",
            payload = StructuredData.ObjectValue(
                mapOf(
                    "conversation_id" to StructuredData.StringValue(candidate.conversationId),
                    "message_id" to StructuredData.StringValue(message.id),
                    "role" to StructuredData.StringValue(message.role.name),
                    "linked_by_graph" to StructuredData.BooleanValue(true)
                )
            )
        )
    }

    private suspend fun resolveVault(
        reference: KnowledgeSourceReference,
        query: RetrievalQuery
    ): RetrievalEvidence? {
        val location = vaultRepository.currentVault() ?: return null
        if (!location.isAvailable) return null
        val currentScopeId = VaultContentRevision.from(location.treeUri.toByteArray(Charsets.UTF_8))
        if (reference.sourceScopeId != currentScopeId) return null
        // Enumerate metadata only, then read exactly one matching note under a byte ceiling.
        val file = vaultRepository.listMarkdownFiles()
            .firstOrNull { it.documentId == reference.recordId } ?: return null
        val note = try {
            vaultRepository.readMarkdown(file, MAX_VAULT_NOTE_BYTES)
        } catch (_: VaultReadLimitException) {
            return null
        }
        if (!reference.matches(note.revision)) return null
        val digest = VaultContentRevision.from(file.documentId.toByteArray(Charsets.UTF_8))
        val excerpt = note.content.lineSequence()
            .filter { it.isNotBlank() }
            .maxByOrNull { RetrievalTextScore.score(it, query.text) }
            ?.take(MAX_EXCERPT_LENGTH) ?: file.displayName
        return RetrievalEvidence(
            id = "vault:$digest",
            source = RetrievalSource.VAULT,
            sourceRecordId = digest,
            title = file.displayName.take(MAX_TITLE_LENGTH),
            excerpt = excerpt,
            method = RetrievalMethod.GRAPH,
            score = GRAPH_REFERENCE_SCORE,
            state = RetrievalEvidenceState.IMPORTED,
            capturedAt = file.lastModifiedMillis?.takeIf { it >= 0 }?.let(Instant::ofEpochMilli),
            updatedAt = file.lastModifiedMillis?.takeIf { it >= 0 }?.let(Instant::ofEpochMilli),
            provenance = "Exact linked Markdown vault note; ${file.relativePath}; revision ${note.revision}",
            payload = StructuredData.ObjectValue(
                mapOf(
                    "relative_path" to StructuredData.StringValue(file.relativePath),
                    "source_revision" to StructuredData.StringValue(note.revision),
                    "linked_by_graph" to StructuredData.BooleanValue(true)
                )
            )
        )
    }

    private fun MemoryRecord.toEvidence() = RetrievalEvidence(
        id = "memory:$id",
        source = RetrievalSource.MEMORY,
        sourceRecordId = id,
        title = category.name.lowercase().replace('_', ' '),
        excerpt = content.take(MAX_EXCERPT_LENGTH),
        method = RetrievalMethod.GRAPH,
        score = GRAPH_REFERENCE_SCORE,
        state = when (status) {
            MemoryStatus.ACCEPTED -> RetrievalEvidenceState.ACCEPTED
            MemoryStatus.CANDIDATE -> RetrievalEvidenceState.UNKNOWN
            MemoryStatus.DISPUTED -> RetrievalEvidenceState.DISPUTED
            MemoryStatus.SUPERSEDED -> RetrievalEvidenceState.SUPERSEDED
            MemoryStatus.ARCHIVED -> RetrievalEvidenceState.HISTORICAL
        },
        capturedAt = Instant.ofEpochMilli(provenance.capturedAtEpochMillis),
        effectiveAt = provenance.effectiveAtEpochMillis?.let(Instant::ofEpochMilli),
        updatedAt = Instant.ofEpochMilli(updatedAtEpochMillis),
        provenance = "Exact linked encrypted memory; revision ${revisions.last().revision}",
        payload = StructuredData.ObjectValue(
            mapOf(
                "memory_id" to StructuredData.StringValue(id),
                "revision" to StructuredData.NumberValue(revisions.last().revision.toString()),
                "linked_by_graph" to StructuredData.BooleanValue(true)
            )
        )
    )

    private fun KnowledgeEntity.toEvidence() = RetrievalEvidence(
        id = "knowledge:entity:$id",
        source = RetrievalSource.KNOWLEDGE_GRAPH,
        sourceRecordId = id,
        title = name.take(MAX_TITLE_LENGTH),
        excerpt = (description ?: name).take(MAX_EXCERPT_LENGTH),
        method = RetrievalMethod.GRAPH,
        score = GRAPH_REFERENCE_SCORE,
        state = provenance.sourceType.toEvidenceState(),
        capturedAt = Instant.ofEpochMilli(provenance.capturedAtEpochMillis),
        updatedAt = Instant.ofEpochMilli(updatedAtEpochMillis),
        provenance = "Exact linked encrypted knowledge entity; revision $updatedAtEpochMillis",
        payload = StructuredData.ObjectValue(
            mapOf(
                "entity_id" to StructuredData.StringValue(id),
                "entity_type" to StructuredData.StringValue(type.name),
                "linked_by_graph" to StructuredData.BooleanValue(true)
            )
        )
    )

    private fun Project.toEvidence() = RetrievalEvidence(
        id = "project:$id",
        source = RetrievalSource.PROJECTS,
        sourceRecordId = id,
        title = name.take(MAX_TITLE_LENGTH),
        excerpt = (description ?: "Project status: ${status.name.lowercase()}").take(MAX_EXCERPT_LENGTH),
        method = RetrievalMethod.GRAPH,
        score = GRAPH_REFERENCE_SCORE,
        state = if (status == ProjectStatus.COMPLETED || status == ProjectStatus.ARCHIVED)
            RetrievalEvidenceState.HISTORICAL else RetrievalEvidenceState.USER_CONFIRMED,
        capturedAt = Instant.ofEpochMilli(createdAtEpochMillis),
        effectiveAt = Instant.ofEpochMilli(createdAtEpochMillis),
        updatedAt = Instant.ofEpochMilli(updatedAtEpochMillis),
        provenance = "Exact linked encrypted project",
        payload = StructuredData.ObjectValue(
            mapOf(
                "project_id" to StructuredData.StringValue(id),
                "revision" to StructuredData.StringValue(revisionToken()),
                "linked_by_graph" to StructuredData.BooleanValue(true)
            )
        )
    )

    private fun ProjectTask.toEvidence(project: Project) = RetrievalEvidence(
        id = "project-task:$id",
        source = RetrievalSource.PROJECTS,
        sourceRecordId = id,
        title = title.take(MAX_TITLE_LENGTH),
        excerpt = (description ?: "Task in ${project.name}; status: ${status.name.lowercase()}").take(MAX_EXCERPT_LENGTH),
        method = RetrievalMethod.GRAPH,
        score = GRAPH_REFERENCE_SCORE,
        state = if (status == ProjectTaskStatus.COMPLETED || status == ProjectTaskStatus.CANCELLED)
            RetrievalEvidenceState.HISTORICAL else RetrievalEvidenceState.USER_CONFIRMED,
        capturedAt = Instant.ofEpochMilli(createdAtEpochMillis),
        effectiveAt = dueAtEpochMillis?.let(Instant::ofEpochMilli)
            ?: Instant.ofEpochMilli(createdAtEpochMillis),
        updatedAt = Instant.ofEpochMilli(updatedAtEpochMillis),
        provenance = "Exact linked encrypted project task; project ${project.id}",
        payload = StructuredData.ObjectValue(
            mapOf(
                "project_id" to StructuredData.StringValue(projectId),
                "task_id" to StructuredData.StringValue(id),
                "status" to StructuredData.StringValue(status.name),
                "priority" to StructuredData.StringValue(priority.name),
                "revision" to StructuredData.StringValue(revisionToken()),
                "linked_by_graph" to StructuredData.BooleanValue(true)
            )
        )
    )

    private fun KnowledgeEntity.revisionToken(): String {
        val fields = mutableListOf<Any?>(
            id, type.name, name, description, createdAtEpochMillis, updatedAtEpochMillis,
            provenance.sourceType.name, provenance.sourceId, provenance.capturedAtEpochMillis,
            provenance.confidence
        )
        sourceReferences.sortedWith(
            compareBy<com.irminsul.codex.domain.knowledge.KnowledgeSourceReference>(
                { it.source.name },
                { it.recordId }
            )
        ).forEach { reference ->
            fields.addAll(listOf(reference.source.name, reference.recordId, reference.revision, reference.sourceScopeId))
        }
        return sha256(canonicalFields(fields))
    }

    private fun Project.revisionToken(): String = sha256(
        canonicalFields(
            listOf(id, name, description, status.name, createdAtEpochMillis, updatedAtEpochMillis)
        )
    )

    private fun ProjectTask.revisionToken(): String = sha256(
        canonicalFields(
            listOf(
                id, projectId, parentTaskId, title, description, status.name, priority.name,
                dueAtEpochMillis, completedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis
            )
        )
    )

    private fun com.irminsul.codex.domain.assistant.StoredAssistantMessage.revisionToken(): String = sha256(
        canonicalFields(listOf(id, role.name, text, createdAtEpochMillis, state.name))
    )

    private fun DocumentRecord.revisionToken(): String {
        val fields = mutableListOf<Any?>(id, title, importedAtEpochMillis)
        passages.forEach { passage ->
            fields.addAll(listOf(passage.ordinal, passage.text))
        }
        return sha256(canonicalFields(fields))
    }

    private fun canonicalFields(fields: Iterable<Any?>): String = fields.joinToString("") { field ->
        val value = field?.toString().orEmpty()
        "${value.length}:$value;"
    }

    private fun DocumentRecord.toEvidence(query: RetrievalQuery): RetrievalEvidence {
        val passage = passages.maxByOrNull { RetrievalTextScore.score(it.text, query.text) } ?: passages.first()
        return RetrievalEvidence(
            id = "document:$id:passage:${passage.ordinal}",
            source = RetrievalSource.DOCUMENTS,
            sourceRecordId = id,
            title = title.take(MAX_TITLE_LENGTH),
            excerpt = passage.text.take(MAX_EXCERPT_LENGTH),
            method = RetrievalMethod.GRAPH,
            score = GRAPH_REFERENCE_SCORE,
            state = RetrievalEvidenceState.IMPORTED,
            capturedAt = Instant.ofEpochMilli(importedAtEpochMillis),
            updatedAt = Instant.ofEpochMilli(importedAtEpochMillis),
            provenance = "Exact linked encrypted document; passage ${passage.ordinal}; revision ${revisionToken()}",
            payload = StructuredData.ObjectValue(
                mapOf(
                    "document_id" to StructuredData.StringValue(id),
                    "passage_ordinal" to StructuredData.NumberValue(passage.ordinal.toString()),
                    "source_revision" to StructuredData.StringValue(revisionToken()),
                    "linked_by_graph" to StructuredData.BooleanValue(true)
                )
            )
        )
    }

    private fun KnowledgeSourceReference.matches(actualRevision: String): Boolean =
        revision == null || revision == actualRevision

    private fun RetrievalEvidenceState.trustPriority(): Int = when (this) {
        RetrievalEvidenceState.USER_CONFIRMED -> 6
        RetrievalEvidenceState.ACCEPTED -> 5
        RetrievalEvidenceState.IMPORTED -> 4
        RetrievalEvidenceState.HISTORICAL -> 3
        RetrievalEvidenceState.INFERRED -> 2
        RetrievalEvidenceState.UNKNOWN -> 1
        RetrievalEvidenceState.DISPUTED -> 0
        RetrievalEvidenceState.SUPERSEDED -> -1
    }

    private fun RetrievalEvidenceState.restrictBy(linkState: RetrievalEvidenceState) = when {
        this == RetrievalEvidenceState.DISPUTED || linkState == RetrievalEvidenceState.DISPUTED ->
            RetrievalEvidenceState.DISPUTED
        this == RetrievalEvidenceState.SUPERSEDED || linkState == RetrievalEvidenceState.SUPERSEDED ->
            RetrievalEvidenceState.SUPERSEDED
        this == RetrievalEvidenceState.INFERRED || linkState == RetrievalEvidenceState.INFERRED ->
            RetrievalEvidenceState.INFERRED
        this == RetrievalEvidenceState.UNKNOWN || linkState == RetrievalEvidenceState.UNKNOWN ->
            RetrievalEvidenceState.UNKNOWN
        this == RetrievalEvidenceState.HISTORICAL || linkState == RetrievalEvidenceState.HISTORICAL ->
            RetrievalEvidenceState.HISTORICAL
        linkState == RetrievalEvidenceState.IMPORTED &&
            this in setOf(RetrievalEvidenceState.USER_CONFIRMED, RetrievalEvidenceState.ACCEPTED) ->
            RetrievalEvidenceState.IMPORTED
        else -> this
    }

    private fun KnowledgeSourceFamily.toRetrievalSource() = when (this) {
        KnowledgeSourceFamily.MEMORY -> RetrievalSource.MEMORY
        KnowledgeSourceFamily.KNOWLEDGE_GRAPH -> RetrievalSource.KNOWLEDGE_GRAPH
        KnowledgeSourceFamily.PROJECTS -> RetrievalSource.PROJECTS
        KnowledgeSourceFamily.CONVERSATIONS -> RetrievalSource.CONVERSATIONS
        KnowledgeSourceFamily.DOCUMENTS -> RetrievalSource.DOCUMENTS
        KnowledgeSourceFamily.VAULT -> RetrievalSource.VAULT
    }

    private fun com.irminsul.codex.domain.knowledge.KnowledgeSourceType.toEvidenceState() = when (this) {
        com.irminsul.codex.domain.knowledge.KnowledgeSourceType.USER_CONFIRMED -> RetrievalEvidenceState.USER_CONFIRMED
        com.irminsul.codex.domain.knowledge.KnowledgeSourceType.AI_INFERENCE -> RetrievalEvidenceState.INFERRED
        com.irminsul.codex.domain.knowledge.KnowledgeSourceType.IMPORTED,
        com.irminsul.codex.domain.knowledge.KnowledgeSourceType.EXTERNAL_REFERENCE -> RetrievalEvidenceState.IMPORTED
        com.irminsul.codex.domain.knowledge.KnowledgeSourceType.DETERMINISTIC_RESULT -> RetrievalEvidenceState.ACCEPTED
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    private object RetrievalTextScore {
        fun score(content: String, query: String): Int {
            val terms = query.lowercase().split(Regex("\\W+")).filter { it.length > 1 }
            val tokens = content.lowercase().split(Regex("\\W+")).toSet()
            return terms.count { it in tokens }
        }
    }

    companion object {
        const val MAX_REFERENCES_PER_QUERY = 40
        const val MAX_VAULT_NOTE_BYTES = 256 * 1024L
        private val TRUSTED_LINK_STATES = setOf(
            RetrievalEvidenceState.USER_CONFIRMED,
            RetrievalEvidenceState.ACCEPTED,
            RetrievalEvidenceState.IMPORTED,
            RetrievalEvidenceState.HISTORICAL
        )
        private const val GRAPH_REFERENCE_SCORE = 0.8f
        private const val MAX_TITLE_LENGTH = 160
        private const val MAX_EXCERPT_LENGTH = 1_200
    }
}
