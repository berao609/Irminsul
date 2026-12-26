package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeEntityType
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeProvenance
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipStatus
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipType
import com.irminsul.codex.domain.knowledge.KnowledgeSourceType
import com.irminsul.codex.domain.knowledge.KnowledgeSourceFamily
import com.irminsul.codex.domain.knowledge.KnowledgeSourceReference
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.retrieval.RetrievalTimeRange
import com.irminsul.codex.domain.vault.VaultContentRevision
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KnowledgeGraphRetrievalProviderTest {
    @Test
    fun expandsMatchedEntityIntoRelatedEdgesAndOneHopNeighbors() = runBlocking {
        val repository = FakeKnowledgeGraphRepository(
            entities = listOf(entity("a", "Irminsul"), entity("b", "Graph RAG"), entity("c", "Local memory")),
            relationships = listOf(
                relationship("ab", "a", "b", KnowledgeRelationshipType.WORKS_ON),
                relationship("ac", "a", "c", KnowledgeRelationshipType.REFERENCES)
            )
        )

        val results = KnowledgeGraphRetrievalProvider(repository).retrieve(query("Irminsul"))

        assertTrue(results.any { it.id == "knowledge:entity:a" })
        assertTrue(results.any { it.id == "knowledge:relationship:ab" })
        assertTrue(results.any { it.id == "knowledge:relationship:ac" })
        assertTrue(results.any { it.id == "knowledge:entity:b" && it.provenance.contains("one-hop") })
        assertTrue(results.any { it.id == "knowledge:entity:c" && it.provenance.contains("one-hop") })
        assertEquals("a", results.first { it.id == "knowledge:relationship:ab" }
            .payload?.fields?.get("from_entity_id")?.let { (it as StructuredData.StringValue).value })
    }

    @Test
    fun reservesRelationshipEvidenceWhenDirectEntityMatchesFillTheLimit() = runBlocking {
        val entities = (1..5).map { entity("e$it", "Irminsul concept $it") }
        val repository = FakeKnowledgeGraphRepository(
            entities = entities,
            relationships = listOf(relationship("edge-1", "e1", "e2"))
        )

        val results = KnowledgeGraphRetrievalProvider(repository).retrieve(
            query("Irminsul", limit = 5)
        )

        assertTrue(results.any { it.id == "knowledge:relationship:edge-1" })
        assertTrue(results.any { it.id == "knowledge:entity:e1" })
        assertTrue(results.size <= 5)
    }

    @Test
    fun exposesOnlyCrossSourceLinksAllowedByPerTurnSourceScope() = runBlocking {
        val linkedEntity = entity("decision-1", "Irminsul architecture decision").copy(
            sourceReferences = listOf(
                KnowledgeSourceReference(KnowledgeSourceFamily.PROJECTS, "project-42", "rev-3"),
                KnowledgeSourceReference(KnowledgeSourceFamily.DOCUMENTS, "document-9", "passage-2"),
                KnowledgeSourceReference(KnowledgeSourceFamily.MEMORY, "memory-7")
            )
        )
        val repository = FakeKnowledgeGraphRepository(listOf(linkedEntity), emptyList())

        val results = KnowledgeGraphRetrievalProvider(repository).retrieve(
            query(
                "Irminsul architecture",
                allowedSources = setOf(RetrievalSource.KNOWLEDGE_GRAPH, RetrievalSource.PROJECTS)
            )
        )

        val links = results.filter { it.id.startsWith("knowledge:source-reference:") }
        assertEquals(1, links.size)
        assertEquals(
            "PROJECTS",
            (links.single().payload!!.fields["linked_source"] as StructuredData.StringValue).value
        )
        assertEquals(
            "project-42",
            (links.single().payload!!.fields["linked_record_id"] as StructuredData.StringValue).value
        )
        val direct = results.single { it.id == "knowledge:entity:decision-1" }
        val references = direct.payload!!.fields["source_references"] as StructuredData.ArrayValue
        assertEquals(1, references.items.size)
        assertEquals(
            "PROJECTS",
            ((references.items.single() as StructuredData.ObjectValue)
                .fields["source"] as StructuredData.StringValue).value
        )
    }


    @Test
    fun exactDocumentSelectionFiltersGraphLinksAndEmbeddedReferenceLists() = runBlocking {
        val linkedEntity = entity("selected-context", "Study material").copy(
            sourceReferences = listOf(
                KnowledgeSourceReference(KnowledgeSourceFamily.DOCUMENTS, "doc-1", "rev-1"),
                KnowledgeSourceReference(KnowledgeSourceFamily.DOCUMENTS, "doc-2", "rev-2")
            )
        )
        val results = KnowledgeGraphRetrievalProvider(
            FakeKnowledgeGraphRepository(listOf(linkedEntity), emptyList())
        ).retrieve(
            RetrievalQuery(
                text = "Study material",
                allowedSources = setOf(RetrievalSource.KNOWLEDGE_GRAPH, RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(RetrievalSource.DOCUMENTS to setOf("doc-1"))
            )
        )
        val linkedRecords = results.filter { it.id.startsWith("knowledge:source-reference:") }
        assertEquals(1, linkedRecords.size)
        assertTrue(linkedRecords.single().payload!!.fields.values.any {
            it == StructuredData.StringValue("doc-1")
        })
        val direct = results.single { it.id == "knowledge:entity:selected-context" }
        val references = direct.payload!!.fields["source_references"] as StructuredData.ArrayValue
        assertEquals(1, references.items.size)
        assertTrue(references.items.none {
            (it as StructuredData.ObjectValue).fields["record_id"] == StructuredData.StringValue("doc-2")
        })
    }

    @Test
    fun doesNotExposeOpaqueVaultDocumentIdsInGraphEvidence() = runBlocking {
        val opaqueId = "provider-private-document-id"
        val linkedEntity = entity("vault-link", "Architecture note").copy(
            sourceReferences = listOf(
                KnowledgeSourceReference(
                    KnowledgeSourceFamily.VAULT,
                    opaqueId,
                    "revision-1",
                    VaultContentRevision.from("content://tree/root".toByteArray(Charsets.UTF_8))
                )
            )
        )
        val results = KnowledgeGraphRetrievalProvider(
            FakeKnowledgeGraphRepository(listOf(linkedEntity), emptyList())
        ).retrieve(
            query(
                "Architecture note",
                allowedSources = setOf(RetrievalSource.KNOWLEDGE_GRAPH, RetrievalSource.VAULT)
            )
        )

        val link = results.single { it.id.startsWith("knowledge:source-reference:") }
        val direct = results.single { it.id == "knowledge:entity:vault-link" }
        val references = direct.payload!!.fields["source_references"] as StructuredData.ArrayValue
        val reference = references.items.single() as StructuredData.ObjectValue

        assertFalse(link.id.contains(opaqueId))
        assertFalse(link.sourceRecordId.contains(opaqueId))
        assertFalse(link.excerpt.contains(opaqueId))
        assertFalse(
            (link.payload!!.fields["linked_record_id"] as StructuredData.StringValue).value.contains(opaqueId)
        )
        assertFalse(
            (reference.fields["record_id"] as StructuredData.StringValue).value.contains(opaqueId)
        )
    }

    @Test
    fun filtersRelationshipsByValidityIntervalOverlap() = runBlocking {
        val repository = FakeKnowledgeGraphRepository(
            entities = listOf(entity("a", "Irminsul"), entity("b", "Graph RAG")),
            relationships = listOf(relationship("ab", "a", "b", validFrom = 1_000, validUntil = 2_000))
        )
        val provider = KnowledgeGraphRetrievalProvider(repository)

        val overlapping = provider.retrieve(
            query("Irminsul", range = RetrievalTimeRange(
                fromInclusive = Instant.ofEpochMilli(1_500),
                untilExclusive = Instant.ofEpochMilli(2_500)
            ))
        )
        val adjacentButNotOverlapping = provider.retrieve(
            query("Irminsul", range = RetrievalTimeRange(
                fromInclusive = Instant.ofEpochMilli(2_000),
                untilExclusive = Instant.ofEpochMilli(3_000)
            ))
        )

        assertTrue(overlapping.any { it.id == "knowledge:relationship:ab" })
        assertFalse(adjacentButNotOverlapping.any { it.id == "knowledge:relationship:ab" })
    }

    @Test
    fun inferredRelationshipsDoNotExpandGraphWithoutExplicitUnverifiedOptIn() = runBlocking {
        val repository = FakeKnowledgeGraphRepository(
            entities = listOf(entity("a", "Irminsul"), entity("b", "Graph RAG")),
            relationships = listOf(
                relationship("ab", "a", "b", sourceType = KnowledgeSourceType.AI_INFERENCE)
            )
        )
        val provider = KnowledgeGraphRetrievalProvider(repository)

        val defaultResults = provider.retrieve(query("Irminsul"))
        val optedInResults = provider.retrieve(query("Irminsul", includeUnverified = true))

        assertFalse(defaultResults.any { it.id == "knowledge:relationship:ab" })
        assertFalse(defaultResults.any { it.id == "knowledge:entity:b" })
        assertTrue(optedInResults.any { it.id == "knowledge:relationship:ab" })
        assertEquals(
            RetrievalEvidenceState.INFERRED,
            optedInResults.first { it.id == "knowledge:relationship:ab" }.state
        )
    }

    @Test
    fun inferredRelationshipPathKeepsExpandedSourceReferencesInferred() = runBlocking {
        val related = entity("related", "Graph design").copy(
            sourceReferences = listOf(
                KnowledgeSourceReference(KnowledgeSourceFamily.MEMORY, "memory-linked", "1")
            )
        )
        val repository = FakeKnowledgeGraphRepository(
            entities = listOf(entity("seed", "Irminsul"), related),
            relationships = listOf(
                relationship(
                    "inferred-edge",
                    "seed",
                    "related",
                    sourceType = KnowledgeSourceType.AI_INFERENCE
                )
            )
        )
        val provider = KnowledgeGraphRetrievalProvider(repository)
        val sources = setOf(RetrievalSource.KNOWLEDGE_GRAPH, RetrievalSource.MEMORY)

        val defaultResults = provider.retrieve(query("Irminsul", allowedSources = sources))
        val optedInResults = provider.retrieve(
            query("Irminsul", allowedSources = sources, includeUnverified = true)
        )

        assertFalse(defaultResults.any { it.id.startsWith("knowledge:source-reference:") })
        val linked = optedInResults.single { it.id.startsWith("knowledge:source-reference:") }
        assertEquals(RetrievalEvidenceState.INFERRED, linked.state)
        assertTrue(linked.provenance.contains("link state INFERRED"))
    }

    @Test
    fun substringOnlyTermsDoNotMatchKnowledgeEntities() = runBlocking {
        val repository = FakeKnowledgeGraphRepository(
            entities = listOf(entity("a", "Irminsul")),
            relationships = emptyList()
        )
        val results = KnowledgeGraphRetrievalProvider(repository).retrieve(query("minsu"))
        assertTrue(results.isEmpty())
        assertEquals(0, repository.relationshipReads)
    }

    @Test
    fun doesNotReadRelationshipsWhenNoEntityMatches() = runBlocking {
        val repository = FakeKnowledgeGraphRepository(
            entities = listOf(entity("a", "Irminsul")),
            relationships = listOf(relationship("ab", "a", "b"))
        )

        val results = KnowledgeGraphRetrievalProvider(repository).retrieve(query("unrelated"))

        assertTrue(results.isEmpty())
        assertEquals(0, repository.relationshipReads)
    }

    @Test
    fun repositoryReadsAndExpansionRemainBounded() = runBlocking {
        val entities = (1..250).map { entity("e$it", if (it == 1) "Irminsul" else "Entity $it") }
        val relationships = (2..250).map {
            relationship("r$it", "e1", "e$it")
        }
        val repository = FakeKnowledgeGraphRepository(entities, relationships)

        val results = KnowledgeGraphRetrievalProvider(repository).retrieve(query("Irminsul", limit = 5))

        assertTrue(repository.entityLimit <= KnowledgeGraphRepository.MAX_PAGE_SIZE)
        assertTrue(repository.relationshipLimit <= KnowledgeGraphRepository.MAX_PAGE_SIZE)
        assertTrue(results.size <= 5)
    }

    private class FakeKnowledgeGraphRepository(
        private val entities: List<KnowledgeEntity>,
        private val relationships: List<KnowledgeRelationship>
    ) : KnowledgeGraphRepository {
        var entityLimit = 0
        var relationshipLimit = 0
        var relationshipReads = 0

        override suspend fun createEntity(entity: KnowledgeEntity) = Unit
        override suspend fun updateEntity(entity: KnowledgeEntity) = Unit
        override suspend fun getEntity(id: String): KnowledgeEntity? = entities.firstOrNull { it.id == id }
        override suspend fun recentEntities(limit: Int): List<KnowledgeEntity> {
            entityLimit = limit
            return entities.take(limit)
        }
        override suspend fun deleteEntity(id: String) = Unit
        override suspend fun createRelationship(relationship: KnowledgeRelationship) = Unit
        override suspend fun updateRelationship(relationship: KnowledgeRelationship) = Unit
        override suspend fun getRelationship(id: String): KnowledgeRelationship? =
            relationships.firstOrNull { it.id == id }
        override suspend fun relationshipsForEntity(entityId: String): List<KnowledgeRelationship> =
            relationships.filter { it.fromEntityId == entityId || it.toEntityId == entityId }
        override suspend fun relationshipsBetween(
            fromEntityId: String,
            toEntityId: String
        ): List<KnowledgeRelationship> = relationships.filter {
            it.fromEntityId == fromEntityId && it.toEntityId == toEntityId
        }
        override suspend fun recentRelationships(limit: Int): List<KnowledgeRelationship> {
            relationshipReads++
            relationshipLimit = limit
            return relationships.take(limit)
        }
        override suspend fun deleteRelationship(id: String) = Unit
    }

    private fun query(
        text: String,
        limit: Int = 10,
        range: RetrievalTimeRange = RetrievalTimeRange(),
        includeUnverified: Boolean = false,
        allowedSources: Set<RetrievalSource> = setOf(RetrievalSource.KNOWLEDGE_GRAPH)
    ) = RetrievalQuery(
        text = text,
        allowedSources = allowedSources,
        limit = limit,
        timeRange = range,
        includeUnverified = includeUnverified
    )

    private fun entity(id: String, name: String) = KnowledgeEntity(
        id = id,
        type = KnowledgeEntityType.CONCEPT,
        name = name,
        description = "$name knowledge node",
        createdAtEpochMillis = 1_000,
        updatedAtEpochMillis = 2_000,
        provenance = provenance()
    )

    private fun relationship(
        id: String,
        from: String,
        to: String,
        type: KnowledgeRelationshipType = KnowledgeRelationshipType.RELATED_TO,
        sourceType: KnowledgeSourceType = KnowledgeSourceType.USER_CONFIRMED,
        validFrom: Long = 1_000,
        validUntil: Long? = null
    ) = KnowledgeRelationship(
        id = id,
        fromEntityId = from,
        toEntityId = to,
        type = type,
        status = KnowledgeRelationshipStatus.ACTIVE,
        provenance = provenance(sourceType),
        recordedAtEpochMillis = 2_000,
        validFromEpochMillis = validFrom,
        validUntilEpochMillis = validUntil
    )

    private fun provenance(sourceType: KnowledgeSourceType = KnowledgeSourceType.USER_CONFIRMED) =
        KnowledgeProvenance(
            sourceType = sourceType,
            capturedAtEpochMillis = 1_000
        )
}
