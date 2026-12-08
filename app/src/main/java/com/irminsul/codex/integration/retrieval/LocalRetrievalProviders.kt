package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipStatus
import com.irminsul.codex.domain.knowledge.KnowledgeSourceType
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemorySourceType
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
import com.irminsul.codex.domain.retrieval.RetrievalProvider
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import java.time.Instant
import java.util.Locale

/**
 * Read-only adapters over the existing encrypted repositories.
 *
 * These adapters deliberately use bounded repository APIs. They do not create a
 * second source of truth, persist plaintext indexes, or widen a request's scope.
 */
class MemoryRetrievalProvider(
    private val repository: MemoryRepository
) : RetrievalProvider {
    override val source = RetrievalSource.MEMORY

    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> =
        repository.search(query.text.take(RetrievalQuery.MAX_QUERY_LENGTH), query.limit)
            .map(::toEvidence)

    private fun toEvidence(record: MemoryRecord) = RetrievalEvidence(
        id = "memory:${record.id}",
        source = source,
        sourceRecordId = record.id,
        title = record.category.name.lowercase().replace('_', ' '),
        excerpt = record.content.take(MAX_EXCERPT_LENGTH),
        method = RetrievalMethod.LEXICAL,
        score = 0.85f,
        state = record.status.toEvidenceState(),
        capturedAt = record.provenance.capturedAtEpochMillis.toInstantOrNull(),
        effectiveAt = record.provenance.effectiveAtEpochMillis.toInstantOrNull(),
        updatedAt = record.updatedAtEpochMillis.toInstantOrNull(),
        provenance = "Encrypted local memory; ${record.provenance.sourceType.name}"
    )

    private fun MemoryStatus.toEvidenceState() = when (this) {
        MemoryStatus.ACCEPTED -> RetrievalEvidenceState.ACCEPTED
        MemoryStatus.CANDIDATE -> RetrievalEvidenceState.UNKNOWN
        MemoryStatus.DISPUTED -> RetrievalEvidenceState.DISPUTED
        MemoryStatus.SUPERSEDED -> RetrievalEvidenceState.SUPERSEDED
        MemoryStatus.ARCHIVED -> RetrievalEvidenceState.HISTORICAL
    }
}

