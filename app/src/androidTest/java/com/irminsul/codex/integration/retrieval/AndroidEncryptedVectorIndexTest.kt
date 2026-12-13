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
        val index = AndroidEncryptedVectorIndex(context)
        val evidence = evidence()
        val record = VectorIndexRecord(evidence, "revision-1", EmbeddingVector("embed-v1", listOf(1f, 0f)))
        kotlinx.coroutines.runBlocking {
            index.replaceSourceSnapshot(RetrievalSource.MEMORY, "embed-v1", listOf(record))
        }
        val files = context.noBackupFilesDir.resolve("semantic-vector-index").listFiles().orEmpty()
        assertEquals(1, files.size)
        val bytes = files.single().readBytes()
        assertFalse(String(bytes, Charsets.UTF_8).contains("private excerpt"))
        val reopened = AndroidEncryptedVectorIndex(context)
        val result = kotlinx.coroutines.runBlocking {
            reopened.search(VectorSearchRequest(
                EmbeddingVector("embed-v1", listOf(1f, 0f)), "embed-v1",
                setOf(RetrievalSource.MEMORY), 10
            ))
        }
        assertEquals(listOf(evidence.id), result.map { it.id })
        val denied = kotlinx.coroutines.runBlocking {
            reopened.search(VectorSearchRequest(
                EmbeddingVector("embed-v1", listOf(1f, 0f)), "embed-v1",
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
        val index = AndroidEncryptedVectorIndex(ApplicationProvider.getApplicationContext())
        kotlinx.coroutines.runBlocking {
            index.replaceSourceSnapshot(RetrievalSource.MEMORY, "model-a",
                listOf(VectorIndexRecord(evidence(), "rev", EmbeddingVector("model-a", listOf(1f, 0f)))))
            index.replaceSourceSnapshot(RetrievalSource.DOCUMENTS, "model-a",
                listOf(VectorIndexRecord(evidence().copy(id="doc-1", source=RetrievalSource.DOCUMENTS), "rev", EmbeddingVector("model-a", listOf(1f, 0f)))))
            index.removeSource(RetrievalSource.MEMORY, "model-a")
            assertEquals(1, ApplicationProvider.getApplicationContext<Context>()
                .noBackupFilesDir.resolve("semantic-vector-index").listFiles().orEmpty().size)
        }
    }

    private fun evidence() = RetrievalEvidence(
        id="memory-1", source=RetrievalSource.MEMORY, sourceRecordId="record-1",
        title="Private title", excerpt="private excerpt", method=RetrievalMethod.LEXICAL,
        score=0.7f, state=RetrievalEvidenceState.USER_CONFIRMED,
        capturedAt=Instant.parse("2026-12-01T00:00:00Z"), provenance="local memory"
    )
}
