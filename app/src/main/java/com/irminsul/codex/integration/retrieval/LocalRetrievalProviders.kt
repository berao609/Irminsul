package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipStatus
import com.irminsul.codex.domain.knowledge.KnowledgeSourceType
import com.irminsul.codex.domain.knowledge.KnowledgeSourceFamily
import com.irminsul.codex.domain.knowledge.KnowledgeSourceReference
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
import com.irminsul.codex.domain.retrieval.RetrievalTextMatcher
import com.irminsul.codex.domain.vault.VaultContentRevision
import java.time.Instant

private data class EligibleGraphReference(
    val reference: KnowledgeSourceReference,
    val entity: KnowledgeEntity,
    val entityScore: Float,
    val linkState: RetrievalEvidenceState
)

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
        effectiveAt = record.provenance.effectiveAtEpochMillis?.toInstantOrNull(),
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
    private val repository: KnowledgeGraphRepository,
    private val referenceResolver: KnowledgeGraphReferenceResolver? = null
) : RetrievalProvider {
    override val source = RetrievalSource.KNOWLEDGE_GRAPH

    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> {
        val terms = query.terms()
        if (terms.isEmpty()) return emptyList()

        // All reads are bounded. The canonical Room repository decrypts only these
        // bounded pages; no plaintext search index or secondary graph is created.
        val entities = repository.recentEntities(KNOWLEDGE_SCAN_LIMIT)
        val entitiesById = entities.associateBy { it.id }
        val matchedEntities = entities.mapNotNull { entity ->
            val score = relevance("${entity.name} ${entity.description.orEmpty()}", terms)
            if (score <= 0f) null else entity to score
        }.sortedWith(
            compareByDescending<Pair<KnowledgeEntity, Float>> { it.second }
                .thenByDescending { it.first.updatedAtEpochMillis }
                .thenBy { it.first.id }
        ).take(minOf(query.limit, MAX_MATCHED_ENTITIES))

        if (matchedEntities.isEmpty()) return emptyList()

        val matchedIds = matchedEntities.mapTo(linkedSetOf()) { it.first.id }
        val matchedScores = matchedEntities.associate { it.first.id to it.second }
        val relationships = repository.recentRelationships(KNOWLEDGE_SCAN_LIMIT)
            .asSequence()
            .filter { it.fromEntityId in matchedIds || it.toEntityId in matchedIds }
            .filter { it.isValidFor(query.timeRange) }
            .filter { query.includeUnverified || it.isTrustedForExpansion() }
            .mapNotNull { relationship ->
                val from = entitiesById[relationship.fromEntityId]
                val to = entitiesById[relationship.toEntityId]
                // A relationship with a missing endpoint is not useful graph evidence.
                if (from == null || to == null) return@mapNotNull null
                val endpointScore = maxOf(
                    matchedScores[relationship.fromEntityId] ?: 0f,
                    matchedScores[relationship.toEntityId] ?: 0f
                )
                val edgeText = "${from.name} ${relationship.type.name} ${to.name}"
                val score = maxOf(relevance(edgeText, terms), endpointScore * 0.9f)
                    .coerceIn(0.1f, 1f)
                Triple(relationship, from, to) to score
            }
            .sortedWith(
                compareByDescending<Pair<Triple<KnowledgeRelationship, KnowledgeEntity, KnowledgeEntity>, Float>> { it.second }
                    .thenByDescending { it.first.first.recordedAtEpochMillis }
                    .thenBy { it.first.first.id }
            )
            .take(minOf(query.limit, MAX_GRAPH_EXPANSION_EDGES))
            .toList()

        val expandedEntityScores = mutableMapOf<String, Float>()
        val expandedEntityLinkStates = mutableMapOf<String, RetrievalEvidenceState>()
        relationships.forEach { (triple, edgeScore) ->
            val (edge, from, to) = triple
            if (from.id !in matchedIds) {
                expandedEntityScores[from.id] = maxOf(
                    expandedEntityScores[from.id] ?: 0f,
                    edgeScore * GRAPH_NEIGHBOR_SCORE_FACTOR
                )
                val linkState = combineLinkStates(
                    from.provenance.sourceType.toEvidenceState(),
                    edge.toEvidenceState()
                )
                expandedEntityLinkStates[from.id] = strongerLinkState(
                    expandedEntityLinkStates[from.id],
                    linkState
                )
            }
            if (to.id !in matchedIds) {
                expandedEntityScores[to.id] = maxOf(
                    expandedEntityScores[to.id] ?: 0f,
                    edgeScore * GRAPH_NEIGHBOR_SCORE_FACTOR
                )
                val linkState = combineLinkStates(
                    to.provenance.sourceType.toEvidenceState(),
                    edge.toEvidenceState()
                )
                expandedEntityLinkStates[to.id] = strongerLinkState(
                    expandedEntityLinkStates[to.id],
                    linkState
                )
            }
        }

        val directEvidence = matchedEntities.map { (entity, score) ->
            entity.toEvidence(terms, score, allowedSources = query.allowedSources, selectedRecordIdsBySource = query.selectedRecordIdsBySource)
        }
        val relationshipEvidence = relationships.map { (triple, score) ->
            val (edge, from, to) = triple
            edge.toEvidence(from.name, to.name, score)
        }
        val expandedEntities = expandedEntityScores.mapNotNull { (entityId, score) ->
            entitiesById[entityId]?.let { entity -> entity to score }
        }
        val neighborEvidence = expandedEntities.map { (entity, score) ->
            entity.toEvidence(terms, score, expanded = true, allowedSources = query.allowedSources, selectedRecordIdsBySource = query.selectedRecordIdsBySource)
        }
        // A graph node may point to records in other canonical stores. Only
        // references whose source family is enabled for this turn are exposed.
        val linkedEntities = matchedEntities.map { (entity, score) ->
            Triple(entity, score, entity.provenance.sourceType.toEvidenceState())
        } + expandedEntities.map { (entity, score) ->
            Triple(entity, score, expandedEntityLinkStates[entity.id] ?: entity.provenance.sourceType.toEvidenceState())
        }
        val eligibleReferences = linkedEntities.flatMap { (entity, entityScore, linkState) ->
            entity.sourceReferences
                // A target record cannot inherit stronger trust than the graph
                // assertion and relationship path that introduced its link.
                .filter { query.includeUnverified || linkState in TRUSTED_GRAPH_LINK_STATES }
                .filter { reference ->
                    val targetSource = reference.source.toRetrievalSource()
                    val selectedIds = query.selectedRecordIdsBySource[targetSource]
                    targetSource in query.allowedSources &&
                        (selectedIds == null || reference.publicRecordId() in selectedIds)
                }
                .take(MAX_SOURCE_REFERENCES_PER_ENTITY)
                .map { reference -> EligibleGraphReference(reference, entity, entityScore, linkState) }
        }.take(MAX_GRAPH_SOURCE_REFERENCES)
        val sourceReferenceEvidence = eligibleReferences
            .map { candidate ->
                candidate.reference.toEvidence(
                    candidate.entity,
                    candidate.entityScore,
                    candidate.linkState
                )
            }
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<RetrievalEvidence> { it.score }
                    .thenBy { it.id }
            )
            .take(MAX_GRAPH_SOURCE_REFERENCES)
        val resolvedSourceEvidence = referenceResolver?.resolve(
            eligibleReferences.map { candidate ->
                GraphReferenceCandidate(
                    candidate.reference,
                    candidate.entity.id,
                    candidate.linkState
                )
            },
            query
        ).orEmpty()

        val ranked = (directEvidence + relationshipEvidence + neighborEvidence + sourceReferenceEvidence)
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<RetrievalEvidence> { it.score }
                    .thenByDescending { it.updatedAt ?: it.capturedAt }
                    .thenBy { it.id }
            )

        // Keep the result graph-shaped when the caller has room for more than one
        // item: reserve a seed node and its strongest eligible edge before filling
        // the remaining slots by global relevance. This prevents a full page of
        // lexical entity hits from suppressing every relationship.
        val reserved = if (query.limit > 1) {
            listOfNotNull(
                directEvidence.maxByOrNull { it.score },
                relationshipEvidence.maxByOrNull { it.score },
                sourceReferenceEvidence.firstOrNull()
            )
        } else {
            emptyList()
        }
        val graphEvidence = (reserved + ranked).distinctBy { it.id }.take(query.limit)
        // Linked records are returned under their own authorized source family.
        // The shared service ranks them with that family's native candidates.
        return graphEvidence + resolvedSourceEvidence.take(MAX_GRAPH_SOURCE_REFERENCES)
    }

    private fun KnowledgeEntity.toEvidence(
        terms: List<String>,
        score: Float = relevance("$name ${description.orEmpty()}", terms),
        expanded: Boolean = false,
        allowedSources: Set<RetrievalSource> = setOf(RetrievalSource.KNOWLEDGE_GRAPH),
        selectedRecordIdsBySource: Map<RetrievalSource, Set<String>> = emptyMap()
    ) = RetrievalEvidence(
        id = "knowledge:entity:$id",
        source = source,
        sourceRecordId = id,
        title = name.take(MAX_TITLE_LENGTH),
        excerpt = (description ?: name).take(MAX_EXCERPT_LENGTH),
        method = RetrievalMethod.GRAPH,
        score = score.coerceIn(0.1f, 1f),
        state = provenance.sourceType.toEvidenceState(),
        capturedAt = provenance.capturedAtEpochMillis.toInstantOrNull(),
        effectiveAt = null,
        updatedAt = updatedAtEpochMillis.toInstantOrNull(),
        provenance = if (expanded) {
            "Encrypted local knowledge graph; one-hop relationship expansion; ${provenance.sourceType.name}"
        } else {
            "Encrypted local knowledge graph; ${provenance.sourceType.name}"
        },
        payload = StructuredData.ObjectValue(
            mapOf(
                "entity_id" to StructuredData.StringValue(id),
                "entity_type" to StructuredData.StringValue(type.name),
                "name" to StructuredData.StringValue(name.take(MAX_TITLE_LENGTH)),
                "retrieval_path" to StructuredData.StringValue(
                    if (expanded) "one_hop_relationship_expansion" else "direct_entity_match"
                ),
                "source_references" to StructuredData.ArrayValue(
                    sourceReferences
                        .filter { reference ->
                            val targetSource = reference.source.toRetrievalSource()
                            val selectedIds = selectedRecordIdsBySource[targetSource]
                            targetSource in allowedSources &&
                                (selectedIds == null || reference.publicRecordId() in selectedIds)
                        }
                        .take(MAX_SOURCE_REFERENCES_PER_ENTITY)
                        .map { it.toStructuredReference() }
                )
            )
        )
    )

    private fun KnowledgeSourceReference.toStructuredReference() =
        StructuredData.ObjectValue(
            mapOf(
                "source" to StructuredData.StringValue(source.name),
                "record_id" to StructuredData.StringValue(publicRecordId()),
                "revision" to (revision?.let(StructuredData::StringValue) ?: StructuredData.NullValue),
                "scope_id" to (sourceScopeId?.let(StructuredData::StringValue) ?: StructuredData.NullValue)
            )
        )

    private fun KnowledgeSourceReference.toEvidence(
        entity: KnowledgeEntity,
        entityScore: Float,
        linkState: RetrievalEvidenceState
    ) = RetrievalEvidence(
        id = "knowledge:source-reference:${entity.id}:${source.name}:${publicRecordId()}",
        source = RetrievalSource.KNOWLEDGE_GRAPH,
        sourceRecordId = "${entity.id}:${publicRecordId()}",
        title = "Linked ${source.name.lowercase().replace('_', ' ')} record",
        excerpt = "${entity.name} references ${source.name} record ${publicRecordId()}",
        method = RetrievalMethod.GRAPH,
        score = (entityScore * GRAPH_SOURCE_REFERENCE_SCORE_FACTOR).coerceIn(0.1f, 1f),
        state = linkState,
        capturedAt = entity.provenance.capturedAtEpochMillis.toInstantOrNull(),
        updatedAt = entity.updatedAtEpochMillis.toInstantOrNull(),
        provenance = "Encrypted knowledge graph source reference; linked entity ${entity.id}; link state ${linkState.name}",
        payload = StructuredData.ObjectValue(
            mapOf(
                "linked_entity_id" to StructuredData.StringValue(entity.id),
                "linked_source" to StructuredData.StringValue(source.name),
                "linked_record_id" to StructuredData.StringValue(publicRecordId()),
                "linked_revision" to (revision?.let(StructuredData::StringValue) ?: StructuredData.NullValue),
                "linked_scope_id" to (sourceScopeId?.let(StructuredData::StringValue) ?: StructuredData.NullValue)
            )
        )
    )

    private fun KnowledgeSourceReference.publicRecordId(): String =
        if (source == KnowledgeSourceFamily.VAULT) {
            VaultContentRevision.from(recordId.toByteArray(Charsets.UTF_8))
        } else {
            recordId
        }

    private fun combineLinkStates(
        entityState: RetrievalEvidenceState,
        pathState: RetrievalEvidenceState
    ): RetrievalEvidenceState = when {
        entityState == RetrievalEvidenceState.DISPUTED || pathState == RetrievalEvidenceState.DISPUTED ->
            RetrievalEvidenceState.DISPUTED
        entityState == RetrievalEvidenceState.SUPERSEDED || pathState == RetrievalEvidenceState.SUPERSEDED ->
            RetrievalEvidenceState.SUPERSEDED
        entityState == RetrievalEvidenceState.INFERRED || pathState == RetrievalEvidenceState.INFERRED ->
            RetrievalEvidenceState.INFERRED
        entityState == RetrievalEvidenceState.HISTORICAL || pathState == RetrievalEvidenceState.HISTORICAL ->
            RetrievalEvidenceState.HISTORICAL
        entityState == RetrievalEvidenceState.UNKNOWN || pathState == RetrievalEvidenceState.UNKNOWN ->
            RetrievalEvidenceState.UNKNOWN
        entityState == RetrievalEvidenceState.IMPORTED || pathState == RetrievalEvidenceState.IMPORTED ->
            RetrievalEvidenceState.IMPORTED
        entityState == RetrievalEvidenceState.ACCEPTED || pathState == RetrievalEvidenceState.ACCEPTED ->
            RetrievalEvidenceState.ACCEPTED
        else -> RetrievalEvidenceState.USER_CONFIRMED
    }

    private fun strongerLinkState(
        existing: RetrievalEvidenceState?,
        candidate: RetrievalEvidenceState
    ): RetrievalEvidenceState = when {
        existing == null -> candidate
        candidate.trustPriority() > existing.trustPriority() -> candidate
        else -> existing
    }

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

    private val TRUSTED_GRAPH_LINK_STATES = setOf(
        RetrievalEvidenceState.USER_CONFIRMED,
        RetrievalEvidenceState.ACCEPTED,
        RetrievalEvidenceState.IMPORTED,
        RetrievalEvidenceState.HISTORICAL
    )

    private fun KnowledgeSourceFamily.toRetrievalSource() = when (this) {
        KnowledgeSourceFamily.MEMORY -> RetrievalSource.MEMORY
        KnowledgeSourceFamily.KNOWLEDGE_GRAPH -> RetrievalSource.KNOWLEDGE_GRAPH
        KnowledgeSourceFamily.PROJECTS -> RetrievalSource.PROJECTS
        KnowledgeSourceFamily.CONVERSATIONS -> RetrievalSource.CONVERSATIONS
        KnowledgeSourceFamily.DOCUMENTS -> RetrievalSource.DOCUMENTS
        KnowledgeSourceFamily.VAULT -> RetrievalSource.VAULT
    }

    private fun KnowledgeRelationship.toEvidence(
        fromName: String,
        toName: String,
        score: Float
    ) = RetrievalEvidence(
        id = "knowledge:relationship:$id",
        source = source,
        sourceRecordId = id,
        title = "${type.name.lowercase().replace('_', ' ')} relationship",
        excerpt = "$fromName ${type.name.lowercase().replace('_', ' ')} $toName",
        method = RetrievalMethod.GRAPH,
        score = score,
        state = toEvidenceState(),
        capturedAt = provenance.capturedAtEpochMillis.toInstantOrNull(),
        effectiveAt = validFromEpochMillis.toInstantOrNull(),
        validUntil = validUntilEpochMillis?.toInstantOrNull(),
        hasValidityInterval = true,
        updatedAt = recordedAtEpochMillis.toInstantOrNull(),
        provenance = "Encrypted local knowledge relationship; ${provenance.sourceType.name}",
        payload = StructuredData.ObjectValue(
            mapOf(
                "relationship_id" to StructuredData.StringValue(id),
                "from_entity_id" to StructuredData.StringValue(fromEntityId),
                "to_entity_id" to StructuredData.StringValue(toEntityId),
                "relationship_type" to StructuredData.StringValue(type.name),
                "relationship_status" to StructuredData.StringValue(status.name),
                "source_type" to StructuredData.StringValue(provenance.sourceType.name),
                "recorded_at_epoch_ms" to StructuredData.NumberValue(recordedAtEpochMillis.toString()),
                "valid_from_epoch_ms" to StructuredData.NumberValue(validFromEpochMillis.toString()),
                "valid_until_epoch_ms" to (validUntilEpochMillis?.let {
                    StructuredData.NumberValue(it.toString())
                } ?: StructuredData.NullValue)
            )
        )
    )

    private fun KnowledgeRelationship.isTrustedForExpansion(): Boolean =
        status in setOf(KnowledgeRelationshipStatus.ACTIVE, KnowledgeRelationshipStatus.ARCHIVED) &&
            provenance.sourceType != KnowledgeSourceType.AI_INFERENCE

    private fun KnowledgeRelationship.toEvidenceState() = when (status) {
        KnowledgeRelationshipStatus.ACTIVE -> provenance.sourceType.toEvidenceState()
        KnowledgeRelationshipStatus.DISPUTED -> RetrievalEvidenceState.DISPUTED
        KnowledgeRelationshipStatus.SUPERSEDED -> RetrievalEvidenceState.SUPERSEDED
        KnowledgeRelationshipStatus.ARCHIVED -> {
            val sourceState = provenance.sourceType.toEvidenceState()
            if (sourceState == RetrievalEvidenceState.INFERRED) {
                RetrievalEvidenceState.INFERRED
            } else {
                RetrievalEvidenceState.HISTORICAL
            }
        }
    }

    private fun KnowledgeRelationship.isValidFor(range: com.irminsul.codex.domain.retrieval.RetrievalTimeRange): Boolean {
        if (range.fromInclusive == null && range.untilExclusive == null) return true
        val validFrom = validFromEpochMillis.toInstantOrNull() ?: return false
        val validUntil = validUntilEpochMillis?.toInstantOrNull()
        return range.overlaps(validFrom, validUntil)
    }

    private fun KnowledgeSourceType.toEvidenceState() = when (this) {
        KnowledgeSourceType.USER_CONFIRMED -> RetrievalEvidenceState.USER_CONFIRMED
        KnowledgeSourceType.AI_INFERENCE -> RetrievalEvidenceState.INFERRED
        KnowledgeSourceType.IMPORTED,
        KnowledgeSourceType.EXTERNAL_REFERENCE -> RetrievalEvidenceState.IMPORTED
        KnowledgeSourceType.DETERMINISTIC_RESULT -> RetrievalEvidenceState.ACCEPTED
    }

}