class KnowledgeGraphRetrievalProvider(
    private val repository: KnowledgeGraphRepository
) : RetrievalProvider {
    override val source = RetrievalSource.KNOWLEDGE_GRAPH

    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> {
        val terms = query.terms()
        if (terms.isEmpty()) return emptyList()

        val entities = repository.recentEntities(KNOWLEDGE_SCAN_LIMIT)
        val matches = entities.filter { entity ->
            val searchable = "${entity.name} ${entity.description.orEmpty()}".lowercase(Locale.ROOT)
            terms.any(searchable::contains)
        }.sortedByDescending { entity ->
            relevance("${entity.name} ${entity.description.orEmpty()}", terms)
        }.take(query.limit)

        val selectedIds = matches.mapTo(linkedSetOf()) { it.id }
        val relationships = if (selectedIds.isEmpty()) emptyList() else {
            repository.recentRelationships(KNOWLEDGE_SCAN_LIMIT)
                .filter { it.fromEntityId in selectedIds || it.toEntityId in selectedIds }
                .take(query.limit)
        }
        val names = entities.associate { it.id to it.name }
        return buildList {
            matches.forEach { entity -> add(entity.toEvidence(terms)) }
            relationships.forEach { edge ->
                add(edge.toEvidence(names[edge.fromEntityId], names[edge.toEntityId], terms))
            }
        }.take(query.limit)
    }

    private fun KnowledgeEntity.toEvidence(terms: List<String>) = RetrievalEvidence(
        id = "knowledge:entity:$id",
        source = source,
        sourceRecordId = id,
        title = name.take(MAX_TITLE_LENGTH),
        excerpt = (description ?: name).take(MAX_EXCERPT_LENGTH),
        method = RetrievalMethod.GRAPH,
        score = relevance("$name ${description.orEmpty()}", terms),
        state = provenance.sourceType.toEvidenceState(),
        capturedAt = provenance.capturedAtEpochMillis.toInstantOrNull(),
        effectiveAt = createdAtEpochMillis.toInstantOrNull(),
        updatedAt = updatedAtEpochMillis.toInstantOrNull(),
        provenance = "Encrypted local knowledge graph; ${provenance.sourceType.name}",
        payload = StructuredData.ObjectValue(
            mapOf(
                "entity_id" to StructuredData.StringValue(id),
                "entity_type" to StructuredData.StringValue(type.name),
                "name" to StructuredData.StringValue(name.take(MAX_TITLE_LENGTH))
            )
        )
    )

    private fun KnowledgeRelationship.toEvidence(
        fromName: String?,
        toName: String?,
        terms: List<String>
    ) = RetrievalEvidence(
        id = "knowledge:relationship:$id",
        source = source,
        sourceRecordId = id,
        title = "${type.name.lowercase().replace('_', ' ')} relationship",
        excerpt = "${fromName ?: fromEntityId} ${type.name.lowercase().replace('_', ' ')} ${toName ?: toEntityId}",
        method = RetrievalMethod.GRAPH,
        score = 0.7f,
        state = when (status) {
            KnowledgeRelationshipStatus.ACTIVE -> provenance.sourceType.toEvidenceState()
            KnowledgeRelationshipStatus.DISPUTED -> RetrievalEvidenceState.DISPUTED
            KnowledgeRelationshipStatus.SUPERSEDED -> RetrievalEvidenceState.SUPERSEDED
            KnowledgeRelationshipStatus.ARCHIVED -> RetrievalEvidenceState.HISTORICAL
        },
        capturedAt = provenance.capturedAtEpochMillis.toInstantOrNull(),
        effectiveAt = validFromEpochMillis.toInstantOrNull(),
        updatedAt = recordedAtEpochMillis.toInstantOrNull(),
        provenance = "Encrypted local knowledge relationship; ${provenance.sourceType.name}",
        payload = StructuredData.ObjectValue(
            mapOf(
                "relationship_id" to StructuredData.StringValue(id),
                "from_entity_id" to StructuredData.StringValue(fromEntityId),
                "to_entity_id" to StructuredData.StringValue(toEntityId),
                "relationship_type" to StructuredData.StringValue(type.name),
                "valid_until_epoch_ms" to (validUntilEpochMillis?.let {
                    StructuredData.NumberValue(it.toString())
                } ?: StructuredData.NullValue)
            )
        )
    )

    private fun KnowledgeSourceType.toEvidenceState() = when (this) {
        KnowledgeSourceType.USER_CONFIRMED -> RetrievalEvidenceState.USER_CONFIRMED
        KnowledgeSourceType.AI_INFERENCE -> RetrievalEvidenceState.INFERRED
        KnowledgeSourceType.IMPORTED,
        KnowledgeSourceType.EXTERNAL_REFERENCE -> RetrievalEvidenceState.IMPORTED
        KnowledgeSourceType.DETERMINISTIC_RESULT -> RetrievalEvidenceState.ACCEPTED
    }
}

