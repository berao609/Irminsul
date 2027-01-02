package com.irminsul.codex.integration.knowledge

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeEntityType
import com.irminsul.codex.domain.knowledge.KnowledgeProvenance
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipStatus
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipType
import com.irminsul.codex.domain.knowledge.KnowledgeSourceType
import com.irminsul.codex.domain.knowledge.KnowledgeSourceFamily
import com.irminsul.codex.domain.knowledge.KnowledgeSourceReference
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.integration.security.KnowledgeGraphCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import java.nio.charset.StandardCharsets

class KnowledgeGraphRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var cipher: KnowledgeGraphCipher
    private lateinit var repository: RoomKnowledgeGraphRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java).build()
        cipher = KnowledgeGraphCipher(context)
        repository = RoomKnowledgeGraphRepository(database.knowledgeGraphDao(), cipher)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun entityAndRelationshipRoundTripKeepsSensitivePayloadEncrypted(): Unit = runBlocking {
        val source = entity("source", "Private project")
        val target = entity("target", "Internal organization")
        repository.createEntity(source)
        repository.createEntity(target)

        val edge = relationship("edge", "source", "target")
        repository.createRelationship(edge)

        val storedEntity = database.knowledgeGraphDao().getEntity(source.id)!!
        val storedEdge = database.knowledgeGraphDao().getRelationship(edge.id)!!
        assertFalse(storedEntity.encryptedPayload.contains(source.name))
        assertFalse(storedEntity.encryptedPayload.contains(source.description.orEmpty()))
        assertFalse(storedEdge.encryptedPayload.contains(edge.type.name))
        assertFalse(storedEdge.encryptedPayload.contains(edge.provenance.sourceId.orEmpty()))

        assertEquals(source, repository.getEntity(source.id))
        assertEquals(edge, repository.getRelationship(edge.id))
        assertEquals(listOf(edge), repository.relationshipsBetween("source", "target"))
        assertEquals(emptyList<KnowledgeRelationship>(), repository.relationshipsBetween("target", "source"))
    }

    @Test
    fun semanticSnapshotPagesAllEntitiesAndRelationshipsInOneConsistentRead() = runBlocking {
        val entities = (0..205).map { entity("page-entity-$it", "Entity $it") }
        entities.forEach { repository.createEntity(it) }
        val edges = (0 until 205).map { relationship("page-edge-$it", entities[it].id, entities[it + 1].id) }
        edges.forEach { repository.createRelationship(it) }

        val (pagedEntities, pagedEdges) = repository.allForSemanticIndex(pageSize = 31)

        assertEquals(206, pagedEntities.size)
        assertEquals(205, pagedEdges.size)
        assertEquals(entities.map { it.id }.toSet(), pagedEntities.map { it.id }.toSet())
        assertEquals(edges.map { it.id }.toSet(), pagedEdges.map { it.id }.toSet())
    }

    @Test
    fun crossSourceReferencesRoundTripInsideAuthenticatedEncryptedPayload() = runBlocking {
        val linked = entity("linked-entity", "Private decision").copy(
            sourceReferences = listOf(
                KnowledgeSourceReference(
                    source = KnowledgeSourceFamily.DOCUMENTS,
                    recordId = "private-document-record-42",
                    revision = "revision-7"
                ),
                KnowledgeSourceReference(
                    source = KnowledgeSourceFamily.VAULT,
                    recordId = "private-vault-note",
                    revision = "sha256:private-revision",
                    sourceScopeId = VaultContentRevision.from("content://tree/root".toByteArray(Charsets.UTF_8))
                )
            )
        )

        repository.createEntity(linked)

        val stored = database.knowledgeGraphDao().getEntity(linked.id)!!
        assertFalse(stored.encryptedPayload.contains("private-document-record-42"))
        assertFalse(stored.encryptedPayload.contains("private-vault-note"))
        assertFalse(stored.encryptedPayload.contains("revision-7"))
        assertEquals(linked, repository.getEntity(linked.id))
    }

    @Test
    fun legacyVersionOneEntityPayloadRemainsReadable() = runBlocking {
        // Create the existing app-scoped key through the production cipher.
        cipher.encryptEntity(entity("key-bootstrap", "Bootstrap"))
        val legacyId = "legacy-entity"
        val legacyPayload = """
            {
              "payloadVersion": 1,
              "type": "PROJECT",
              "name": "Legacy project",
              "description": "Created before graph source references",
              "createdAtEpochMillis": 50,
              "updatedAtEpochMillis": 100,
              "provenance": {
                "sourceType": "USER_CONFIRMED",
                "sourceId": "legacy-source",
                "capturedAtEpochMillis": 100,
                "confidence": 1.0
              }
            }
        """.trimIndent()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey(KnowledgeGraphCipher.KEY_ALIAS, null)
        val encryptor = Cipher.getInstance("AES/GCM/NoPadding")
        encryptor.init(Cipher.ENCRYPT_MODE, key)
        val associatedData = listOf(
            ApplicationProvider.getApplicationContext<Context>().packageName,
            "knowledge-entity",
            legacyId
        ).joinToString("\u0000").toByteArray(StandardCharsets.UTF_8)
        encryptor.updateAAD(associatedData)
        val encrypted = encryptor.doFinal(legacyPayload.toByteArray(StandardCharsets.UTF_8))
        val legacyCiphertext = "v1:" + Base64.encodeToString(
            encryptor.iv + encrypted,
            Base64.NO_WRAP
        )

        val decoded = cipher.decryptEntity(legacyId, 100, legacyCiphertext)

        assertEquals("Legacy project", decoded.name)
        assertEquals(emptyList<com.irminsul.codex.domain.knowledge.KnowledgeSourceReference>(), decoded.sourceReferences)
    }

    @Test
    fun entityUpdateReencryptsAndPreservesStableIdentity(): Unit = runBlocking {
        val original = entity("stable-id", "Original name")
        repository.createEntity(original)
        val updated = original.copy(
            name = "Updated name",
            updatedAtEpochMillis = 300,
            description = "Revised description"
        )

        repository.updateEntity(updated)

        assertEquals(updated, repository.getEntity("stable-id"))
        assertEquals(null, repository.getEntity("renamed-id"))
    }

    @Test
    fun relationshipRequiresExistingEndpoints(): Unit = runBlocking {
        repository.createEntity(entity("source", "Source"))

        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { repository.createRelationship(relationship("orphan", "source", "missing")) }
        }
    }

    @Test
    fun tamperedCiphertextIsRejected(): Unit = runBlocking {
        val original = entity("tamper-target", "Authenticated name")
        repository.createEntity(original)
        val record = database.knowledgeGraphDao().getEntity(original.id)!!
        val bytes = Base64.decode(record.encryptedPayload.removePrefix("v1:"), Base64.NO_WRAP)
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        val tampered = record.copy(
            encryptedPayload = "v1:" + Base64.encodeToString(bytes, Base64.NO_WRAP)
        )
        database.knowledgeGraphDao().updateEntity(tampered)

        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.getEntity(original.id) }
        }
    }

    @Test
    fun encryptedPayloadCannotBeMovedToAnotherEntityId(): Unit = runBlocking {
        val original = entity("bound-id", "Bound name")
        repository.createEntity(original)
        val record = database.knowledgeGraphDao().getEntity(original.id)!!
        database.knowledgeGraphDao().insertEntity(record.copy(id = "different-id"))

        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.getEntity("different-id") }
        }
    }

    @Test
    fun indexedTimestampCannotBeChangedWithoutDetection(): Unit = runBlocking {
        val original = entity("timestamp-bound", "Timestamp name")
        repository.createEntity(original)
        val record = database.knowledgeGraphDao().getEntity(original.id)!!
        database.knowledgeGraphDao().updateEntity(record.copy(updatedAtEpochMillis = 999))

        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.getEntity(original.id) }
        }
    }

    @Test
    fun deletingEntityCascadesRelationshipAndRepositoryReadsEmptyResult(): Unit = runBlocking {
        repository.createEntity(entity("source", "Source"))
        repository.createEntity(entity("target", "Target"))
        repository.createRelationship(relationship("edge", "source", "target"))

        repository.deleteEntity("source")

        assertEquals(null, repository.getRelationship("edge"))
        assertEquals(emptyList<KnowledgeRelationship>(), repository.relationshipsForEntity("target"))
    }


    @Test
    fun relationshipCiphertextCannotBeMovedToDifferentEndpoints(): Unit = runBlocking {
        repository.createEntity(entity("source", "Source"))
        repository.createEntity(entity("target", "Target"))
        val edge = relationship("bound-edge", "source", "target")
        repository.createRelationship(edge)
        val record = database.knowledgeGraphDao().getRelationship(edge.id)!!
        database.knowledgeGraphDao().updateRelationship(
            record.copy(fromEntityId = "target", toEntityId = "source")
        )

        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.getRelationship(edge.id) }
        }
    }

    private fun provenance(sourceId: String = "conversation-1") = KnowledgeProvenance(
        sourceType = KnowledgeSourceType.USER_CONFIRMED,
        sourceId = sourceId,
        capturedAtEpochMillis = 100,
        confidence = 1f
    )

    private fun entity(id: String, name: String) = KnowledgeEntity(
        id = id,
        type = KnowledgeEntityType.PROJECT,
        name = name,
        description = "Confidential description for " + id,
        createdAtEpochMillis = 50,
        updatedAtEpochMillis = 100,
        provenance = provenance()
    )

    private fun relationship(id: String, from: String, to: String) = KnowledgeRelationship(
        id = id,
        fromEntityId = from,
        toEntityId = to,
        type = KnowledgeRelationshipType.WORKS_ON,
        status = KnowledgeRelationshipStatus.ACTIVE,
        provenance = provenance("private-source-reference"),
        recordedAtEpochMillis = 200,
        validFromEpochMillis = 150,
        validUntilEpochMillis = 300
    )
}
