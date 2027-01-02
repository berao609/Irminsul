package com.irminsul.codex.data.knowledge

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

@Dao
interface KnowledgeGraphDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntity(entity: KnowledgeEntityRecord)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntities(entities: List<KnowledgeEntityRecord>)

    @Update
    suspend fun updateEntity(entity: KnowledgeEntityRecord): Int

    @Query("SELECT * FROM knowledge_entities WHERE id = :id")
    suspend fun getEntity(id: String): KnowledgeEntityRecord?

    @Query(
        """
        SELECT * FROM knowledge_entities
        ORDER BY updatedAtEpochMillis DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getRecentEntities(limit: Int): List<KnowledgeEntityRecord>

    @Query("SELECT * FROM knowledge_entities ORDER BY updatedAtEpochMillis DESC, id ASC")
    suspend fun getAllEntities(): List<KnowledgeEntityRecord>

    @Query("SELECT * FROM knowledge_entities ORDER BY updatedAtEpochMillis DESC, id ASC LIMIT :limit OFFSET :offset")
    suspend fun getEntityPage(limit: Int, offset: Int): List<KnowledgeEntityRecord>

    @Query("SELECT * FROM knowledge_relationships ORDER BY recordedAtEpochMillis DESC, id ASC LIMIT :limit OFFSET :offset")
    suspend fun getRelationshipPage(limit: Int, offset: Int): List<KnowledgeRelationshipRecord>

    /** One Room read transaction spans both entity and edge pagination. */
    @Transaction
    suspend fun getGraphSnapshotPaged(
        pageSize: Int
    ): Pair<List<KnowledgeEntityRecord>, List<KnowledgeRelationshipRecord>> {
        require(pageSize in 1..200)
        val entities = mutableListOf<KnowledgeEntityRecord>()
        var entityOffset = 0
        while (true) {
            val page = getEntityPage(pageSize, entityOffset)
            entities.addAll(page)
            if (page.size < pageSize) break
            entityOffset += page.size
        }
        val relationships = mutableListOf<KnowledgeRelationshipRecord>()
        var relationshipOffset = 0
        while (true) {
            val page = getRelationshipPage(pageSize, relationshipOffset)
            relationships.addAll(page)
            if (page.size < pageSize) break
            relationshipOffset += page.size
        }
        return entities to relationships
    }

    @Query("DELETE FROM knowledge_entities WHERE id = :id")
    suspend fun deleteEntity(id: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRelationship(relationship: KnowledgeRelationshipRecord)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRelationships(relationships: List<KnowledgeRelationshipRecord>)

    @Update
    suspend fun updateRelationship(relationship: KnowledgeRelationshipRecord): Int

    @Query("SELECT * FROM knowledge_relationships WHERE id = :id")
    suspend fun getRelationship(id: String): KnowledgeRelationshipRecord?

    @Query(
        """
        SELECT * FROM knowledge_relationships
        WHERE fromEntityId = :entityId OR toEntityId = :entityId
        ORDER BY recordedAtEpochMillis DESC, id ASC
        """
    )
    suspend fun getRelationshipsForEntity(entityId: String): List<KnowledgeRelationshipRecord>

    @Query(
        """
        SELECT * FROM knowledge_relationships
        WHERE fromEntityId = :fromEntityId AND toEntityId = :toEntityId
        ORDER BY recordedAtEpochMillis DESC, id ASC
        """
    )
    suspend fun getRelationshipsBetween(
        fromEntityId: String,
        toEntityId: String
    ): List<KnowledgeRelationshipRecord>

    @Query("SELECT * FROM knowledge_relationships ORDER BY recordedAtEpochMillis DESC, id ASC LIMIT :limit")
    suspend fun getRecentRelationships(limit: Int): List<KnowledgeRelationshipRecord>

    @Query("DELETE FROM knowledge_relationships WHERE id = :id")
    suspend fun deleteRelationship(id: String): Int

    /** Insert endpoints and their assertions atomically; foreign keys reject dangling edges. */
    @Transaction
    suspend fun insertGraph(
        entities: List<KnowledgeEntityRecord>,
        relationships: List<KnowledgeRelationshipRecord>
    ) {
        if (entities.isNotEmpty()) insertEntities(entities)
        if (relationships.isNotEmpty()) insertRelationships(relationships)
    }

    @Transaction
    suspend fun insertEntityWithRelationships(
        entity: KnowledgeEntityRecord,
        relationships: List<KnowledgeRelationshipRecord>
    ) {
        insertEntity(entity)
        if (relationships.isNotEmpty()) insertRelationships(relationships)
    }
}