class ProjectRetrievalProvider(
    private val repository: ProjectRepository
) : RetrievalProvider {
    override val source = RetrievalSource.PROJECTS

    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> {
        val terms = query.terms()
        if (terms.isEmpty()) return emptyList()

        val projects = repository.recentProjects(PROJECT_SCAN_LIMIT)
        val matchedProjects = projects.filter { project ->
            terms.any("${project.name} ${project.description.orEmpty()}".lowercase(Locale.ROOT)::contains)
        }.sortedByDescending { relevance("${it.name} ${it.description.orEmpty()}", terms) }
            .take(MAX_PROJECTS_PER_QUERY)

        val projectEvidence = matchedProjects.map { it.toEvidence(terms) }
        val taskEvidence = buildList {
            matchedProjects.forEach { project ->
                repository.tasksForProject(project.id, TASK_SCAN_LIMIT)
                    .filter { task ->
                        val searchable = "${task.title} ${task.description.orEmpty()}".lowercase(Locale.ROOT)
                        terms.any(searchable::contains)
                    }
                    .forEach { task -> add(task.toEvidence(project)) }
            }
        }.sortedByDescending { evidence -> evidence.score }

        return (projectEvidence + taskEvidence).take(query.limit)
    }

    private fun Project.toEvidence(terms: List<String>) = RetrievalEvidence(
        id = "project:$id",
        source = source,
        sourceRecordId = id,
        title = name.take(MAX_TITLE_LENGTH),
        excerpt = description?.take(MAX_EXCERPT_LENGTH) ?: "Project status: ${status.name.lowercase()}",
        method = RetrievalMethod.STRUCTURED,
        score = relevance("$name ${description.orEmpty()}", terms),
        state = if (status == ProjectStatus.COMPLETED || status == ProjectStatus.ARCHIVED) {
            RetrievalEvidenceState.HISTORICAL
        } else RetrievalEvidenceState.USER_CONFIRMED,
        capturedAt = createdAtEpochMillis.toInstantOrNull(),
        effectiveAt = createdAtEpochMillis.toInstantOrNull(),
        updatedAt = updatedAtEpochMillis.toInstantOrNull(),
        provenance = "User-owned encrypted local project",
        payload = StructuredData.ObjectValue(
            mapOf(
                "project_id" to StructuredData.StringValue(id),
                "status" to StructuredData.StringValue(status.name)
            )
        )
    )

    private fun ProjectTask.toEvidence(project: Project) = RetrievalEvidence(
        id = "project-task:$id",
        source = source,
        sourceRecordId = id,
        title = title.take(MAX_TITLE_LENGTH),
        excerpt = description?.take(MAX_EXCERPT_LENGTH)
            ?: "Task in ${project.name}; status: ${status.name.lowercase()}",
        method = RetrievalMethod.STRUCTURED,
        score = relevance("$title ${description.orEmpty()} ${project.name}", queryTerms),
        state = if (status == ProjectTaskStatus.COMPLETED || status == ProjectTaskStatus.CANCELLED) {
            RetrievalEvidenceState.HISTORICAL
        } else RetrievalEvidenceState.USER_CONFIRMED,
        capturedAt = createdAtEpochMillis.toInstantOrNull(),
        effectiveAt = dueAtEpochMillis.toInstantOrNull() ?: createdAtEpochMillis.toInstantOrNull(),
        updatedAt = updatedAtEpochMillis.toInstantOrNull(),
        provenance = "User-owned encrypted local project task",
        payload = StructuredData.ObjectValue(
            mapOf(
                "project_id" to StructuredData.StringValue(projectId),
                "task_id" to StructuredData.StringValue(id),
                "parent_task_id" to (parentTaskId?.let(StructuredData::StringValue) ?: StructuredData.NullValue),
                "status" to StructuredData.StringValue(status.name),
                "priority" to StructuredData.StringValue(priority.name)
            )
        )
    )

    private var queryTerms: List<String> = emptyList()

    private fun ProjectTask.toEvidence(project: Project, terms: List<String> = queryTerms) = toEvidence(project)
}

private fun RetrievalQuery.terms(): List<String> =
    text.take(RetrievalQuery.MAX_QUERY_LENGTH)
        .lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length > 1 }
        .distinct()
        .take(MAX_QUERY_TERMS)

private fun relevance(text: String, terms: List<String>): Float {
    if (terms.isEmpty()) return 0f
    val normalized = text.lowercase(Locale.ROOT)
    val matched = terms.count(normalized::contains)
    return (matched.toFloat() / terms.size).coerceIn(0.1f, 1f)
}

private fun Long.toInstantOrNull(): Instant? =
    if (this >= 0L) Instant.ofEpochMilli(this) else null

private const val KNOWLEDGE_SCAN_LIMIT = 200
private const val PROJECT_SCAN_LIMIT = 100
private const val TASK_SCAN_LIMIT = 50
private const val MAX_PROJECTS_PER_QUERY = 10
private const val MAX_QUERY_TERMS = 12
private const val MAX_TITLE_LENGTH = 160
private const val MAX_EXCERPT_LENGTH = 1_200
