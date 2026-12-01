package com.irminsul.codex.data.repository

import com.irminsul.codex.domain.model.WeaponPassive
import com.irminsul.codex.domain.repository.WeaponPassiveRepository
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Retrieves refinement-specific weapon effects from the public Genshin-DB API.
 * The API data is sourced from GenshinData; HoYoLAB's equipped-weapon payload
 * does not include the refinement passive.
 */
class GenshinDbWeaponPassiveRepository(
    private val client: OkHttpClient = createDefaultClient(),
    private val endpoint: HttpUrl = API_ENDPOINT
) : WeaponPassiveRepository {
    private val cache = ConcurrentHashMap<String, WeaponPassive>()

    override suspend fun getPassive(weaponName: String?, refinementLevel: Int): WeaponPassive? {
        val name = weaponName?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val rank = refinementLevel.coerceIn(1, 5)
        val cacheKey = "${name.lowercase(Locale.ROOT)}:$rank"
        cache[cacheKey]?.let { return it }

        val url = endpoint.newBuilder()
            .addQueryParameter("query", name)
            .addQueryParameter("dumpResult", "true")
            .addQueryParameter("queryLanguages", "english")
            .addQueryParameter("resultLanguage", "English")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        val response = client.newCall(request).awaitResponse() ?: return null
        response.use {
            if (!it.isSuccessful) return null
            val body = it.body ?: return null
            val json = body.readUtf8Bounded() ?: return null
            val passive = parse(json, rank) ?: return null
            return cache.putIfAbsent(cacheKey, passive) ?: passive
        }
    }

    internal fun parse(response: String, refinementLevel: Int): WeaponPassive? {
        return try {
            val root = JSONObject(response)
            val weapon = root.optJSONObject("result") ?: root
            val rank = refinementLevel.coerceIn(1, 5)
            val refinement = weapon.optJSONObject("r$rank")
                ?: weapon.optJSONObject("refinement")?.optJSONObject(rank.toString())
            val description = refinement?.optString("description")
                ?.trim()
                ?.takeIf(String::isNotEmpty)
                ?: return null
            val name = weapon.optString("effectName")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            WeaponPassive(name, description)
        } catch (_: Exception) {
            null
        }
    }

    private fun ResponseBody.readUtf8Bounded(): String? {
        if (contentLength() > MAX_RESPONSE_BYTES) return null
        return byteStream().use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() > MAX_RESPONSE_BYTES - count) return null
                output.write(buffer, 0, count)
            }
            String(output.toByteArray(), Charsets.UTF_8)
        }
    }

    @OptIn(InternalCoroutinesApi::class)
    private suspend fun Call.awaitResponse(): Response? =
        suspendCancellableCoroutine { continuation: CancellableContinuation<Response?> ->
            continuation.invokeOnCancellation { cancel() }
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    val token = continuation.tryResume(null)
                    if (token != null) continuation.completeResume(token)
                }

                override fun onResponse(call: Call, response: Response) {
                    val token = continuation.tryResume(response)
                    if (token != null) {
                        continuation.completeResume(token)
                    } else {
                        response.close()
                    }
                }
            })
        }

    private companion object {
        const val MAX_RESPONSE_BYTES = 1_048_576
        val API_ENDPOINT = "https://genshin-db-api.vercel.app/api/v5/weapons".toHttpUrl()

        fun createDefaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .callTimeout(12, TimeUnit.SECONDS)
                .build()
    }
}
