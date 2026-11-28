package com.irminsul.codex.data.catalogue

import android.content.Context
import org.json.JSONObject

data class MaterialVisualMetadata(
    val itemId: String,
    val iconName: String,
    val rarity: Int?,
    val iconUrl: String,
    val fallbackIconUrl: String
)

/**
 * Offline item-ID visual lookup for the enhancement calculator.
 * Rarity is populated only where explicitly verified in the pinned item dataset.
 * Icon names follow Project Amber's documented UI_ItemIcon_<itemId> asset convention.
 */
object BundledMaterialVisualMetadataRepository {
    private const val ASSET_PATH = "genshin_db/material_visual_metadata_7_2.json"
    private const val ICON_BASE = "https://api.ambr.top/assets/UI/"
    private const val FALLBACK_ICON_BASE = "https://enka.network/ui/"

    fun load(context: Context): Map<String, MaterialVisualMetadata> {
        val root = context.assets.open(ASSET_PATH).bufferedReader().use { JSONObject(it.readText()) }
        return parse(root)
    }

    internal fun parse(root: JSONObject): Map<String, MaterialVisualMetadata> {
        require(root.optInt("schemaVersion", -1) == 1) {
            "The bundled material visual metadata schema is unsupported."
        }
        val records = root.optJSONArray("entries")
            ?: throw IllegalArgumentException("The bundled material visual metadata has no entries.")
        val result = linkedMapOf<String, MaterialVisualMetadata>()
        for (index in 0 until records.length()) {
            val item = records.optJSONObject(index)
                ?: throw IllegalArgumentException("A bundled material visual record is malformed.")
            val id = item.optString("id").takeIf(String::isNotBlank)
                ?: throw IllegalArgumentException("A bundled material visual record has no item ID.")
            val icon = item.optString("icon").takeIf(String::isNotBlank)
                ?: throw IllegalArgumentException("Material $id has no bundled icon name.")
            val rarity = if (item.isNull("rarity")) null else item.optInt("rarity", -1)
            require(rarity == null || rarity in 1..5) { "Material $id has an invalid rarity." }
            require(result.put(id, MaterialVisualMetadata(
                itemId = id,
                iconName = icon,
                rarity = rarity,
                iconUrl = ICON_BASE + icon + ".png",
                fallbackIconUrl = FALLBACK_ICON_BASE + icon + ".png"
            )) == null) { "Duplicate bundled material ID: $id." }
        }
        return result
    }

    fun find(metadata: Map<String, MaterialVisualMetadata>, itemId: String): MaterialVisualMetadata =
        metadata[itemId] ?: MaterialVisualMetadata(
            itemId = itemId,
            iconName = "UI_ItemIcon_$itemId",
            rarity = null,
            iconUrl = ICON_BASE + "UI_ItemIcon_$itemId.png",
            fallbackIconUrl = FALLBACK_ICON_BASE + "UI_ItemIcon_$itemId.png"
        )
}
