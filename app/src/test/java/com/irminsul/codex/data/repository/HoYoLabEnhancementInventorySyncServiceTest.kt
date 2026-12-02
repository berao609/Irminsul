package com.irminsul.codex.data.repository

import com.irminsul.codex.data.catalogue.EnhancementCatalogueEntry
import com.irminsul.codex.data.catalogue.EnhancementPlanRequest
import com.irminsul.codex.data.catalogue.EnhancementSubjectType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HoYoLabEnhancementInventorySyncServiceTest {
    private val service = HoYoLabEnhancementInventorySyncService()

    @Test
    fun loginRequiredResponseIsTranslatedToActionableEnglish() {
        val response = JSONObject()
            .put("retcode", -100)
            .put("message", "请先登录后参与活动(-100)")

        val error = assertThrows(IllegalArgumentException::class.java) {
            service.validatedData(response, "HoYoLAB inventory calculation")
        }

        assertEquals(
            "HoYoLAB rejected the saved session. Reconnect HoYoLAB in Account, then retry the calculator sync.",
            error.message
        )
    }


    @Test
    fun calculatorHeadersUseDeviceFingerprintContextInsteadOfGenericDs() {
        val headers = service.calculatorHeaders(
            cookie = "ltuid_v2=uid; ltoken_v2=token",
            deviceId = "device-id",
            deviceFp = "device-fingerprint"
        )

        assertEquals("device-fingerprint", headers["x-rpc-device_fp"])
        assertEquals("device-id", headers["x-rpc-device_id"])
        assertEquals("4", headers["x-rpc-platform"])
        assertEquals("__#", headers["x-rpc-page"])
        assertEquals("", headers["x-rpc-lrsag"])
        assertEquals("ltuid_v2=uid; ltoken_v2=token", headers["Cookie"])
        org.junit.Assert.assertFalse(headers.containsKey("DS"))
    }


    @Test
    fun duplicateCookieNamesKeepFirstApiHostValue() {
        assertEquals(
            "ltuid_v2=api-user; ltoken_v2=api-token; account_id_v2=account",
            service.normalizeCookieHeader(
                "ltuid_v2=api-user; ltoken_v2=api-token; ltuid_v2=other-user; account_id_v2=account"
            )
        )
    }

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
    @Test
    fun characterTargetRequestPreservesLevelAndEachTalentTarget() {
        val entry = EnhancementCatalogueEntry(
            id = "10000089",
            name = "Furina",
            rarity = 5,
            subjectType = EnhancementSubjectType.CHARACTER
        )
        val request = EnhancementPlanRequest(
            entry = entry,
            currentLevel = 70,
            targetLevel = 90,
            currentAscensionRank = 5,
            normalCurrent = 2,
            normalTarget = 8,
            skillCurrent = 3,
            skillTarget = 9,
            burstCurrent = 4,
            burstTarget = 10
        )
        val metadata = JSONObject()
            .put("id", 10000089)
            .put("element_attr_id", 5)
            .put(
                "skill_list",
                JSONArray()
                    .put(JSONObject().put("group_id", 101))
                    .put(JSONObject().put("group_id", 102))
                    .put(JSONObject().put("group_id", 103))
            )

        val target = service.buildTargetRequest(request, metadata)
        val skills = target.getJSONArray("skill_list")

        assertEquals(70, target.getInt("avatar_level_current"))
        assertEquals(90, target.getInt("avatar_level_target"))
        assertEquals(2, skills.getJSONObject(0).getInt("level_current"))
        assertEquals(8, skills.getJSONObject(0).getInt("level_target"))
        assertEquals(3, skills.getJSONObject(1).getInt("level_current"))
        assertEquals(9, skills.getJSONObject(1).getInt("level_target"))
        assertEquals(4, skills.getJSONObject(2).getInt("level_current"))
        assertEquals(10, skills.getJSONObject(2).getInt("level_target"))
    }

    @Test
    fun weaponTargetRequestUsesSelectedWeaponAndTargetLevels() {
        val entry = EnhancementCatalogueEntry(
            id = "11501",
            name = "Test Weapon",
            rarity = 5,
            subjectType = EnhancementSubjectType.WEAPON
        )
        val request = EnhancementPlanRequest(
            entry = entry,
            currentLevel = 40,
            targetLevel = 90,
            currentAscensionRank = 3
        )
        val metadata = JSONObject().put("id", 11501).put("max_level", 90)

        val target = service.buildTargetRequest(request, metadata).getJSONObject("weapon")

        assertEquals(11501, target.getInt("id"))
        assertEquals(40, target.getInt("level_current"))
        assertEquals(90, target.getInt("level_target"))
    }

}
