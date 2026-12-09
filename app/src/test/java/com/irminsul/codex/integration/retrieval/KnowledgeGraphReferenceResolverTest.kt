package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.StoredAssistantConversation
import com.irminsul.codex.domain.assistant.StoredAssistantConversationDetail
import com.irminsul.codex.domain.assistant.StoredAssistantConversationMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessageState
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentSearchResult
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.retrieval.RetrievalEvidence
import com.irminsul.codex.domain.retrieval.RetrievalMethod
import com.irminsul.codex.domain.retrieval.RetrievalProvider
import com.irminsul.codex.domain.knowledge.KnowledgeSourceReference
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipType
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipStatus
import com.irminsul.codex.domain.knowledge.KnowledgeEntityType
import com.irminsul.codex.domain.knowledge.KnowledgeProvenance
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.domain.knowledge.KnowledgeSourceFamily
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
import com.irminsul.codex.domain.project.ProjectTask
import com.irminsul.codex.domain.retrieval.DefaultRetrievalService
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolder
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.vault.VaultContentRevision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class KnowledgeGraphReferenceResolverTest {
    @Test
    fun resolvesExactMemoryRecordOnlyWhenSourceIsAuthorizedAndRevisionMatches() = runBlocking {
        val record = MemoryRecord(
            id = "memory-42",
            category = MemoryCategory.KNOWLEDGE,
            content = "The local graph uses encrypted memory records.",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = MemoryProvenance(
                sourceType = MemorySourceType.USER_PROVIDED,
                capturedAtEpochMillis = 100
            ),
            status = MemoryStatus.ACCEPTED
        )
        val memory = FakeMemoryRepository(record)
        val resolver = resolver(memory)
        val reference = KnowledgeSourceReferenceFixture.memory("memory-42", "1")

        val resolved = resolver.resolve(
            listOf(GraphReferenceCandidate(reference, "entity-confirmed", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH))
        )
        val stale = resolver.resolve(
            listOf(GraphReferenceCandidate(reference.copy(revision = "2"), "entity-confirmed", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH))
        )
        val unauthorized = resolver.resolve(
            listOf(GraphReferenceCandidate(reference, "entity-confirmed", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.KNOWLEDGE_GRAPH))
        )

        assertEquals(listOf("memory:memory-42"), resolved.map { it.id })
        assertTrue(resolved.single().excerpt.contains("encrypted memory records"))
        assertTrue(stale.isEmpty())
        assertTrue(unauthorized.isEmpty())
        assertEquals(2, memory.getCalls)

        val inferred = resolver.resolve(
            listOf(GraphReferenceCandidate(reference, "entity-inferred", RetrievalEvidenceState.INFERRED)),
            query(setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH), includeUnverified = true)
        )
        assertEquals(RetrievalEvidenceState.INFERRED, inferred.single().state)
        assertTrue(inferred.single().provenance.contains("entity-inferred"))

        val deleted = resolver(FakeMemoryRepository(null)).resolve(
            listOf(GraphReferenceCandidate(reference, "entity-deleted", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH))
        )
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun resolvesExactDocumentPassageOnlyWhenItsContentRevisionMatches() = runBlocking {
        val document = DocumentRecord(
            id = "document-42",
            title = "Architecture source",
            mediaType = "text/plain",
            sourceUri = "content://documents/42",
            importedAtEpochMillis = 500,
            originalByteCount = 42,
            passages = listOf(
                DocumentPassage(0, "The graph resolves exact encrypted source records.")
            )
        )
        val resolver = resolver(
            FakeMemoryRepository(null),
            documents = FakeDocumentRepository(document)
        )
        val revision = documentRevision(document)
        val resolved = resolver.resolve(
            listOf(
                GraphReferenceCandidate(
                    com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                        KnowledgeSourceFamily.DOCUMENTS, document.id, revision
                    ),
                    "entity-document",
                    RetrievalEvidenceState.USER_CONFIRMED
                )
            ),
            query(setOf(RetrievalSource.DOCUMENTS, RetrievalSource.KNOWLEDGE_GRAPH))
        )
        val stale = resolver.resolve(
            listOf(
                GraphReferenceCandidate(
                    com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                        KnowledgeSourceFamily.DOCUMENTS, document.id, "stale-revision"
                    ),
                    "entity-document",
                    RetrievalEvidenceState.USER_CONFIRMED
                )
            ),
            query(setOf(RetrievalSource.DOCUMENTS, RetrievalSource.KNOWLEDGE_GRAPH))
        )

        assertEquals("document:document-42:passage:0", resolved.single().id)
        assertTrue(resolved.single().excerpt.contains("exact encrypted source records"))
        assertTrue(stale.isEmpty())
    }

    @Test
    fun refusesAmbiguousProjectAndTaskIdsButResolvesUniqueProject() = runBlocking {
        val project = Project(
            id = "shared-id",
            name = "Architecture project",
            description = "Encrypted graph work",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200
        )
        val parent = Project(
            id = "parent-project",
            name = "Parent project",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200
        )
        val task = ProjectTask(
            id = "shared-id",
            projectId = parent.id,
            title = "Ambiguous task",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200
        )
        val ambiguousResolver = resolver(
            FakeMemoryRepository(null),
            projects = FakeProjectRepository(project, task, parent)
        )
        val ambiguous = ambiguousResolver.resolve(
            listOf(
                GraphReferenceCandidate(
                    com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                        KnowledgeSourceFamily.PROJECTS, "shared-id", projectRevision(project)
                    ),
                    "entity-project",
                    RetrievalEvidenceState.USER_CONFIRMED
                )
            ),
            query(setOf(RetrievalSource.PROJECTS, RetrievalSource.KNOWLEDGE_GRAPH))
        )
        assertTrue(ambiguous.isEmpty())

        val uniqueResolver = resolver(
            FakeMemoryRepository(null),
            projects = FakeProjectRepository(project, null, null)
        )
        val unique = uniqueResolver.resolve(
            listOf(
                GraphReferenceCandidate(
                    com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                        KnowledgeSourceFamily.PROJECTS, "shared-id", projectRevision(project)
                    ),
                    "entity-project",
                    RetrievalEvidenceState.USER_CONFIRMED
                )
            ),
            query(setOf(RetrievalSource.PROJECTS, RetrievalSource.KNOWLEDGE_GRAPH))
        )
        assertEquals("project:shared-id", unique.single().id)
    }

    @Test
    fun resolvesKnowledgeEntityOnlyWhenCanonicalRevisionMatches() = runBlocking {
        val entity = KnowledgeEntity(
            id = "knowledge-42",
            type = KnowledgeEntityType.CONCEPT,
            name = "Local retrieval architecture",
            description = "Encrypted graph-backed retrieval",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = KnowledgeProvenance(
                sourceType = KnowledgeSourceType.USER_CONFIRMED,
                capturedAtEpochMillis = 100
            )
        )
        val resolver = resolver(
            FakeMemoryRepository(null),
            knowledge = FakeKnowledgeRepository(entity)
        )
        val reference = com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
            KnowledgeSourceFamily.KNOWLEDGE_GRAPH,
            entity.id,
            knowledgeRevision(entity)
        )
        val resolved = resolver.resolve(
            listOf(GraphReferenceCandidate(reference, "entity-source", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.KNOWLEDGE_GRAPH))
        )
        val stale = resolver.resolve(
            listOf(GraphReferenceCandidate(reference.copy(revision = "stale"), "entity-source", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.KNOWLEDGE_GRAPH))
        )

        assertEquals("knowledge:entity:knowledge-42", resolved.single().id)
        assertEquals(RetrievalSource.KNOWLEDGE_GRAPH, resolved.single().source)
        assertTrue(stale.isEmpty())
    }

    @Test
    fun rejectsKnowledgeEntityReferenceWhenCanonicalSourceReferencesChange() = runBlocking {
        val original = KnowledgeEntity(
            id = "knowledge-revision-42",
            type = KnowledgeEntityType.CONCEPT,
            name = "Revision-aware graph entity",
            description = "Source references are part of the canonical revision",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = KnowledgeProvenance(
                sourceType = KnowledgeSourceType.USER_CONFIRMED,
                capturedAtEpochMillis = 100
            ),
            sourceReferences = listOf(
                com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                    KnowledgeSourceFamily.MEMORY,
                    "memory-42",
                    "revision-1"
                )
            )
        )
        val changed = original.copy(
            sourceReferences = listOf(original.sourceReferences.single().copy(revision = "revision-2"))
        )
        val reference = com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
            KnowledgeSourceFamily.KNOWLEDGE_GRAPH,
            original.id,
            knowledgeRevision(original)
        )

        val stale = resolver(
            FakeMemoryRepository(null),
            knowledge = FakeKnowledgeRepository(changed)
        ).resolve(
            listOf(GraphReferenceCandidate(reference, "entity-source", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.KNOWLEDGE_GRAPH))
        )

        assertTrue(stale.isEmpty())
    }

    @Test
    fun resolvesNoMoreThanFortyGraphReferencesPerQuery() = runBlocking {
        val entities = (1..45).map { index ->
            KnowledgeEntity(
                id = "bounded-knowledge-$index",
                type = KnowledgeEntityType.CONCEPT,
                name = "Bounded graph entity $index",
                createdAtEpochMillis = 100,
                updatedAtEpochMillis = 200,
                provenance = KnowledgeProvenance(
                    sourceType = KnowledgeSourceType.USER_CONFIRMED,
                    capturedAtEpochMillis = 100
                )
            )
        }
        val repository = FakeKnowledgeRepository(entities)
        val candidates = entities.map { entity ->
            GraphReferenceCandidate(
                com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                    KnowledgeSourceFamily.KNOWLEDGE_GRAPH,
                    entity.id,
                    knowledgeRevision(entity)
                ),
                "entity-${entity.id}",
                RetrievalEvidenceState.USER_CONFIRMED
            )
        }

        val resolved = resolver(
            FakeMemoryRepository(null),
            knowledge = repository
        ).resolve(candidates, query(setOf(RetrievalSource.KNOWLEDGE_GRAPH)))

        assertEquals(KnowledgeGraphReferenceResolver.MAX_REFERENCES_PER_QUERY, resolved.size)
        assertEquals(KnowledgeGraphReferenceResolver.MAX_REFERENCES_PER_QUERY, repository.getCalls)
    }

    @Test
    fun resolvesExactCompletedConversationMessageAndPreservesAssistantTrustBoundary() = runBlocking {
        val userMessage = StoredAssistantMessage(
            "message-user",
            StoredAssistantMessageRole.USER,
            "Use the encrypted local graph",
            300,
            StoredAssistantMessageState.COMPLETE
        )
        val assistantMessage = StoredAssistantMessage(
            "message-assistant",
            StoredAssistantMessageRole.ASSISTANT,
            "The graph resolves exact source references",
            400,
            StoredAssistantMessageState.COMPLETE
        )
        val repository = FakeConversationRepository(
            listOf(
                StoredAssistantConversationMessage("conversation-1", "Architecture", userMessage),
                StoredAssistantConversationMessage("conversation-1", "Architecture", assistantMessage)
            )
        )
        val resolver = resolver(
            FakeMemoryRepository(null),
            conversations = repository
        )
        val userReference = com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
            KnowledgeSourceFamily.CONVERSATIONS,
            userMessage.id,
            conversationRevision(userMessage)
        )
        val assistantReference = userReference.copy(
            recordId = assistantMessage.id,
            revision = conversationRevision(assistantMessage)
        )

        val user = resolver.resolve(
            listOf(GraphReferenceCandidate(userReference, "entity-user", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.CONVERSATIONS))
        )
        val assistant = resolver.resolve(
            listOf(GraphReferenceCandidate(assistantReference, "entity-assistant", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.CONVERSATIONS))
        )
        val stale = resolver.resolve(
            listOf(GraphReferenceCandidate(userReference.copy(revision = "stale"), "entity-user", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.CONVERSATIONS))
        )

        assertEquals("conversation:conversation-1:message:message-user", user.single().id)
        assertEquals(RetrievalEvidenceState.USER_CONFIRMED, user.single().state)
        assertEquals(RetrievalEvidenceState.INFERRED, assistant.single().state)
        assertTrue(stale.isEmpty())
        assertEquals(listOf(userMessage.id, assistantMessage.id, userMessage.id), repository.lookups)
    }

    @Test
    fun resolvesUniqueTaskByExactIdAndCanonicalRevision() = runBlocking {
        val parent = Project(
            id = "project-parent",
            name = "Architecture project",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200
        )
        val task = ProjectTask(
            id = "task-42",
            projectId = parent.id,
            title = "Validate graph links",
            description = "Check exact source revisions",
            createdAtEpochMillis = 300,
            updatedAtEpochMillis = 400
        )
        val resolver = resolver(
            FakeMemoryRepository(null),
            projects = FakeProjectRepository(null, task, parent)
        )
        val reference = com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
            KnowledgeSourceFamily.PROJECTS,
            task.id,
            taskRevision(task)
        )

        val resolved = resolver.resolve(
            listOf(GraphReferenceCandidate(reference, "entity-task", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.PROJECTS))
        )
        val stale = resolver.resolve(
            listOf(GraphReferenceCandidate(reference.copy(revision = "stale"), "entity-task", RetrievalEvidenceState.USER_CONFIRMED)),
            query(setOf(RetrievalSource.PROJECTS))
        )

        assertEquals("project-task:task-42", resolved.single().id)
        assertTrue(resolved.single().excerpt.contains("Check exact source revisions"))
        assertTrue(stale.isEmpty())
    }

    @Test
    fun resolvesExactVaultNoteAndRejectsChangedRevision() = runBlocking {
        val vault = FakeVaultRepository()
        val resolver = resolver(FakeMemoryRepository(null), vault)

        val resolved = resolver.resolve(
            listOf(
                GraphReferenceCandidate(
                    com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                        KnowledgeSourceFamily.VAULT, "vault-note-1", "revision-1",
                        VaultContentRevision.from("content://tree/root".toByteArray(Charsets.UTF_8))
                    ), "entity-vault", RetrievalEvidenceState.USER_CONFIRMED
                )
            ),
            query(setOf(RetrievalSource.VAULT, RetrievalSource.KNOWLEDGE_GRAPH))
        )
        val stale = resolver.resolve(
            listOf(
                GraphReferenceCandidate(
                    com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                        KnowledgeSourceFamily.VAULT, "vault-note-1", "old-revision",
                        VaultContentRevision.from("content://tree/root".toByteArray(Charsets.UTF_8))
                    ), "entity-vault", RetrievalEvidenceState.USER_CONFIRMED
                )
            ),
            query(setOf(RetrievalSource.VAULT, RetrievalSource.KNOWLEDGE_GRAPH))
        )

        val wrongRoot = resolver.resolve(
            listOf(
                GraphReferenceCandidate(
                    com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                        KnowledgeSourceFamily.VAULT, "vault-note-1", "revision-1",
                        VaultContentRevision.from("content://tree/another-root".toByteArray(Charsets.UTF_8))
                    ), "entity-vault", RetrievalEvidenceState.USER_CONFIRMED
                )
            ),
            query(setOf(RetrievalSource.VAULT, RetrievalSource.KNOWLEDGE_GRAPH))
        )

        assertEquals(RetrievalSource.VAULT, resolved.single().source)
        assertEquals("revision-1", (resolved.single().payload!!.fields["source_revision"] as StructuredData.StringValue).value)
        assertTrue(stale.isEmpty())
        assertTrue(wrongRoot.isEmpty())
        assertEquals(2, vault.reads)
    }

    @Test
    fun endToEndGraphRetrievalResolvesOnlyAuthorizedCurrentTargetsAndPreservesTrust() = runBlocking {
        val memory = MemoryRecord(
            id = "memory-current",
            category = MemoryCategory.KNOWLEDGE,
            content = "Current encrypted graph target content.",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = MemoryProvenance(
                sourceType = MemorySourceType.USER_PROVIDED,
                capturedAtEpochMillis = 100
            ),
            status = MemoryStatus.ACCEPTED
        )
        val memoryRepository = FakeMemoryRepository(memory)
        val confirmedProvenance = KnowledgeProvenance(
            sourceType = KnowledgeSourceType.USER_CONFIRMED,
            capturedAtEpochMillis = 100
        )
        fun graphEntity(id: String, reference: com.irminsul.codex.domain.knowledge.KnowledgeSourceReference) =
            KnowledgeEntity(
                id = id,
                type = com.irminsul.codex.domain.knowledge.KnowledgeEntityType.CONCEPT,
                name = "Encrypted graph architecture",
                description = "A synthetic graph seed for end-to-end retrieval.",
                createdAtEpochMillis = 100,
                updatedAtEpochMillis = 200,
                provenance = confirmedProvenance,
                sourceReferences = listOf(reference)
            )
        val graphEntity = graphEntity(
            "graph-seed",
            com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                KnowledgeSourceFamily.MEMORY, "memory-current", "1"
            )
        )
        // A KnowledgeEntity cannot contain two references to the same canonical
        // source record. Model stale and deleted links as separate graph entities.
        val staleGraphEntity = graphEntity(
            "graph-stale",
            com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                KnowledgeSourceFamily.MEMORY, "memory-current", "stale-revision"
            )
        )
        val deletedGraphEntity = graphEntity(
            "graph-deleted",
            com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                KnowledgeSourceFamily.MEMORY, "memory-deleted", "1"
            )
        )
        val graphRepository = object : KnowledgeGraphRepository by EmptyKnowledgeRepository() {
            override suspend fun recentEntities(limit: Int) =
                listOf(graphEntity, staleGraphEntity, deletedGraphEntity).take(limit)
        }
        val resolver = resolver(memoryRepository)
        val graphProvider = KnowledgeGraphRetrievalProvider(graphRepository, resolver)
        val service = DefaultRetrievalService(
            listOf(graphProvider, MemoryRetrievalProvider(memoryRepository))
        )
        val authorizedSources = setOf(RetrievalSource.KNOWLEDGE_GRAPH, RetrievalSource.MEMORY)

        val response = service.retrieve(
            RetrievalQuery(
                text = "encrypted graph",
                allowedSources = authorizedSources,
                limit = 10,
                perSourceLimit = 5
            )
        )

        val linkedTarget = response.evidence.single { it.id == "memory:memory-current" }
        assertEquals("Resolved target must retain its native source family", RetrievalSource.MEMORY, linkedTarget.source)
        assertEquals("Confirmed graph link must preserve accepted target state", RetrievalEvidenceState.ACCEPTED, linkedTarget.state)
        assertTrue("Resolved target must identify the graph entity that linked it", linkedTarget.provenance.contains("linked from knowledge entity graph-seed"))
        assertTrue("Resolved target must preserve confirmed link provenance", linkedTarget.provenance.contains("graph link USER_CONFIRMED"))
        assertFalse(
            "Deleted targets must not contribute target content",
            response.evidence.any { it.source == RetrievalSource.MEMORY && it.sourceRecordId == "memory-deleted" }
        )
        assertEquals(
            "Shared retrieval must report outcomes in source enum order",
            listOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH),
            response.sourceOutcomes.map { it.source }
        )

        val graphOnly = service.retrieve(
            RetrievalQuery(
                text = "encrypted graph",
                allowedSources = setOf(RetrievalSource.KNOWLEDGE_GRAPH),
                limit = 10,
                perSourceLimit = 5
            )
        )
        assertFalse("Graph permission alone must not authorize memory targets", graphOnly.evidence.any { it.source == RetrievalSource.MEMORY })

        val inferredEntity = graphEntity.copy(
            provenance = graphEntity.provenance.copy(sourceType = KnowledgeSourceType.AI_INFERENCE)
        )
        val inferredRepository = object : KnowledgeGraphRepository by EmptyKnowledgeRepository() {
            override suspend fun recentEntities(limit: Int) = listOf(inferredEntity).take(limit)
        }
        // Isolate graph-linked evidence here. A native memory result with the
        // same ID correctly takes precedence during shared ranking and would
        // mask the trust state being asserted for the graph-resolved candidate.
        val inferredResponse = DefaultRetrievalService(
            listOf(KnowledgeGraphRetrievalProvider(inferredRepository, resolver))
        ).retrieve(
            RetrievalQuery(
                text = "encrypted graph",
                allowedSources = authorizedSources,
                includeUnverified = true,
                limit = 10,
                perSourceLimit = 5
            )
        )
        val inferredTarget = inferredResponse.evidence.single { it.id == "memory:memory-current" }
        assertEquals("Inferred graph trust must constrain the resolved target", RetrievalEvidenceState.INFERRED, inferredTarget.state)
        assertTrue("Resolved target provenance must identify inferred graph trust", inferredTarget.provenance.contains("graph link INFERRED"))
    }

    @Test
    fun resolvesAllSixTargetFamiliesThroughGraphExpansionAndSharedRanking() = runBlocking {
        val memory = MemoryRecord(
            id = "memory-target",
            category = MemoryCategory.KNOWLEDGE,
            content = "Canonical memory target content.",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = MemoryProvenance(
                sourceType = MemorySourceType.USER_PROVIDED,
                capturedAtEpochMillis = 100
            ),
            status = MemoryStatus.ACCEPTED
        )
        val knowledgeTarget = KnowledgeEntity(
            id = "knowledge-target",
            type = KnowledgeEntityType.CONCEPT,
            name = "Canonical knowledge target",
            description = "Canonical knowledge target content.",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = KnowledgeProvenance(
                sourceType = KnowledgeSourceType.USER_CONFIRMED,
                capturedAtEpochMillis = 100
            )
        )
        val project = Project(
            id = "project-target",
            name = "Canonical project target",
            description = "Canonical project target content.",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200
        )
        val document = DocumentRecord(
            id = "document-target",
            title = "Canonical document target",
            mediaType = "text/plain",
            sourceUri = "content://documents/target",
            importedAtEpochMillis = 100,
            originalByteCount = 40,
            passages = listOf(DocumentPassage(0, "Canonical imported document target content."))
        )
        val userMessage = StoredAssistantMessage(
            id = "message-target",
            role = StoredAssistantMessageRole.USER,
            text = "Canonical conversation target content.",
            createdAtEpochMillis = 100,
            state = StoredAssistantMessageState.COMPLETE
        )
        val conversationMessage = StoredAssistantConversationMessage(
            "conversation-target",
            "Synthetic conversation",
            userMessage
        )
        val vault = FakeVaultRepository()
        val vaultScope = VaultContentRevision.from("content://tree/root".toByteArray(Charsets.UTF_8))

        val references = listOf(
            KnowledgeSourceReference(KnowledgeSourceFamily.MEMORY, memory.id, "1"),
            KnowledgeSourceReference(
                KnowledgeSourceFamily.KNOWLEDGE_GRAPH,
                knowledgeTarget.id,
                knowledgeRevision(knowledgeTarget)
            ),
            KnowledgeSourceReference(
                KnowledgeSourceFamily.PROJECTS,
                project.id,
                projectRevision(project)
            ),
            KnowledgeSourceReference(
                KnowledgeSourceFamily.DOCUMENTS,
                document.id,
                documentRevision(document)
            ),
            KnowledgeSourceReference(
                KnowledgeSourceFamily.CONVERSATIONS,
                userMessage.id,
                conversationRevision(userMessage)
            ),
            KnowledgeSourceReference(
                KnowledgeSourceFamily.VAULT,
                "vault-note-1",
                "revision-1",
                vaultScope
            )
        )
        val seed = KnowledgeEntity(
            id = "graph-seed",
            type = KnowledgeEntityType.CONCEPT,
            name = "Cross-source graph seed",
            description = "Synthetic seed for retrieval evaluation.",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = KnowledgeProvenance(
                sourceType = KnowledgeSourceType.USER_CONFIRMED,
                capturedAtEpochMillis = 100
            )
        )
        val expanded = KnowledgeEntity(
            id = "graph-expanded",
            type = KnowledgeEntityType.CONCEPT,
            name = "Related context",
            description = "Related target references.",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = KnowledgeProvenance(
                sourceType = KnowledgeSourceType.USER_CONFIRMED,
                capturedAtEpochMillis = 100
            ),
            sourceReferences = references
        )
        val relationship = KnowledgeRelationship(
            id = "graph-edge",
            fromEntityId = seed.id,
            toEntityId = expanded.id,
            type = KnowledgeRelationshipType.RELATED_TO,
            status = KnowledgeRelationshipStatus.ACTIVE,
            provenance = KnowledgeProvenance(
                sourceType = KnowledgeSourceType.USER_CONFIRMED,
                capturedAtEpochMillis = 100
            ),
            recordedAtEpochMillis = 200,
            validFromEpochMillis = 100
        )
        val graphEntities = listOf(seed, expanded, knowledgeTarget)
        val graphRepository = object : KnowledgeGraphRepository by EmptyKnowledgeRepository() {
            override suspend fun recentEntities(limit: Int) = graphEntities.take(limit)
            override suspend fun getEntity(id: String) = graphEntities.firstOrNull { it.id == id }
            override suspend fun recentRelationships(limit: Int) = listOf(relationship).take(limit)
        }
        val memoryRepository = FakeMemoryRepository(memory)
        val resolver = resolver(
            memory = memoryRepository,
            vault = vault,
            projects = FakeProjectRepository(project, null, null),
            documents = FakeDocumentRepository(document),
            knowledge = graphRepository,
            conversations = FakeConversationRepository(listOf(conversationMessage))
        )
        val authorizedSources = setOf(
            RetrievalSource.MEMORY,
            RetrievalSource.KNOWLEDGE_GRAPH,
            RetrievalSource.PROJECTS,
            RetrievalSource.DOCUMENTS,
            RetrievalSource.CONVERSATIONS,
            RetrievalSource.VAULT
        )
        val emptyNativeProviders = (authorizedSources - RetrievalSource.KNOWLEDGE_GRAPH).map { source ->
            object : RetrievalProvider {
                override val source = source
                override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> = emptyList()
            }
        }
        val service = DefaultRetrievalService(
            listOf(KnowledgeGraphRetrievalProvider(graphRepository, resolver)) + emptyNativeProviders
        )

        val response = service.retrieve(
            RetrievalQuery(
                text = "cross-source graph",
                allowedSources = authorizedSources,
                limit = 30,
                perSourceLimit = 5
            )
        )
        val expectedTargets = mapOf(
            RetrievalSource.MEMORY to "memory:memory-target",
            RetrievalSource.KNOWLEDGE_GRAPH to "knowledge:entity:knowledge-target",
            RetrievalSource.PROJECTS to "project:project-target",
            RetrievalSource.DOCUMENTS to "document:document-target:passage:0",
            RetrievalSource.CONVERSATIONS to "conversation:conversation-target:message:message-target",
            RetrievalSource.VAULT to "vault:${VaultContentRevision.from("vault-note-1".toByteArray(Charsets.UTF_8))}"
        )

        expectedTargets.forEach { (source, evidenceId) ->
            val target = response.evidence.single { it.id == evidenceId }
            assertEquals(source, target.source)
            assertTrue(target.provenance.contains("linked from knowledge entity graph-expanded"))
        }
        assertTrue(response.evidence.any { it.id == "knowledge:relationship:graph-edge" })
        assertTrue(response.evidence.any { it.id == "knowledge:entity:graph-expanded" })
        assertEquals(
            authorizedSources,
            response.sourceOutcomes
                .filter { it.state == com.irminsul.codex.domain.retrieval.RetrievalSourceState.SEARCHED }
                .map { it.source }
                .toSet()
        )
    }

    @Test
    fun integrityFailureDuringGraphResolutionIsVisibleAndDoesNotSuppressOtherSources() = runBlocking {
        val seed = KnowledgeEntity(
            id = "integrity-seed",
            type = KnowledgeEntityType.CONCEPT,
            name = "Integrity graph seed",
            description = "Synthetic integrity test.",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = KnowledgeProvenance(
                sourceType = KnowledgeSourceType.USER_CONFIRMED,
                capturedAtEpochMillis = 100
            ),
            sourceReferences = listOf(
                KnowledgeSourceReference(KnowledgeSourceFamily.MEMORY, "memory-integrity", "1")
            )
        )
        val graphRepository = object : KnowledgeGraphRepository by EmptyKnowledgeRepository() {
            override suspend fun recentEntities(limit: Int) = listOf(seed).take(limit)
        }
        val memoryRepository = object : MemoryRepository by FakeMemoryRepository(null) {
            override suspend fun get(id: String): MemoryRecord? =
                throw SecurityException("private integrity detail")
        }
        val projectEvidence = RetrievalEvidence(
            id = "project:independent",
            source = RetrievalSource.PROJECTS,
            sourceRecordId = "independent",
            title = "Independent project",
            excerpt = "This source remains available.",
            method = RetrievalMethod.STRUCTURED,
            score = 0.9f,
            state = RetrievalEvidenceState.USER_CONFIRMED,
            provenance = "Synthetic independent source"
        )
        val emptyMemoryProvider = object : RetrievalProvider {
            override val source = RetrievalSource.MEMORY
            override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> = emptyList()
        }
        val projectProvider = object : RetrievalProvider {
            override val source = RetrievalSource.PROJECTS
            override suspend fun retrieve(query: RetrievalQuery) = listOf(projectEvidence)
        }
        val service = DefaultRetrievalService(
            listOf(
                emptyMemoryProvider,
                KnowledgeGraphRetrievalProvider(
                    graphRepository,
                    resolver(memoryRepository, knowledge = graphRepository)
                ),
                projectProvider
            )
        )

        val response = service.retrieve(
            RetrievalQuery(
                text = "integrity graph",
                allowedSources = setOf(
                    RetrievalSource.MEMORY,
                    RetrievalSource.KNOWLEDGE_GRAPH,
                    RetrievalSource.PROJECTS
                )
            )
        )
        val graphOutcome = response.sourceOutcomes.single {
            it.source == RetrievalSource.KNOWLEDGE_GRAPH
        }

        assertEquals(
            com.irminsul.codex.domain.retrieval.RetrievalSourceState.FAILED,
            graphOutcome.state
        )
        assertEquals("This source could not be searched.", graphOutcome.message)
        assertFalse(graphOutcome.message.orEmpty().contains("private integrity detail"))
        assertTrue(response.evidence.any { it.id == projectEvidence.id })
        assertFalse(response.evidence.any { it.source == RetrievalSource.MEMORY })
    }

    @Test(expected = CancellationException::class)
    fun cancellationDuringGraphResolutionPropagatesThroughSharedRetrieval() = runBlocking {
        val seed = KnowledgeEntity(
            id = "cancel-seed",
            type = KnowledgeEntityType.CONCEPT,
            name = "Cancellation graph seed",
            description = "Synthetic cancellation test.",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            provenance = KnowledgeProvenance(
                sourceType = KnowledgeSourceType.USER_CONFIRMED,
                capturedAtEpochMillis = 100
            ),
            sourceReferences = listOf(
                KnowledgeSourceReference(KnowledgeSourceFamily.MEMORY, "memory-cancel", "1")
            )
        )
        val graphRepository = object : KnowledgeGraphRepository by EmptyKnowledgeRepository() {
            override suspend fun recentEntities(limit: Int) = listOf(seed).take(limit)
        }
        val memoryRepository = object : MemoryRepository by FakeMemoryRepository(null) {
            override suspend fun get(id: String): MemoryRecord? =
                throw CancellationException("cancel graph resolution")
        }
        val emptyMemoryProvider = object : RetrievalProvider {
            override val source = RetrievalSource.MEMORY
            override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> = emptyList()
        }
        val service = DefaultRetrievalService(
            listOf(
                emptyMemoryProvider,
                KnowledgeGraphRetrievalProvider(
                    graphRepository,
                    resolver(memoryRepository, knowledge = graphRepository)
                )
            )
        )

        service.retrieve(
            RetrievalQuery(
                text = "cancellation graph",
                allowedSources = setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH)
            )
        )
        Unit
    }

    private fun resolver(
        memory: MemoryRepository,
        vault: VaultRepository = EmptyVaultRepository(),
        projects: ProjectRepository = FakeProjectRepository(null, null, null),
        documents: DocumentRepository = FakeDocumentRepository(null),
        knowledge: KnowledgeGraphRepository = EmptyKnowledgeRepository(),
        conversations: AssistantConversationRepository = EmptyConversationRepository()
    ) = KnowledgeGraphReferenceResolver(
        memoryRepository = memory,
        knowledgeRepository = knowledge,
        projectRepository = projects,
        documentRepository = documents,
        conversationRepository = conversations,
        vaultRepository = vault
    )

    private fun taskRevision(task: ProjectTask): String = fingerprint(
        listOf(
            task.id, task.projectId, task.parentTaskId, task.title, task.description,
            task.status.name, task.priority.name, task.dueAtEpochMillis,
            task.completedAtEpochMillis, task.createdAtEpochMillis, task.updatedAtEpochMillis
        )
    )

    private fun knowledgeRevision(entity: KnowledgeEntity): String {
        val fields = mutableListOf<Any?>(
            entity.id, entity.type.name, entity.name, entity.description,
            entity.createdAtEpochMillis, entity.updatedAtEpochMillis,
            entity.provenance.sourceType.name, entity.provenance.sourceId,
            entity.provenance.capturedAtEpochMillis, entity.provenance.confidence
        )
        entity.sourceReferences.sortedWith(
            compareBy<com.irminsul.codex.domain.knowledge.KnowledgeSourceReference>(
                { it.source.name },
                { it.recordId }
            )
        ).forEach { reference ->
            fields.addAll(listOf(reference.source.name, reference.recordId, reference.revision, reference.sourceScopeId))
        }
        return fingerprint(fields)
    }

    private fun conversationRevision(message: StoredAssistantMessage): String = fingerprint(
        listOf(message.id, message.role.name, message.text, message.createdAtEpochMillis, message.state.name)
    )

    private fun documentRevision(document: DocumentRecord): String {
        val fields = mutableListOf<Any?>(
            document.id, document.title, document.importedAtEpochMillis
        )
        document.passages.forEach { fields.addAll(listOf(it.ordinal, it.text)) }
        return fingerprint(fields)
    }

    private fun projectRevision(project: Project): String = fingerprint(
        listOf(project.id, project.name, project.description, project.status.name,
            project.createdAtEpochMillis, project.updatedAtEpochMillis)
    )

    private fun fingerprint(fields: Iterable<Any?>): String {
        val canonical = fields.joinToString("") { field ->
            val value = field?.toString().orEmpty()
            "${value.length}:$value;"
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun query(sources: Set<RetrievalSource>, includeUnverified: Boolean = false) = RetrievalQuery(
        text = "encrypted graph",
        allowedSources = sources,
        limit = 10,
        perSourceLimit = 5,
        includeUnverified = includeUnverified
    )

    private class FakeMemoryRepository(private val record: MemoryRecord?) : MemoryRepository {
        var getCalls = 0
        override suspend fun create(record: MemoryRecord) = Unit
        override suspend fun get(id: String): MemoryRecord? {
            getCalls++
            return record?.takeIf { it.id == id }
        }
        override suspend fun recent(limit: Int) = emptyList<MemoryRecord>()
        override suspend fun search(query: String, limit: Int) = emptyList<MemoryRecord>()
        override suspend fun exportAll() = emptyList<MemoryRecord>()
        override suspend fun importAll(records: List<MemoryRecord>) = Unit
        override suspend fun appendRevision(
            id: String,
            expectedRevision: Int,
            content: String,
            recordedAtEpochMillis: Long,
            provenance: MemoryProvenance
        ): MemoryRecord = error("Not used")
    }

    private class FakeKnowledgeRepository(
        private val entities: List<KnowledgeEntity>
    ) : KnowledgeGraphRepository by EmptyKnowledgeRepository() {
        constructor(entity: KnowledgeEntity) : this(listOf(entity))

        var getCalls = 0

        override suspend fun getEntity(id: String): KnowledgeEntity? {
            getCalls++
            return entities.firstOrNull { it.id == id }
        }
    }

    private class EmptyKnowledgeRepository : KnowledgeGraphRepository {
        override suspend fun createEntity(entity: KnowledgeEntity) = Unit
        override suspend fun updateEntity(entity: KnowledgeEntity) = Unit
        override suspend fun getEntity(id: String): KnowledgeEntity? = null
        override suspend fun recentEntities(limit: Int) = emptyList<KnowledgeEntity>()
        override suspend fun deleteEntity(id: String) = Unit
        override suspend fun createRelationship(relationship: KnowledgeRelationship) = Unit
        override suspend fun updateRelationship(relationship: KnowledgeRelationship) = Unit
        override suspend fun getRelationship(id: String): KnowledgeRelationship? = null
        override suspend fun relationshipsForEntity(entityId: String) = emptyList<KnowledgeRelationship>()
        override suspend fun relationshipsBetween(fromEntityId: String, toEntityId: String) =
            emptyList<KnowledgeRelationship>()
        override suspend fun recentRelationships(limit: Int) = emptyList<KnowledgeRelationship>()
        override suspend fun deleteRelationship(id: String) = Unit
    }

    private class FakeProjectRepository(
        private val project: Project?,
        private val task: ProjectTask?,
        private val parent: Project?
    ) : ProjectRepository {
        override suspend fun createProject(project: Project) = Unit
        override suspend fun updateProject(project: Project) = Unit
        override suspend fun getProject(id: String): Project? = listOfNotNull(project, parent).firstOrNull { it.id == id }
        override suspend fun recentProjects(limit: Int) = emptyList<Project>()
        override suspend fun deleteProject(id: String) = Unit
        override suspend fun createTask(task: ProjectTask) = Unit
        override suspend fun updateTask(task: ProjectTask) = Unit
        override suspend fun getTask(id: String): ProjectTask? = task?.takeIf { it.id == id }
        override suspend fun tasksForProject(projectId: String, limit: Int) = emptyList<ProjectTask>()
        override suspend fun deleteTask(id: String) = Unit
    }

    private class FakeDocumentRepository(private val document: DocumentRecord?) : DocumentRepository {
        override suspend fun save(document: DocumentRecord) = Unit
        override suspend fun get(id: String): DocumentRecord? = document?.takeIf { it.id == id }
        override suspend fun recent(limit: Int) = emptyList<DocumentRecord>()
        override suspend fun search(query: String, limit: Int) = emptyList<DocumentSearchResult>()
        override suspend fun delete(id: String) = Unit
    }

    private class EmptyConversationRepository : AssistantConversationRepository {
        override suspend fun create(title: String, createdAtEpochMillis: Long): StoredAssistantConversation =
            error("Not used")
        override suspend fun append(conversationId: String, message: StoredAssistantMessage) =
            error("Not used")
        override suspend fun updateMessageState(
            conversationId: String, messageId: String,
            state: StoredAssistantMessageState, updatedAtEpochMillis: Long
        ): StoredAssistantConversationDetail = error("Not used")
        override suspend fun finishTurn(
            conversationId: String, userMessageId: String,
            terminalMessages: List<StoredAssistantMessage>,
            userMessageState: StoredAssistantMessageState, finishedAtEpochMillis: Long
        ): StoredAssistantConversationDetail = error("Not used")
        override suspend fun list() = emptyList<StoredAssistantConversation>()
        override suspend fun get(conversationId: String): StoredAssistantConversationDetail? = null
        override suspend fun delete(conversationId: String) = Unit
    }

    private class FakeConversationRepository(
        private val messages: List<StoredAssistantConversationMessage>
    ) : AssistantConversationRepository {
        val lookups = mutableListOf<String>()
        override suspend fun create(title: String, createdAtEpochMillis: Long) = error("Not used")
        override suspend fun append(conversationId: String, message: StoredAssistantMessage) = error("Not used")
        override suspend fun updateMessageState(
            conversationId: String, messageId: String,
            state: StoredAssistantMessageState, updatedAtEpochMillis: Long
        ) = error("Not used")
        override suspend fun finishTurn(
            conversationId: String, userMessageId: String,
            terminalMessages: List<StoredAssistantMessage>,
            userMessageState: StoredAssistantMessageState, finishedAtEpochMillis: Long
        ) = error("Not used")
        override suspend fun list() = emptyList<StoredAssistantConversation>()
        override suspend fun findMessage(messageId: String): StoredAssistantConversationMessage? {
            lookups += messageId
            return messages.firstOrNull { it.message.id == messageId }
        }
        override suspend fun get(conversationId: String): StoredAssistantConversationDetail? = null
        override suspend fun delete(conversationId: String) = Unit
    }

    private class EmptyVaultRepository : VaultRepository {
        override suspend fun currentVault(): VaultLocation? = null
        override suspend fun selectVault(treeUri: String) = Unit
        override suspend fun clearVault() = Unit
        override suspend fun listMarkdownFiles() = emptyList<VaultFile>()
        override suspend fun listFolders(): List<VaultFolder> = emptyList()
        override suspend fun listAttachments() = emptyList<VaultAttachment>()
        override suspend fun readMarkdown(file: VaultFile): VaultNote = error("Not used")
        override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String) =
            error("Not used")
        override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile = error("Not used")
        override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile = error("Not used")
        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) = error("Not used")
    }

    private class FakeVaultRepository : VaultRepository {
        var reads = 0
        private val file = VaultFile("vault-note-1", "architecture.md", "Notes/architecture.md", 40, 100, false)
        override suspend fun currentVault() = VaultLocation("content://tree/root", "Vault", true, false)
        override suspend fun selectVault(treeUri: String) = Unit
        override suspend fun clearVault() = Unit
        override suspend fun listMarkdownFiles() = listOf(file)
        override suspend fun listFolders(): List<VaultFolder> = emptyList()
        override suspend fun listAttachments(): List<VaultAttachment> = emptyList()
        override suspend fun readMarkdown(file: VaultFile): VaultNote {
            reads++
            return VaultNote(file, "# Architecture\\nThe vault is local-first.", "revision-1")
        }
        override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String) =
            error("Not used")
        override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile = error("Not used")
        override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile = error("Not used")
        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) = error("Not used")
    }

    private object KnowledgeSourceReferenceFixture {
        fun memory(id: String, revision: String) =
            com.irminsul.codex.domain.knowledge.KnowledgeSourceReference(
                KnowledgeSourceFamily.MEMORY, id, revision
            )
    }
}
