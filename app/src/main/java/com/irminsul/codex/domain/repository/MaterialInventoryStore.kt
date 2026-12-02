package com.irminsul.codex.domain.repository

/** Persistence boundary for locally entered material quantities. */
interface MaterialInventoryStore {
    fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long?
    fun saveOwnedQuantity(materialId: String, quantity: Long)
}
