package com.irminsul.codex.data.local.repository

import android.content.SharedPreferences
import com.irminsul.codex.domain.repository.MaterialInventoryStore

/** Stores material quantities entered locally by the user. */
class SharedPreferencesMaterialInventoryStore(
    private val preferences: SharedPreferences
) : MaterialInventoryStore {
    init {
        // Discard the obsolete remote snapshot so it can never affect local quantities.
        preferences.edit().remove(LEGACY_SYNCED_INVENTORY_KEY).apply()
    }

    override fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long? =
        preferences.getString(storageKey(materialId), null)
            ?.toLongOrNull()?.coerceAtLeast(0L)
            ?: preferences.getString(legacyStorageKey, null)?.toLongOrNull()?.coerceAtLeast(0L)

    override fun saveOwnedQuantity(materialId: String, quantity: Long) {
        require(materialId.isNotBlank()) { "Material ID cannot be blank." }
        preferences.edit().putString(storageKey(materialId), quantity.coerceAtLeast(0L).toString()).apply()
    }

    private fun storageKey(materialId: String) = "enhancement_owned_material_$materialId"

    private companion object {
        const val LEGACY_SYNCED_INVENTORY_KEY = "enhancement_synced_material_inventory_v1"
    }
}
