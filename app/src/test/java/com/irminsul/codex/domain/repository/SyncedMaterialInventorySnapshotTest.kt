package com.irminsul.codex.domain.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SyncedMaterialInventorySnapshotTest {
    @Test
    fun acceptsMixedConfidenceMaterialQuantities() {
        val snapshot = SyncedMaterialInventorySnapshot(
            quantities = mapOf(
                "104319" to SyncedMaterialQuantity(120L, SyncedMaterialQuantity.Confidence.EXACT),
                "104320" to SyncedMaterialQuantity(45L, SyncedMaterialQuantity.Confidence.APPROXIMATE)
            ),
            retrievedAtEpochMillis = 1_800_000_000_000L
        )

        assertEquals(2, snapshot.quantities.size)
        assertEquals(
            SyncedMaterialQuantity.Confidence.APPROXIMATE,
            snapshot.quantities.getValue("104320").confidence
        )
    }

    @Test
    fun rejectsNegativeQuantities() {
        assertThrows(IllegalArgumentException::class.java) {
            SyncedMaterialQuantity(-1L, SyncedMaterialQuantity.Confidence.EXACT)
        }
    }

    @Test
    fun rejectsSnapshotsWithoutTimestampOrMaterials() {
        assertThrows(IllegalArgumentException::class.java) {
            SyncedMaterialInventorySnapshot(mapOf("104319" to SyncedMaterialQuantity(1L, SyncedMaterialQuantity.Confidence.EXACT)), 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SyncedMaterialInventorySnapshot(emptyMap(), 1_800_000_000_000L)
        }
    }
}
