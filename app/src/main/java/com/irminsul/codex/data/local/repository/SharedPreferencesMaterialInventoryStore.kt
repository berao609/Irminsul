package com.irminsul.codex.data.local.repository

import android.content.SharedPreferences
import com.irminsul.codex.domain.repository.MaterialInventoryStore

/** Keeps existing material inventory keys and legacy per-subject fallback intact. */
class SharedPreferencesMaterialInventoryStore(
    private val preferences: SharedPreferences
) : MaterialInventoryStore {
    override fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long? =
        preferences.getString(storageKey(materialId), null)?.toLongOrNull()?.coerceAtLeast(0L)
            ?: preferences.getString(legacyStorageKey, null)?.toLongOrNull()?.coerceAtLeast(0L)

    override fun saveOwnedQuantity(materialId: String, quantity: Long) {
        preferences.edit().putString(storageKey(materialId), quantity.coerceAtLeast(0L).toString()).apply()
    }

    private fun storageKey(materialId: String) = "enhancement_owned_material_$materialId"
}
