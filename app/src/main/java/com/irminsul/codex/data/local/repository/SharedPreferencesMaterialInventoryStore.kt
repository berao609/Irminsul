package com.irminsul.codex.data.local.repository

import android.content.SharedPreferences
import com.irminsul.codex.domain.repository.MaterialInventoryStore
import com.irminsul.codex.domain.repository.SyncedMaterialInventorySnapshot
import com.irminsul.codex.domain.repository.SyncedMaterialQuantity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stores manual quantities separately from validated target-only sync results.
 * A synced value wins for any material returned by a successful sync. Manual
 * values remain the fallback for materials that have not been synced. Snapshot
 * updates are committed atomically.
 */
class SharedPreferencesMaterialInventoryStore(
    private val preferences: SharedPreferences
) : MaterialInventoryStore {
    override fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long? {
        val synced = getSyncedInventorySnapshot()?.quantities?.get(materialId)?.quantity
        if (synced != null) return synced
        return preferences.getString(storageKey(materialId), null)
            ?.toLongOrNull()?.coerceAtLeast(0L)
            ?: preferences.getString(legacyStorageKey, null)?.toLongOrNull()?.coerceAtLeast(0L)
    }

    override fun saveOwnedQuantity(materialId: String, quantity: Long) {
        require(materialId.isNotBlank()) { "Material ID cannot be blank." }
        preferences.edit().putString(storageKey(materialId), quantity.coerceAtLeast(0L).toString()).apply()
    }

    override fun getSyncedInventorySnapshot(): SyncedMaterialInventorySnapshot? {
        val encoded = preferences.getString(SYNCED_INVENTORY_KEY, null) ?: return null
        return try {
            val root = JSONObject(encoded)
            require(root.optInt("schemaVersion", -1) == SYNCED_INVENTORY_SCHEMA)
            val retrievedAt = root.optLong("retrievedAtEpochMillis", 0L)
            val records = root.optJSONArray("materials") ?: return null
            val quantities = linkedMapOf<String, SyncedMaterialQuantity>()
            for (index in 0 until records.length()) {
                val item = records.optJSONObject(index) ?: return null
                val id = item.optString("id").takeIf(String::isNotBlank) ?: return null
                val quantity = item.optLong("quantity", -1L)
                val confidence = runCatching {
                    SyncedMaterialQuantity.Confidence.valueOf(item.optString("confidence"))
                }.getOrNull() ?: return null
                if (quantity < 0L || quantities.put(id, SyncedMaterialQuantity(quantity, confidence)) != null) {
                    return null
                }
            }
            SyncedMaterialInventorySnapshot(quantities, retrievedAt)
        } catch (_: Exception) {
            null
        }
    }

    override fun replaceSyncedInventorySnapshot(snapshot: SyncedMaterialInventorySnapshot) {
        // Each calculation sync is scoped to its required material IDs.
        // Retain prior synced IDs while refreshing the current target set.
        val mergedQuantities = getSyncedInventorySnapshot()?.quantities.orEmpty() + snapshot.quantities
        val mergedSnapshot = snapshot.copy(quantities = mergedQuantities)
        val materials = JSONArray()
        mergedSnapshot.quantities.toSortedMap().forEach { (id, value) ->
            materials.put(
                JSONObject()
                    .put("id", id)
                    .put("quantity", value.quantity)
                    .put("confidence", value.confidence.name)
            )
        }
        val encoded = JSONObject()
            .put("schemaVersion", SYNCED_INVENTORY_SCHEMA)
            .put("retrievedAtEpochMillis", mergedSnapshot.retrievedAtEpochMillis)
            .put("materials", materials)
            .toString()
        check(preferences.edit().putString(SYNCED_INVENTORY_KEY, encoded).commit()) {
            "Could not save the synced material inventory."
        }
    }

    private fun storageKey(materialId: String) = "enhancement_owned_material_$materialId"

    private companion object {
        const val SYNCED_INVENTORY_KEY = "enhancement_synced_material_inventory_v1"
        const val SYNCED_INVENTORY_SCHEMA = 1
    }
}
