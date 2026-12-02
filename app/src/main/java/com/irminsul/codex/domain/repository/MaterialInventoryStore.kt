package com.irminsul.codex.domain.repository

/**
 * A fully validated inventory snapshot inferred from HoYoLAB calculator data.
 * Quantities remain explicitly classified because the remote calculator does not
 * expose a documented direct inventory endpoint.
 */
data class SyncedMaterialInventorySnapshot(
    val quantities: Map<String, SyncedMaterialQuantity>,
    val retrievedAtEpochMillis: Long
) {
    init {
        require(retrievedAtEpochMillis > 0L) { "Inventory retrieval time must be positive." }
        require(quantities.isNotEmpty()) { "A synced inventory snapshot cannot be empty." }
        require(quantities.keys.all { it.isNotBlank() }) { "Inventory material IDs cannot be blank." }
    }
}

data class SyncedMaterialQuantity(
    val quantity: Long,
    val confidence: Confidence
) {
    init {
        require(quantity >= 0L) { "Inventory quantities cannot be negative." }
    }

    enum class Confidence { EXACT, APPROXIMATE }
}

/**
 * Persistence boundary for manual quantities and the last validated remote snapshot.
 * A successful target sync takes precedence over manually entered values for the same material.
 */
interface MaterialInventoryStore {
    fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long?
    fun saveOwnedQuantity(materialId: String, quantity: Long)

    fun getSyncedInventorySnapshot(): SyncedMaterialInventorySnapshot? = null

    /** Merges a validated target-only sync atomically; synced values override manual values for matching IDs. */
    fun replaceSyncedInventorySnapshot(snapshot: SyncedMaterialInventorySnapshot) = Unit
}
