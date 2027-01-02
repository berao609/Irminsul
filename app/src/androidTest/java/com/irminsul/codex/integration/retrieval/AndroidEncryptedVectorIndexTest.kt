package com.irminsul.codex.integration.retrieval

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.retrieval.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedVectorIndexTest {
    @Test fun encryptedSnapshotSurvivesRecreationAndRespectsSourceAndModelScopes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearIndex(context)
        val index = AndroidEncryptedVectorIndex(context)
        val modelId = "embed-v1-${System.nanoTime()}"
        val evidence = evidence()
        val record = VectorIndexRecord(evidence, "revision-1", EmbeddingVector(modelId, listOf(1f, 0f)))
        kotlinx.coroutines.runBlocking {
            index.replaceSourceSnapshot(RetrievalSource.MEMORY, modelId, listOf(record))
        }
        val files = context.noBackupFilesDir.resolve("semantic-vector-index").listFiles().orEmpty()
        assertEquals(2, files.size) // One encrypted chunk and one encrypted active-generation manifest.
        files.forEach { file ->
            assertFalse(String(file.readBytes(), Charsets.UTF_8).contains("private excerpt"))
        }
        val reopened = AndroidEncryptedVectorIndex(context)
        val result = kotlinx.coroutines.runBlocking {
            reopened.search(VectorSearchRequest(
                EmbeddingVector(modelId, listOf(1f, 0f)), modelId,
                setOf(RetrievalSource.MEMORY), 10
            ))
        }
        assertEquals(listOf(evidence.id), result.map { it.id })
        val denied = kotlinx.coroutines.runBlocking {
            reopened.search(VectorSearchRequest(
                EmbeddingVector(modelId, listOf(1f, 0f)), modelId,
                setOf(RetrievalSource.DOCUMENTS), 10
            ))
        }
        assertTrue(denied.isEmpty())
        val wrongModel = kotlinx.coroutines.runBlocking {
            reopened.search(VectorSearchRequest(
                EmbeddingVector("embed-v2", listOf(1f, 0f)), "embed-v2",
                setOf(RetrievalSource.MEMORY), 10
            ))
        }
        assertTrue(wrongModel.isEmpty())
    }

    @Test fun emptyReplacementAndRemovalDeleteOnlyTheSelectedSnapshot() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearIndex(context)
        val index = AndroidEncryptedVectorIndex(context)
        val modelId = "model-a-${System.nanoTime()}"
        kotlinx.coroutines.runBlocking {
            index.replaceSourceSnapshot(RetrievalSource.MEMORY, modelId,
                listOf(VectorIndexRecord(evidence(), "rev", EmbeddingVector(modelId, listOf(1f, 0f)))))
            index.replaceSourceSnapshot(RetrievalSource.DOCUMENTS, modelId,
                listOf(VectorIndexRecord(evidence().copy(id="doc-1", source=RetrievalSource.DOCUMENTS), "rev", EmbeddingVector(modelId, listOf(1f, 0f)))))
            index.removeSource(RetrievalSource.MEMORY, modelId)
            assertTrue(index.readSourceSnapshot(RetrievalSource.MEMORY, modelId).isEmpty())
            assertEquals(1, index.readSourceSnapshot(RetrievalSource.DOCUMENTS, modelId).size)
        }
    }

    @Test fun multiRecordSnapshotChunksAndReopensWithoutChangingItsAuthenticatedFormat() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearIndex(context)
        val modelId = "stream-model-${System.nanoTime()}"
        val records = (0 until 128).map { position ->
            val item = evidence().copy(
                id = "memory-$position",
                sourceRecordId = "record-$position",
                title = "Private title $position",
                excerpt = "private excerpt $position"
            )
            VectorIndexRecord(item, "revision-$position", EmbeddingVector(modelId, listOf(1f, position / 128f + 0.01f)))
        }
        kotlinx.coroutines.runBlocking {
            AndroidEncryptedVectorIndex(context, maxEntries = 256)
                .replaceSourceSnapshot(RetrievalSource.MEMORY, modelId, records)
            val reopened = AndroidEncryptedVectorIndex(context, maxEntries = 256)
                .readSourceSnapshot(RetrievalSource.MEMORY, modelId)
            assertEquals(records, reopened)
        }
    }


    @Test fun stagedGenerationRemainsInvisibleUntilCommitAndAbortPreservesActiveSnapshot() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearIndex(context)
        val index = AndroidEncryptedVectorIndex(context, maxEntries = 256)
        val modelId = "staged-model-${System.nanoTime()}"
        val original = VectorIndexRecord(evidence(), "revision-1", EmbeddingVector(modelId, listOf(1f, 0f)))
        val replacementEvidence = evidence().copy(id = "memory-replacement", sourceRecordId = "record-replacement")
        val replacement = VectorIndexRecord(replacementEvidence, "revision-2", EmbeddingVector(modelId, listOf(0f, 1f)))
        kotlinx.coroutines.runBlocking {
            index.replaceSourceSnapshot(RetrievalSource.MEMORY, modelId, listOf(original))
            val aborted = index.beginSourceSnapshot(RetrievalSource.MEMORY, modelId)
            index.appendSourceSnapshot(aborted, listOf(replacement))
            assertEquals(listOf(original), index.readSourceSnapshot(RetrievalSource.MEMORY, modelId))
            index.abortSourceSnapshot(aborted)
            assertEquals(listOf(original), index.readSourceSnapshot(RetrievalSource.MEMORY, modelId))

            val committed = index.beginSourceSnapshot(RetrievalSource.MEMORY, modelId)
            index.appendSourceSnapshot(committed, listOf(replacement))
            assertEquals(listOf(original), index.readSourceSnapshot(RetrievalSource.MEMORY, modelId))
            index.commitSourceSnapshot(committed)
            assertEquals(listOf(replacement), index.readSourceSnapshot(RetrievalSource.MEMORY, modelId))
        }
    }

    @Test fun clearingAllSnapshotsRemovesEveryModelSourceAndUncommittedStage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearIndex(context)
        val index = AndroidEncryptedVectorIndex(context)
        val firstModel = "purge-a-${System.nanoTime()}"
        val secondModel = "purge-b-${System.nanoTime()}"
        kotlinx.coroutines.runBlocking {
            index.replaceSourceSnapshot(RetrievalSource.MEMORY, firstModel,
                listOf(VectorIndexRecord(evidence(), "rev-a", EmbeddingVector(firstModel, listOf(1f, 0f)))))
            index.replaceSourceSnapshot(RetrievalSource.DOCUMENTS, secondModel,
                listOf(VectorIndexRecord(evidence().copy(id = "doc-purge", source = RetrievalSource.DOCUMENTS),
                    "rev-b", EmbeddingVector(secondModel, listOf(1f, 0f)))))
            index.beginSourceSnapshot(RetrievalSource.VAULT, firstModel)
            val usageBeforeClear = index.usage()
            assertTrue(usageBeforeClear.encryptedBytes > 0)
            assertEquals(2, usageBeforeClear.activeSnapshots)
            assertEquals(1, usageBeforeClear.stagedSnapshots)
            index.clearAllSnapshots()
            assertEquals(SemanticIndexUsage(), index.usage())
            assertTrue(index.readSourceSnapshot(RetrievalSource.MEMORY, firstModel).isEmpty())
            assertTrue(index.readSourceSnapshot(RetrievalSource.DOCUMENTS, secondModel).isEmpty())
            assertTrue(context.noBackupFilesDir.resolve("semantic-vector-index").listFiles().orEmpty().isEmpty())
        }
    }

    @Test fun stagedChunksRejectCrossSourceAndCrossModelRecords() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearIndex(context)
        val index = AndroidEncryptedVectorIndex(context)
        val modelId = "scope-model-${System.nanoTime()}"
        kotlinx.coroutines.runBlocking {
            val staging = index.beginSourceSnapshot(RetrievalSource.MEMORY, modelId)
            val wrongSource = VectorIndexRecord(
                evidence().copy(source = RetrievalSource.DOCUMENTS),
                "revision",
                EmbeddingVector(modelId, listOf(1f, 0f))
            )
            assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { index.appendSourceSnapshot(staging, listOf(wrongSource)) }
            }
            val wrongModel = VectorIndexRecord(
                evidence(),
                "revision",
                EmbeddingVector("different-model", listOf(1f, 0f))
            )
            assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { index.appendSourceSnapshot(staging, listOf(wrongModel)) }
            }
            index.abortSourceSnapshot(staging)
        }
    }

    private fun clearIndex(context: Context) {
        context.noBackupFilesDir.resolve("semantic-vector-index").listFiles().orEmpty().forEach { it.delete() }
    }

    private fun evidence() = RetrievalEvidence(
        id="memory-1", source=RetrievalSource.MEMORY, sourceRecordId="record-1",
        title="Private title", excerpt="private excerpt", method=RetrievalMethod.LEXICAL,
        score=0.7f, state=RetrievalEvidenceState.USER_CONFIRMED,
        capturedAt=Instant.parse("2026-12-01T00:00:00Z"), provenance="local memory"
    )
}