class DocumentRetrievalProvider(
    private val repository: DocumentRepository
) : RetrievalProvider {
    override val source = RetrievalSource.DOCUMENTS

    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> =
        repository.search(
            query.text,
            maxOf(query.limit, query.selectedRecordIdsBySource[RetrievalSource.DOCUMENTS]?.size ?: query.limit)
                .coerceAtMost(com.irminsul.codex.domain.document.DocumentRepository.MAX_RESULT_LIMIT)
        ).filter { result ->
                query.selectedRecordIdsBySource[RetrievalSource.DOCUMENTS]
                    ?.let { selected -> result.document.id in selected } ?: true
            }
            .map { result ->
            RetrievalEvidence(
                id = "document:${result.document.id}:passage:${result.passage.ordinal}",
                source = source,
                sourceRecordId = result.document.id,
                title = result.document.title,
                excerpt = result.passage.text.take(MAX_EXCERPT_LENGTH),
                method = RetrievalMethod.LEXICAL,
                score = result.score,
                state = RetrievalEvidenceState.IMPORTED,
                capturedAt = result.document.importedAtEpochMillis.toInstantOrNull(),
                updatedAt = result.document.importedAtEpochMillis.toInstantOrNull(),
                provenance = buildString {
                    append("Encrypted on-device document import; ")
                    append(result.document.mediaType)
                    result.document.extractionState?.let { append("; extraction ").append(it.lowercase()) }
                    result.document.extractionHandler?.let { append("; handler ").append(it) }
                    result.document.extractionVersion?.let { append(" v").append(it) }
                    result.passage.page?.let { append("; page ").append(it) }
                    result.passage.semanticRole?.let { append("; block ").append(it) }
                    if (result.document.extractionWarnings.isNotEmpty()) {
                        append("; extraction warnings: ")
                        append(result.document.extractionWarnings.take(5).joinToString(" ").take(600))
                    }
                },
                payload = StructuredData.ObjectValue(
                    buildMap {
                        put("document_id", StructuredData.StringValue(result.document.id))
                        put("passage_ordinal", StructuredData.NumberValue(result.passage.ordinal.toString()))
                        put("media_type", StructuredData.StringValue(result.document.mediaType))
                        put("source_reference", StructuredData.StringValue(result.document.title))
                        result.passage.page?.let { put("source_page", StructuredData.NumberValue(it.toString())) }
                        result.passage.semanticRole?.let { put("semantic_role", StructuredData.StringValue(it)) }
                        result.passage.latex?.let { put("latex", StructuredData.StringValue(it)) }
                        result.document.extractionState?.let { put("extraction_state", StructuredData.StringValue(it)) }
                        result.document.extractionHandler?.let { put("extraction_handler", StructuredData.StringValue(it)) }
                        result.document.extractionVersion?.let { put("extraction_version", StructuredData.StringValue(it)) }
                        result.document.sourceRevision?.let { put("source_revision", StructuredData.StringValue(it)) }
                        if (result.document.extractionWarnings.isNotEmpty()) {
                            put("extraction_warnings", StructuredData.ArrayValue(
                                result.document.extractionWarnings.take(10).map { StructuredData.StringValue(it) }
                            ))
                        }
                    }
                )
            )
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
            relevance("${project.name} ${project.description.orEmpty()}", terms) > 0f
        }.sortedByDescending { relevance("${it.name} ${it.description.orEmpty()}", terms) }
            .take(MAX_PROJECTS_PER_QUERY)

        val projectEvidence = matchedProjects.map { it.toEvidence(terms) }
        val taskEvidence = buildList {
            projects.take(MAX_PROJECTS_PER_QUERY).forEach { project ->
                repository.tasksForProject(project.id, TASK_SCAN_LIMIT)
                    .filter { task ->
                        relevance("${task.title} ${task.description.orEmpty()}", terms) > 0f
                    }
                    .forEach { task -> add(task.toEvidence(project, terms)) }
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

    private fun ProjectTask.toEvidence(project: Project, terms: List<String>) = RetrievalEvidence(
        id = "project-task:$id",
        source = source,
        sourceRecordId = id,
        title = title.take(MAX_TITLE_LENGTH),
        excerpt = description?.take(MAX_EXCERPT_LENGTH)
            ?: "Task in ${project.name}; status: ${status.name.lowercase()}",
        method = RetrievalMethod.STRUCTURED,
        score = relevance("$title ${description.orEmpty()} ${project.name}", terms),
        state = if (status == ProjectTaskStatus.COMPLETED || status == ProjectTaskStatus.CANCELLED) {
            RetrievalEvidenceState.HISTORICAL
        } else RetrievalEvidenceState.USER_CONFIRMED,
        capturedAt = createdAtEpochMillis.toInstantOrNull(),
        effectiveAt = dueAtEpochMillis?.toInstantOrNull() ?: createdAtEpochMillis.toInstantOrNull(),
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
}

private fun RetrievalQuery.terms(): List<String> =
    RetrievalTextMatcher.terms(text.take(RetrievalQuery.MAX_QUERY_LENGTH), limit = MAX_QUERY_TERMS)

private fun relevance(text: String, terms: List<String>): Float =
    RetrievalTextMatcher.score(text, terms)

private fun Long.toInstantOrNull(): Instant? =
    if (this >= 0L) Instant.ofEpochMilli(this) else null

private const val KNOWLEDGE_SCAN_LIMIT = 200
private const val MAX_MATCHED_ENTITIES = 20
private const val MAX_GRAPH_EXPANSION_EDGES = 20
private const val MAX_SOURCE_REFERENCES_PER_ENTITY = 8
private const val MAX_GRAPH_SOURCE_REFERENCES = 40
private const val GRAPH_NEIGHBOR_SCORE_FACTOR = 0.75f
private const val GRAPH_SOURCE_REFERENCE_SCORE_FACTOR = 0.8f
private const val PROJECT_SCAN_LIMIT = 100
private const val TASK_SCAN_LIMIT = 50
private const val MAX_PROJECTS_PER_QUERY = 10
private const val MAX_QUERY_TERMS = 12
private const val MAX_TITLE_LENGTH = 160
private const val MAX_EXCERPT_LENGTH = 1_200
