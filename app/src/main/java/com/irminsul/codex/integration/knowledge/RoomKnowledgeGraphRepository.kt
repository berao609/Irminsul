package com.irminsul.codex.integration.knowledge

import com.irminsul.codex.data.knowledge.KnowledgeEntityRecord
import com.irminsul.codex.data.knowledge.KnowledgeGraphDao
import com.irminsul.codex.data.knowledge.KnowledgeRelationshipRecord
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.integration.security.KnowledgeGraphCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoomKnowledgeGraphRepository(
    private val knowledgeDao: KnowledgeGraphDao,
    private val knowledgeCipher: KnowledgeGraphCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : KnowledgeGraphRepository {

    override suspend fun createEntity(entity: KnowledgeEntity) = withContext(ioDispatcher) {
        knowledgeDao.insertEntity(entity.toRecord(knowledgeCipher))
    }

    override suspend fun updateEntity(entity: KnowledgeEntity) = withContext(ioDispatcher) {
        check(knowledgeDao.updateEntity(entity.toRecord(knowledgeCipher)) == 1) {
            "Knowledge entity '" + entity.id + "' no longer exists."
        }
    }

    override suspend fun getEntity(id: String): KnowledgeEntity? = withContext(ioDispatcher) {
        knowledgeDao.getEntity(id)?.toDomain(knowledgeCipher)
    }

    override suspend fun recentEntities(limit: Int): List<KnowledgeEntity> = withContext(ioDispatcher) {
        require(limit in 1..KnowledgeGraphRepository.MAX_PAGE_SIZE) {
            "Page size must be between 1 and " + KnowledgeGraphRepository.MAX_PAGE_SIZE + "."
        }
        knowledgeDao.getRecentEntities(limit).map { it.toDomain(knowledgeCipher) }
    }

    override suspend fun deleteEntity(id: String): Unit = withContext(ioDispatcher) {
        knowledgeDao.deleteEntity(id)
        Unit
    }

    override suspend fun createRelationship(relationship: KnowledgeRelationship) =
        withContext(ioDispatcher) {
            knowledgeDao.insertRelationship(relationship.toRecord(knowledgeCipher))
        }

    override suspend fun updateRelationship(relationship: KnowledgeRelationship) =
        withContext(ioDispatcher) {
            check(knowledgeDao.updateRelationship(relationship.toRecord(knowledgeCipher)) == 1) {
                "Knowledge relationship '" + relationship.id + "' no longer exists."
            }
        }

    override suspend fun getRelationship(id: String): KnowledgeRelationship? =
        withContext(ioDispatcher) {
            knowledgeDao.getRelationship(id)?.toDomain(knowledgeCipher)
        }

    override suspend fun relationshipsForEntity(entityId: String): List<KnowledgeRelationship> =
        withContext(ioDispatcher) {
            knowledgeDao.getRelationshipsForEntity(entityId).map { it.toDomain(knowledgeCipher) }
        }

    override suspend fun relationshipsBetween(
        fromEntityId: String,
        toEntityId: String
    ): List<KnowledgeRelationship> = withContext(ioDispatcher) {
        knowledgeDao.getRelationshipsBetween(fromEntityId, toEntityId)
            .map { it.toDomain(knowledgeCipher) }
    }

    override suspend fun recentRelationships(limit: Int): List<KnowledgeRelationship> =
        withContext(ioDispatcher) {
            require(limit in 1..KnowledgeGraphRepository.MAX_PAGE_SIZE) {
                "Page size must be between 1 and " + KnowledgeGraphRepository.MAX_PAGE_SIZE + "."
            }
            knowledgeDao.getRecentRelationships(limit).map { it.toDomain(knowledgeCipher) }
        }

    override suspend fun allForSemanticIndex(
        pageSize: Int
    ): Pair<List<KnowledgeEntity>, List<KnowledgeRelationship>> = withContext(ioDispatcher) {
        require(pageSize in 1..KnowledgeGraphRepository.MAX_PAGE_SIZE)
        val (entities, relationships) = knowledgeDao.getGraphSnapshotPaged(pageSize)
        entities.map { it.toDomain(knowledgeCipher) } to
            relationships.map { it.toDomain(knowledgeCipher) }
    }

    override suspend fun deleteRelationship(id: String): Unit = withContext(ioDispatcher) {
        knowledgeDao.deleteRelationship(id)
        Unit
    }
}

private fun KnowledgeEntity.toRecord(cipher: KnowledgeGraphCipher) = KnowledgeEntityRecord(
    id = id,
    updatedAtEpochMillis = updatedAtEpochMillis,
    encryptedPayload = cipher.encryptEntity(this)
)

private fun KnowledgeEntityRecord.toDomain(cipher: KnowledgeGraphCipher): KnowledgeEntity =
    cipher.decryptEntity(id, updatedAtEpochMillis, encryptedPayload)

private fun KnowledgeRelationship.toRecord(cipher: KnowledgeGraphCipher) =
    KnowledgeRelationshipRecord(
        id = id,
        fromEntityId = fromEntityId,
        toEntityId = toEntityId,
        recordedAtEpochMillis = recordedAtEpochMillis,
        validFromEpochMillis = validFromEpochMillis,
        validUntilEpochMillis = validUntilEpochMillis,
        encryptedPayload = cipher.encryptRelationship(this)
    )

private fun KnowledgeRelationshipRecord.toDomain(cipher: KnowledgeGraphCipher): KnowledgeRelationship =
    cipher.decryptRelationship(this)
