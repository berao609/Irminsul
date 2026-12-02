package com.irminsul.codex.data.local.repository

import android.content.SharedPreferences
import com.irminsul.codex.domain.repository.SavedEnhancementCalculation
import com.irminsul.codex.domain.repository.SavedEnhancementCalculationStore
import org.json.JSONArray
import org.json.JSONObject

/** Atomic, versioned SharedPreferences storage for saved calculator targets. */
class SharedPreferencesSavedEnhancementCalculationStore(
    private val preferences: SharedPreferences
) : SavedEnhancementCalculationStore {
    override fun getAll(): List<SavedEnhancementCalculation> = synchronized(LOCK) {
        val encoded = preferences.getString(STORAGE_KEY, null) ?: return@synchronized emptyList()
        val root = JSONObject(encoded)
        require(root.optInt("schemaVersion", -1) == SCHEMA_VERSION) {
            "Saved calculations use an unsupported storage version."
        }
        val records = root.optJSONArray("calculations")
            ?: throw IllegalStateException("Saved calculations storage is incomplete.")
        val ids = mutableSetOf<String>()
        buildList {
            for (index in 0 until records.length()) {
                val item = records.optJSONObject(index)
                    ?: throw IllegalStateException("Saved calculation record is invalid.")
                val id = item.optString("id")
                require(ids.add(id)) { "Saved calculation IDs must be unique." }
                add(
                    SavedEnhancementCalculation(
                        id = id,
                        subjectType = SavedEnhancementCalculation.SubjectType.valueOf(item.getString("subjectType")),
                        itemId = item.getString("itemId"),
                        itemName = item.getString("itemName"),
                        rarity = item.getInt("rarity"),
                        detail = item.optString("detail").takeIf(String::isNotEmpty),
                        iconUrl = item.optString("iconUrl").takeIf(String::isNotEmpty),
                        currentLevel = item.getInt("currentLevel"),
                        targetLevel = item.getInt("targetLevel"),
                        currentAscensionRank = item.getInt("currentAscensionRank"),
                        normalCurrent = item.getInt("normalCurrent"),
                        normalTarget = item.getInt("normalTarget"),
                        skillCurrent = item.getInt("skillCurrent"),
                        skillTarget = item.getInt("skillTarget"),
                        burstCurrent = item.getInt("burstCurrent"),
                        burstTarget = item.getInt("burstTarget"),
                        savedAtEpochMillis = item.getLong("savedAtEpochMillis")
                    )
                )
            }
        }.sortedByDescending(SavedEnhancementCalculation::savedAtEpochMillis)
            // Collapse duplicate legacy records created before item-level upserts.
            .distinctBy { it.subjectType to it.itemId }
    }

    override fun save(calculation: SavedEnhancementCalculation) = synchronized(LOCK) {
        // A saved target is unique per game item. Saving the same character or
        // weapon again updates its target instead of creating duplicate cards.
        val existing = getAll().firstOrNull {
            it.subjectType == calculation.subjectType && it.itemId == calculation.itemId
        }
        val saved = if (existing == null) calculation else calculation.copy(id = existing.id)
        val updated = getAll().filterNot {
            it.subjectType == calculation.subjectType && it.itemId == calculation.itemId
        } + saved
        persist(updated)
    }

    override fun delete(id: String) = synchronized(LOCK) {
        persist(getAll().filterNot { it.id == id })
    }

    private fun persist(calculations: List<SavedEnhancementCalculation>) {
        val records = JSONArray()
        calculations.sortedByDescending(SavedEnhancementCalculation::savedAtEpochMillis).forEach { value ->
            records.put(
                JSONObject()
                    .put("id", value.id)
                    .put("subjectType", value.subjectType.name)
                    .put("itemId", value.itemId)
                    .put("itemName", value.itemName)
                    .put("rarity", value.rarity)
                    .put("detail", value.detail)
                    .put("iconUrl", value.iconUrl)
                    .put("currentLevel", value.currentLevel)
                    .put("targetLevel", value.targetLevel)
                    .put("currentAscensionRank", value.currentAscensionRank)
                    .put("normalCurrent", value.normalCurrent)
                    .put("normalTarget", value.normalTarget)
                    .put("skillCurrent", value.skillCurrent)
                    .put("skillTarget", value.skillTarget)
                    .put("burstCurrent", value.burstCurrent)
                    .put("burstTarget", value.burstTarget)
                    .put("savedAtEpochMillis", value.savedAtEpochMillis)
            )
        }
        val encoded = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("calculations", records)
            .toString()
        check(preferences.edit().putString(STORAGE_KEY, encoded).commit()) {
            "Could not save enhancement calculations."
        }
    }

    private companion object {
        val LOCK = Any()
        const val STORAGE_KEY = "enhancement_saved_calculations_v1"
        const val SCHEMA_VERSION = 1
    }
}
