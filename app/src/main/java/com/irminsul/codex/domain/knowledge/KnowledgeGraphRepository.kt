package com.irminsul.codex.domain.knowledge

interface KnowledgeGraphRepository {
    suspend fun createEntity(entity: KnowledgeEntity)

    suspend fun updateEntity(entity: KnowledgeEntity)

    suspend fun getEntity(id: String): KnowledgeEntity?

    suspend fun recentEntities(limit: Int = DEFAULT_PAGE_SIZE): List<KnowledgeEntity>

    suspend fun deleteEntity(id: String)

    suspend fun createRelationship(relationship: KnowledgeRelationship)

    suspend fun updateRelationship(relationship: KnowledgeRelationship)

    suspend fun getRelationship(id: String): KnowledgeRelationship?

    suspend fun relationshipsForEntity(entityId: String): List<KnowledgeRelationship>

    /** Returns only edges directed from [fromEntityId] to [toEntityId]. */
    suspend fun relationshipsBetween(
        fromEntityId: String,
        toEntityId: String
    ): List<KnowledgeRelationship>

    suspend fun recentRelationships(limit: Int = DEFAULT_PAGE_SIZE): List<KnowledgeRelationship>

    /** Complete, consistent graph snapshot for derived indexing. */
    suspend fun allForSemanticIndex(
        pageSize: Int = MAX_PAGE_SIZE
    ): Pair<List<KnowledgeEntity>, List<KnowledgeRelationship>> {
        require(pageSize in 1..MAX_PAGE_SIZE)
        val entities = recentEntities(pageSize)
        val relationships = recentRelationships(pageSize)
        check(entities.size < pageSize && relationships.size < pageSize) {
            "Knowledge graph implementation does not support complete paged scans."
        }
        return entities to relationships
    }

    suspend fun deleteRelationship(id: String)

    companion object {
        const val DEFAULT_PAGE_SIZE = 50
        const val MAX_PAGE_SIZE = 200
    }
}

class KnowledgeEntityNotFoundException(id: String) :
    IllegalArgumentException("Knowledge entity '$id' does not exist.")

class KnowledgeRelationshipNotFoundException(id: String) :
    IllegalArgumentException("Knowledge relationship '$id' does not exist.")
