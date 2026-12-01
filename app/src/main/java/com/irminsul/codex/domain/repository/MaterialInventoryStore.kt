package com.irminsul.codex.domain.repository

/** Persistence boundary for the user's manually tracked owned material quantities. */
interface MaterialInventoryStore {
    fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long?
    fun saveOwnedQuantity(materialId: String, quantity: Long)
}
