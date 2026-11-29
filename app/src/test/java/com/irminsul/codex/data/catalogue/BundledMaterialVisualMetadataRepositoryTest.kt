package com.irminsul.codex.data.catalogue

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledMaterialVisualMetadataRepositoryTest {
    @Test
    fun parsesPinnedRarityAndWeeklyBossIconMappings() {
        val root = JSONObject(
            """{"schemaVersion":1,"entries":[
                {"id":"104319","icon":"UI_ItemIcon_104319","rarity":5},
                {"id":"104361","icon":"UI_ItemIcon_104361","rarity":4},
                {"id":"104102","icon":"UI_ItemIcon_104102","rarity":3},
                {"id":"104101","icon":"UI_ItemIcon_104101","rarity":2},
                {"id":"112005","icon":"UI_ItemIcon_112005","rarity":1},
                {"id":"113005","icon":"UI_ItemIcon_113005","rarity":5}
            ]}"""
        )

        val metadata = BundledMaterialVisualMetadataRepository.parse(root)

        assertEquals(5, metadata.getValue("104319").rarity)
        assertEquals(4, metadata.getValue("104361").rarity)
        assertEquals(3, metadata.getValue("104102").rarity)
        assertEquals(2, metadata.getValue("104101").rarity)
        assertEquals(1, metadata.getValue("112005").rarity)
        assertEquals(
            "https://api.ambr.top/assets/UI/UI_ItemIcon_113005.png",
            metadata.getValue("113005").iconUrl
        )
        assertEquals(
            "https://enka.network/ui/UI_ItemIcon_113005.png",
            metadata.getValue("113005").fallbackIconUrl
        )
    }

    @Test
    fun leavesUnverifiedRarityUnknownAndBuildsFallbackIconByItemId() {
        val metadata = BundledMaterialVisualMetadataRepository.parse(
            JSONObject("""{"schemaVersion":1,"entries":[{"id":"113027","icon":"UI_ItemIcon_113027","rarity":null}]}""")
        )
        val known = metadata.getValue("113027")
        assertNull(known.rarity)
        val fallback = BundledMaterialVisualMetadataRepository.find(metadata, "113999")
        assertNull(fallback.rarity)
        assertTrue(fallback.iconUrl.endsWith("/UI_ItemIcon_113999.png"))
    }

    @Test
    fun rejectsDuplicateIdsAndInvalidRarity() {
        val duplicate = JSONObject(
            """{"schemaVersion":1,"entries":[
                {"id":"1","icon":"UI_ItemIcon_1","rarity":1},
                {"id":"1","icon":"UI_ItemIcon_1","rarity":2}
            ]}"""
        )
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            BundledMaterialVisualMetadataRepository.parse(duplicate)
        }
        val invalid = JSONObject("""{"schemaVersion":1,"entries":[{"id":"1","icon":"UI_ItemIcon_1","rarity":6}]}""")
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            BundledMaterialVisualMetadataRepository.parse(invalid)
        }
    }
}
