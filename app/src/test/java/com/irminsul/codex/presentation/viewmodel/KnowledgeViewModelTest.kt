package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeEntityType
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeProvenance
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipStatus
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipType
import com.irminsul.codex.domain.knowledge.KnowledgeSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KnowledgeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeKnowledgeRepository
    private lateinit var viewModel: KnowledgeViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeKnowledgeRepository()
        viewModel = KnowledgeViewModel(repository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun searchIsCaseInsensitiveAndRequiresEveryTerm() = runTest(dispatcher) {
        advanceUntilIdle()
        repository.createEntity(entity("one", "Irminsul Codex", "Personal knowledge system"))
        repository.createEntity(entity("two", "Genshin Impact", "Game reference"))
        viewModel.refresh()
        advanceUntilIdle()

        viewModel.search("IR CODEX")
        assertEquals(listOf("one"), viewModel.uiState.value.visibleEntities.map { it.id })

        viewModel.search("irminsul missing")
        assertTrue(viewModel.uiState.value.visibleEntities.isEmpty())
    }

    @Test
    fun createsUserConfirmedEntityAndRefreshesList() = runTest(dispatcher) {
        advanceUntilIdle()
        viewModel.createEntity("A new concept", "A test description", KnowledgeEntityType.CONCEPT)
        advanceUntilIdle()

        val saved = repository.entities.single()
        assertEquals("A new concept", saved.name)
        assertEquals(KnowledgeEntityType.CONCEPT, saved.type)
        assertEquals(KnowledgeSourceType.USER_CONFIRMED, saved.provenance.sourceType)
        assertEquals(listOf(saved.id), viewModel.uiState.value.entities.map { it.id })
    }

    @Test
    fun relationshipIsDirectedAndUserConfirmed() = runTest(dispatcher) {
        val source = entity("source", "Source")
        val target = entity("target", "Target")
        repository.createEntity(source)
        repository.createEntity(target)
        advanceUntilIdle()

        viewModel.selectEntity(source.id)
        advanceUntilIdle()
        viewModel.createRelationship(target.id, KnowledgeRelationshipType.REFERENCES)
        advanceUntilIdle()

        val saved = repository.relationships.single()
        assertEquals(source.id, saved.fromEntityId)
        assertEquals(target.id, saved.toEntityId)
        assertEquals(KnowledgeSourceType.USER_CONFIRMED, saved.provenance.sourceType)
        assertEquals(listOf(saved.id), viewModel.uiState.value.selectedRelationships.map { it.id })
    }

    private fun entity(id: String, name: String, description: String? = null): KnowledgeEntity {
        val now = 100L
        return KnowledgeEntity(
            id = id,
            type = KnowledgeEntityType.OTHER,
            name = name,
            description = description,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
            provenance = KnowledgeProvenance(
                sourceType = KnowledgeSourceType.USER_CONFIRMED,
                sourceId = "test",
                capturedAtEpochMillis = now
            )
        )
    }

    private class FakeKnowledgeRepository : KnowledgeGraphRepository {
        val entities = mutableListOf<KnowledgeEntity>()
        val relationships = mutableListOf<KnowledgeRelationship>()

        override suspend fun createEntity(entity: KnowledgeEntity) { entities += entity }
        override suspend fun updateEntity(entity: KnowledgeEntity) {
            val index = entities.indexOfFirst { it.id == entity.id }
            require(index >= 0)
            entities[index] = entity
        }
        override suspend fun getEntity(id: String): KnowledgeEntity? = entities.firstOrNull { it.id == id }
        override suspend fun recentEntities(limit: Int): List<KnowledgeEntity> =
            entities.sortedByDescending { it.updatedAtEpochMillis }.take(limit)
        override suspend fun deleteEntity(id: String) {
            entities.removeAll { it.id == id }
            relationships.removeAll { it.fromEntityId == id || it.toEntityId == id }
        }
        override suspend fun createRelationship(relationship: KnowledgeRelationship) {
            require(entities.any { it.id == relationship.fromEntityId })
            require(entities.any { it.id == relationship.toEntityId })
            relationships += relationship
        }
        override suspend fun updateRelationship(relationship: KnowledgeRelationship) {
            val index = relationships.indexOfFirst { it.id == relationship.id }
            require(index >= 0)
            relationships[index] = relationship
        }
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
        override suspend fun recentRelationships(limit: Int): List<KnowledgeRelationship> =
            relationships.sortedByDescending { it.recordedAtEpochMillis }.take(limit)
        override suspend fun deleteRelationship(id: String) {
            relationships.removeAll { it.id == id }
        }
    }
}
