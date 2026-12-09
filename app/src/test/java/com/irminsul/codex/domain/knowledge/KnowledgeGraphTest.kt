package com.irminsul.codex.domain.knowledge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class KnowledgeGraphTest {
    private val provenance = KnowledgeProvenance(
        sourceType = KnowledgeSourceType.USER_CONFIRMED,
        sourceId = "manual-confirmation",
        capturedAtEpochMillis = 200
    )

    @Test
    fun entityUsesStableIdentityIndependentlyOfDisplayName() {
        val entity = KnowledgeEntity(
            id = "person-1",
            type = KnowledgeEntityType.PERSON,
            name = "Ada",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 150,
            provenance = provenance
        )

        assertEquals("person-1", entity.id)
        assertEquals("Ada", entity.name)
    }

    @Test
    fun entityPreservesUniqueCanonicalSourceReferences() {
        val reference = KnowledgeSourceReference(
            source = KnowledgeSourceFamily.VAULT,
            recordId = "notes/architecture.md",
            revision = "sha256:revision"
        )
        val entity = KnowledgeEntity(
            id = "decision-1",
            type = KnowledgeEntityType.DECISION,
            name = "Architecture decision",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 150,
            provenance = provenance,
            sourceReferences = listOf(reference)
        )

        assertEquals(listOf(reference), entity.sourceReferences)
        assertThrows(IllegalArgumentException::class.java) {
            entity.copy(sourceReferences = listOf(reference, reference.copy(revision = "new-revision")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            reference.copy(recordId = " ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            reference.copy(recordId = "x".repeat(KnowledgeSourceReference.MAX_RECORD_ID_LENGTH + 1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            entity.copy(
                sourceReferences = (1..101).map {
                    KnowledgeSourceReference(
                        source = KnowledgeSourceFamily.VAULT,
                        recordId = "note-$it"
                    )
                }
            )
        }
    }

    @Test
    fun relationshipPreservesDirectionTypeProvenanceAndValidity() {
        val relationship = KnowledgeRelationship(
            id = "relationship-1",
            fromEntityId = "person-1",
            toEntityId = "project-1",
            type = KnowledgeRelationshipType.WORKS_ON,
            status = KnowledgeRelationshipStatus.ACTIVE,
            provenance = provenance,
            recordedAtEpochMillis = 300,
            validFromEpochMillis = 100,
            validUntilEpochMillis = 250
        )

        assertEquals("person-1", relationship.fromEntityId)
        assertEquals("project-1", relationship.toEntityId)
        assertEquals(KnowledgeRelationshipType.WORKS_ON, relationship.type)
        assertEquals(100L, relationship.validFromEpochMillis)
        assertEquals(250L, relationship.validUntilEpochMillis)
        assertEquals(300L, relationship.recordedAtEpochMillis)
    }

    @Test
    fun aiInferenceRemainsDistinctFromUserConfirmation() {
        val inferred = provenance.copy(sourceType = KnowledgeSourceType.AI_INFERENCE)

        assertEquals(KnowledgeSourceType.AI_INFERENCE, inferred.sourceType)
        assertEquals(KnowledgeSourceType.USER_CONFIRMED, provenance.sourceType)
    }

    @Test
    fun provenanceRejectsConfidenceOutsideZeroToOne() {
        assertThrows(IllegalArgumentException::class.java) {
            provenance.copy(confidence = 1.1f)
        }
    }

    @Test
    fun entityRejectsBlankIdentityAndInvalidUpdateChronology() {
        assertThrows(IllegalArgumentException::class.java) {
            KnowledgeEntity(
                id = " ",
                type = KnowledgeEntityType.CONCEPT,
                name = "Knowledge",
                createdAtEpochMillis = 100,
                updatedAtEpochMillis = 100,
                provenance = provenance
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            KnowledgeEntity(
                id = "concept-1",
                type = KnowledgeEntityType.CONCEPT,
                name = "Knowledge",
                createdAtEpochMillis = 200,
                updatedAtEpochMillis = 100,
                provenance = provenance
            )
        }
    }

    @Test
    fun relationshipRejectsSelfLinksAndInvertedValidityInterval() {
        assertThrows(IllegalArgumentException::class.java) {
            relationship(from = "same", to = "same")
        }
        assertThrows(IllegalArgumentException::class.java) {
            relationship(validFrom = 300, validUntil = 200)
        }
    }

    @Test
    fun relationshipRejectsBlankEndpointsAndSelfSupersession() {
        assertThrows(IllegalArgumentException::class.java) {
            relationship(from = "", to = "entity-2")
        }
        assertThrows(IllegalArgumentException::class.java) {
            relationship(id = "relationship-1", supersedes = "relationship-1")
        }
    }

    private fun relationship(
        id: String = "relationship-1",
        from: String = "entity-1",
        to: String = "entity-2",
        validFrom: Long = 100,
        validUntil: Long? = null,
        supersedes: String? = null
    ) = KnowledgeRelationship(
        id = id,
        fromEntityId = from,
        toEntityId = to,
        type = KnowledgeRelationshipType.RELATED_TO,
        status = KnowledgeRelationshipStatus.ACTIVE,
        provenance = provenance,
        recordedAtEpochMillis = 200,
        validFromEpochMillis = validFrom,
        validUntilEpochMillis = validUntil,
        supersedesRelationshipId = supersedes
    )
}
