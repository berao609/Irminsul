package com.irminsul.codex.data.repository

import com.irminsul.codex.api.HoYoLabClient
import com.irminsul.codex.data.catalogue.EnhancementPlanRequest
import com.irminsul.codex.data.catalogue.EnhancementSubjectType
import com.irminsul.codex.domain.repository.SyncedMaterialInventorySnapshot
import com.irminsul.codex.domain.repository.SyncedMaterialQuantity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Reads owned quantities only for the material IDs used by the active calculator target.
 *
 * HoYoLAB does not expose a documented direct inventory endpoint. The official
 * enhancement calculator reports required, missing, and leftover quantities for
 * a batch calculation. Repeating the selected target gives the calculator enough
 * demand to reveal the stock for that target's material set. Returned quantities
 * are therefore marked APPROXIMATE and are never treated as a full-account scan.
 */
class HoYoLabEnhancementInventorySyncService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build(),
    private val calculatorPageUrl: String = CALCULATOR_PAGE_URL,
    private val clock: () -> Long = System::currentTimeMillis
) {
    suspend fun sync(
        request: EnhancementPlanRequest,
        requiredMaterialIds: Set<String>,
        uid: String,
        cookie: String
    ): SyncedMaterialInventorySnapshot = withContext(Dispatchers.IO) {
        require(uid.matches(Regex("[0-9]{9,10}"))) { "The saved Genshin UID is invalid." }
        require(cookie.isNotBlank()) { "HoYoLAB credentials are unavailable." }
        require(requiredMaterialIds.isNotEmpty()) { "There are no target materials to sync." }

        val apiBase = discoverCalculatorApiBase()
        val headers = mapOf(
            "Cookie" to cookie.trim(),
            "User-Agent" to "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36",
            "Referer" to "https://act.hoyolab.com/",
            "Origin" to "https://act.hoyolab.com"
        )
        val itemMetadata = fetchSelectedItemMetadata(apiBase, request, headers)
        val target = buildTargetRequest(request, itemMetadata)
        val batch = JSONArray()
        repeat(INVENTORY_PROBE_COUNT) { batch.put(JSONObject(target.toString())) }
        val payload = JSONObject()
            .put("items", batch)
            .put("uid", uid.trim())
            .put("region", HoYoLabClient.detectServer(uid))
        val response = postJson("$apiBase/v3/batch_compute", payload, headers)
        val data = validatedData(response, "HoYoLAB inventory calculation")
        val inferred = inferTargetQuantities(data, requiredMaterialIds)
        SyncedMaterialInventorySnapshot(
            quantities = inferred.mapValues { (_, quantity) ->
                SyncedMaterialQuantity(quantity, SyncedMaterialQuantity.Confidence.APPROXIMATE)
            },
            retrievedAtEpochMillis = clock()
        )
    }

    private fun discoverCalculatorApiBase(): String {
        val html = getText(calculatorPageUrl, emptyMap())
        val scriptPath = Regex("""<script\\s+(?:type=[\"']text/javascript[\"']\\s+)?src=[\"'](bundle[^\"']+\\.js)[\"'][^>]*>""")
            .findAll(html)
            .lastOrNull()
            ?.groupValues
            ?.getOrNull(1)
            ?: error("HoYoLAB's calculator script could not be located.")
        val bundleUrl = if (scriptPath.startsWith("http")) scriptPath
            else "https://act.hoyolab.com/ys/event/calculator-sea/$scriptPath"
        val bundle = getText(bundleUrl, emptyMap())
        val eventPath = Regex("""\"/event/(.*?calculate)""")
            .find(bundle)
            ?.groupValues
            ?.getOrNull(1)
            ?.takeIf { it.isNotBlank() && !it.contains("..") }
            ?: error("HoYoLAB's calculator API route could not be discovered.")
        return "https://sg-public-api.hoyolab.com/event/$eventPath/"
    }

    private fun fetchSelectedItemMetadata(
        apiBase: String,
        request: EnhancementPlanRequest,
        headers: Map<String, String>
    ): JSONObject {
        val path = if (request.entry.subjectType == EnhancementSubjectType.CHARACTER) {
            "v1/avatar/list"
        } else {
            "v1/weapon/list"
        }
        val payload = JSONObject()
            .put("element_attr_ids", JSONArray())
            .put("weapon_cat_ids", JSONArray())
            .put("page", 1)
            .put("size", 999)
            .put("is_all", true)
            .put("lang", "en-us")
        val data = validatedData(postJson("$apiBase$path", payload, headers), "HoYoLAB item catalogue")
        val items = data.optJSONArray("list")
            ?: error("HoYoLAB did not return item metadata.")
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (item.optString("id") == request.entry.id) return item
        }
        error("The selected item was not found in HoYoLAB's calculator catalogue.")
    }

    private fun buildTargetRequest(
        request: EnhancementPlanRequest,
        metadata: JSONObject
    ): JSONObject = when (request.entry.subjectType) {
        EnhancementSubjectType.CHARACTER -> {
            val skills = metadata.optJSONArray("skill_list")
                ?: error("HoYoLAB did not return the selected character's talent metadata.")
            require(skills.length() >= 3) {
                "HoYoLAB returned incomplete talent metadata for the selected character."
            }
            val targets = listOf(
                request.normalCurrent to request.normalTarget,
                request.skillCurrent to request.skillTarget,
                request.burstCurrent to request.burstTarget
            )
            val skillTargets = JSONArray()
            for (index in 0 until skills.length()) {
                val skill = skills.optJSONObject(index)
                    ?: error("HoYoLAB returned invalid talent metadata.")
                val levels = targets.getOrNull(index) ?: (1 to 1)
                val groupId = skill.optLong("group_id", -1L)
                require(groupId > 0L) { "HoYoLAB returned an invalid talent group ID." }
                skillTargets.put(
                    JSONObject()
                        .put("id", groupId)
                        .put("level_current", levels.first)
                        .put("level_target", levels.second)
                )
            }
            val elementAttrId = metadata.optInt("element_attr_id", -1)
            require(elementAttrId > 0) { "HoYoLAB returned an invalid character element ID." }
            JSONObject()
                .put("avatar_id", metadata.getLong("id"))
                .put("avatar_level_current", request.currentLevel)
                .put("avatar_level_target", request.targetLevel)
                .put("element_attr_id", elementAttrId)
                .put("skill_list", skillTargets)
                .put("weapon", JSONObject())
        }
        EnhancementSubjectType.WEAPON -> {
            val maxLevel = metadata.optInt("max_level", 90)
            require(request.targetLevel <= maxLevel) {
                "The selected weapon's target level exceeds its HoYoLAB maximum."
            }
            JSONObject().put(
                "weapon",
                JSONObject()
                    .put("id", metadata.getLong("id"))
                    .put("level_current", request.currentLevel)
                    .put("level_target", request.targetLevel)
            )
        }
    }

    private fun inferTargetQuantities(
        data: JSONObject,
        requiredMaterialIds: Set<String>
    ): Map<String, Long> {
        val overall = data.optJSONArray("overall_consume")
            ?: error("HoYoLAB did not return material consumption data.")
        val available = data.optJSONArray("available_material")
            ?: error("HoYoLAB did not return available material data.")
        val extraById = mutableMapOf<String, Long>()
        for (index in 0 until available.length()) {
            val item = available.optJSONObject(index) ?: continue
            val id = item.optString("id")
            if (id.isNotBlank()) {
                val quantity = item.optLong("num", -1L)
                require(quantity >= 0L) { "HoYoLAB returned an invalid available material quantity." }
                extraById[id] = maxOf(extraById[id] ?: 0L, quantity)
            }
        }
        val inferred = mutableMapOf<String, Long>()
        for (index in 0 until overall.length()) {
            val item = overall.optJSONObject(index) ?: continue
            val id = item.optString("id")
            if (id !in requiredMaterialIds) continue
            val required = item.optLong("num", -1L)
            val missing = item.optLong("lack_num", -1L)
            require(required >= 0L && missing >= 0L && missing <= required) {
                "HoYoLAB returned invalid material quantities for material $id."
            }
            val owned = (required - missing + (extraById[id] ?: 0L)).coerceAtLeast(0L)
            inferred[id] = maxOf(inferred[id] ?: 0L, owned)
        }
        val missingIds = requiredMaterialIds - inferred.keys
        require(missingIds.isEmpty()) {
            "HoYoLAB did not return inventory data for all materials in this calculation."
        }
        return inferred
    }

    private fun validatedData(response: JSONObject, source: String): JSONObject {
        require(response.optInt("retcode", -1) == 0) {
            response.optString("message").takeIf(String::isNotBlank)
                ?: "$source failed (code ${response.optInt("retcode", -1)})."
        }
        val data = response.optJSONObject("data")
            ?: error("$source returned an incomplete response.")
        require(data.optBoolean("HasUserInfo", true)) {
            "HoYoLAB rejected the saved account or session. Reconnect HoYoLAB in Account."
        }
        return data
    }

    private fun getText(url: String, headers: Map<String, String>): String {
        val request = requestBuilder(url, headers).get().build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HoYoLAB request failed with HTTP ${response.code}." }
            return response.body?.string()?.takeIf(String::isNotBlank)
                ?: error("HoYoLAB returned an empty response.")
        }
    }

    private fun postJson(url: String, payload: JSONObject, headers: Map<String, String>): JSONObject {
        val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
        val request = requestBuilder(url, headers).post(body).build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HoYoLAB request failed with HTTP ${response.code}." }
            val text = response.body?.string()?.takeIf(String::isNotBlank)
                ?: error("HoYoLAB returned an empty response.")
            return JSONObject(text)
        }
    }

    private fun requestBuilder(url: String, headers: Map<String, String>): Request.Builder =
        Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> addHeader(name, value) }
        }

    private companion object {
        const val CALCULATOR_PAGE_URL =
            "https://act.hoyolab.com/ys/event/calculator-sea/index.html#/"
        const val INVENTORY_PROBE_COUNT = 50
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
