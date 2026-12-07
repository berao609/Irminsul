package com.irminsul.codex.data.knowledge

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class KnowledgeGraphDaoTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var dao: KnowledgeGraphDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            IrminsulDatabase::class.java
        ).build()
        dao = database.knowledgeGraphDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun relationshipRequiresBothEntityEndpoints() = runBlocking {
        dao.insertEntity(entity("source"))

        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { dao.insertRelationship(relationship("edge", "source", "missing")) }
        }

        assertNull(dao.getRelationship("edge"))
    }

    @Test
    fun deletingEntityCascadesItsRelationships() = runBlocking {
        dao.insertEntities(listOf(entity("source"), entity("target")))
        dao.insertRelationship(relationship("edge", "source", "target"))

        assertEquals(1, dao.deleteEntity("source"))
        assertNull(dao.getRelationship("edge"))
        assertEquals(emptyList<KnowledgeRelationshipRecord>(), dao.getRelationshipsForEntity("target"))
    }

    @Test
    fun graphInsertIsAtomicWhenAnyRelationshipHasMissingEndpoint() = runBlocking {
        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking {
                dao.insertGraph(
                    entities = listOf(entity("new-source")),
                    relationships = listOf(relationship("bad-edge", "new-source", "missing"))
                )
            }
        }

        assertNull(dao.getEntity("new-source"))
        assertNull(dao.getRelationship("bad-edge"))
    }

    @Test
    fun adjacencyQueriesAreDirectedAndReturnIncidentEdges() = runBlocking {
        dao.insertEntities(listOf(entity("a"), entity("b"), entity("c")))
        dao.insertRelationships(
            listOf(
                relationship("a-to-b", "a", "b", recordedAt = 10),
                relationship("b-to-a", "b", "a", recordedAt = 20),
                relationship("b-to-c", "b", "c", recordedAt = 30)
            )
        )

        assertEquals(
            listOf("a-to-b"),
            dao.getRelationshipsBetween("a", "b").map { it.id }
        )
        assertEquals(
            listOf("b-to-a", "a-to-b"),
            dao.getRelationshipsForEntity("a").map { it.id }
        )
        assertEquals(
            listOf("b-to-c", "b-to-a", "a-to-b"),
            dao.getRecentRelationships(10).map { it.id }
        )
    }

    private fun entity(id: String) = KnowledgeEntityRecord(
        id = id,
        updatedAtEpochMillis = 100,
        encryptedPayload = "ciphertext:$id"
    )

    private fun relationship(
        id: String,
        from: String,
        to: String,
        recordedAt: Long = 100
    ) = KnowledgeRelationshipRecord(
        id = id,
        fromEntityId = from,
        toEntityId = to,
        recordedAtEpochMillis = recordedAt,
        validFromEpochMillis = 0,
        validUntilEpochMillis = null,
        encryptedPayload = "ciphertext:$id"
    )
}
