package com.irminsul.codex.data.repository

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HoYoLabEnhancementInventorySyncServiceTest {
    private val service = HoYoLabEnhancementInventorySyncService()

    @Test
    fun infersOwnedQuantitiesFromRequiredMissingAndAvailableCounts() {
        val response = JSONObject()
            .put(
                "overall_consume",
                JSONArray()
                    .put(JSONObject().put("id", "mat-a").put("num", 500).put("lack_num", 350))
                    .put(JSONObject().put("id", "mat-b").put("num", 100).put("lack_num", 100))
            )
            .put(
                "available_material",
                JSONArray()
                    .put(JSONObject().put("id", "mat-a").put("num", 25))
                    .put(JSONObject().put("id", "mat-b").put("num", 10))
            )

        val quantities = service.inferTargetQuantities(response, setOf("mat-a", "mat-b"))

        assertEquals(175L, quantities["mat-a"])
        assertEquals(10L, quantities["mat-b"])
    }

    @Test
    fun repeatedMaterialRowsKeepHighestInferredQuantityInsteadOfSummingDuplicates() {
        val response = JSONObject()
            .put(
                "overall_consume",
                JSONArray()
                    .put(JSONObject().put("id", "mat-a").put("num", 100).put("lack_num", 80))
                    .put(JSONObject().put("id", "mat-a").put("num", 100).put("lack_num", 60))
            )
            .put("available_material", JSONArray())

        val quantities = service.inferTargetQuantities(response, setOf("mat-a"))

        assertEquals(40L, quantities["mat-a"])
    }

    @Test
    fun incompleteMaterialCoverageFailsInsteadOfPublishingPartialSnapshot() {
        val response = JSONObject()
            .put(
                "overall_consume",
                JSONArray().put(
                    JSONObject().put("id", "mat-a").put("num", 100).put("lack_num", 80)
                )
            )
            .put("available_material", JSONArray())

        assertThrows(IllegalArgumentException::class.java) {
            service.inferTargetQuantities(response, setOf("mat-a", "mat-b"))
        }
    }

    @Test
    fun invalidMissingQuantityIsRejected() {
        val response = JSONObject()
            .put(
                "overall_consume",
                JSONArray().put(
                    JSONObject().put("id", "mat-a").put("num", 100).put("lack_num", 120)
                )
            )
            .put("available_material", JSONArray())

        assertThrows(IllegalArgumentException::class.java) {
            service.inferTargetQuantities(response, setOf("mat-a"))
        }
    }
}
