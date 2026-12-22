package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.vault.VaultExtractedBlock
import com.irminsul.codex.domain.vault.VaultSourceLocation
import com.irminsul.codex.domain.vault.VaultVisualAnalysisRequest
import com.irminsul.codex.domain.vault.VaultVisualAnalysisState
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobProgress
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus
import com.irminsul.codex.domain.vault.VaultVisualAnalysisTransport
import com.irminsul.codex.domain.vault.VaultVisualAnalysisCapabilityResolver
import com.irminsul.codex.domain.vault.VaultVisualAnalysisModelDeclaration
import com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile
import com.irminsul.codex.domain.vault.VaultMathRecognitionQualification
import com.irminsul.codex.domain.vault.VaultMathRecognitionQualificationRepository
import com.irminsul.codex.domain.vault.VaultVisualAnalysisTransportResult
import com.irminsul.codex.domain.vault.VaultVisualPagePayload
import com.irminsul.codex.integration.security.AutomationConnectionCredentials
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import org.json.JSONObject
import org.json.JSONArray
import java.io.IOException
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.util.concurrent.TimeUnit
import java.time.Instant
import kotlin.coroutines.resume

/**
 * Routes visual analysis through authenticated, encrypted backend jobs. The provider key is sent
 * only through the separate credential-provisioning endpoint. The backend stores job payloads
 * encrypted at rest; plaintext request and result data must never be logged.
 * The device bearer token is only for backend authentication.
 */
class BackendVaultVisualAnalysisTransport(
    private val connection: AutomationConnectionCredentials,
    private val credentialRepository: AssistantProviderCredentialRepository,
    client: OkHttpClient = defaultClient(),
    private val qualificationRepository: VaultMathRecognitionQualificationRepository? = null
) : VaultVisualAnalysisTransport, VaultVisualAnalysisCapabilityResolver {
    private val http = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(80, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()


    /**
     * Fetches current specialist evidence from the authenticated backend. The encrypted Room
     * repository is an audit/cache copy only; a local cached record never grants routing access.
     */
    override suspend fun resolve(
        providerId: String,
        modelId: String
    ): VaultVisualAnalysisModelDeclaration? {
        val baseDeclaration = BuiltinVaultVisualAnalysisCapabilityResolver().resolve(providerId, modelId)
            ?: return null
        if (providerId != BuiltinVaultVisualAnalysisCapabilityResolver.OPENROUTER_PROVIDER_ID) {
            return baseDeclaration
        }
        val base = connection.baseUrl()?.trimEnd('/') ?: return baseDeclaration
        val token = connection.accessToken()?.takeIf(String::isNotBlank) ?: return baseDeclaration
        return try {
            val endpoint = validatedEndpoint(base, "v1/visual-analysis/capabilities")
                .toHttpUrlOrNull() ?: return baseDeclaration
            val url = endpoint.newBuilder()
                .addQueryParameter("provider_id", providerId)
                .addQueryParameter("model_id", modelId)
                .build()
            val response = execute(
                Request.Builder().url(url)
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get().build()
            )
            if (response.code !in 200..299) return baseDeclaration
            val body = JSONObject(response.body)
            if (body.optString("provider_id") != providerId || body.optString("model_id") != modelId ||
                !body.optBoolean("supports_images", false)
            ) return baseDeclaration

            val qualifications = linkedMapOf<VaultVisualAnalysisProfile, VaultMathRecognitionQualification>()
            val entries = body.optJSONArray("qualified_profiles") ?: JSONArray()
            for (index in 0 until entries.length()) {
                val entry = entries.optJSONObject(index) ?: continue
                val profile = runCatching {
                    VaultVisualAnalysisProfile.valueOf(entry.getString("profile").uppercase())
                }.getOrNull() ?: continue
                if (profile != VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS &&
                    profile != VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS
                ) continue
                if (entry.optString("provider_id") != providerId ||
                    entry.optString("model_id") != modelId ||
                    entry.optBoolean("qualified", false).not()
                ) continue
                val categoryCountsJson = entry.optJSONObject("category_counts") ?: JSONObject()
                val categoryCounts = mutableMapOf<String, Int>()
                categoryCountsJson.keys().forEach { category ->
                    categoryCounts[category] = categoryCountsJson.optInt(category, 0)
                }
                val evaluatedAt = Instant.parse(entry.getString("evaluated_at")).toEpochMilli()
                val expiresAt = Instant.parse(entry.getString("expires_at")).toEpochMilli()
                val evidenceSha = entry.getString("evidence_sha256")
                val record = runCatching {
                    VaultMathRecognitionQualification(
                        qualificationId = "$providerId/$modelId/$profile/$evidenceSha",
                        providerId = providerId,
                        modelId = modelId,
                        modelVersion = entry.getString("model_version"),
                        profile = profile,
                        datasetId = entry.getString("dataset_id"),
                        datasetVersion = entry.getString("dataset_version"),
                        datasetSha256 = entry.getString("dataset_sha256"),
                        evaluatorVersion = entry.getString("evaluator_version"),
                        sampleCount = entry.getInt("sample_count"),
                        score = entry.getDouble("score"),
                        requiredScore = entry.getDouble("required_score"),
                        requiredSamples = entry.getInt("required_samples"),
                        evaluatedAtEpochMillis = evaluatedAt,
                        expiresAtEpochMillis = expiresAt,
                        evaluationConfigSha256 = entry.getString("evaluation_config_sha256"),
                        evidenceSha256 = evidenceSha,
                        categoryCounts = categoryCounts,
                        categoryCoverageMet = entry.optBoolean("category_coverage_met", false),
                        qualified = true
                    )
                }.getOrNull() ?: continue
                if (!record.isCurrentAt(System.currentTimeMillis())) continue
                qualifications[profile] = record
                try {
                    qualificationRepository?.save(record)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The remote evidence is authoritative; a failed local audit-cache write
                    // must not grant offline fallback or block a currently verified response.
                }
            }
            if (qualifications.isEmpty()) return baseDeclaration
            val handwritten = VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS in qualifications
            baseDeclaration.copy(
                capabilities = baseDeclaration.capabilities.copy(
                    supportsMathematicalNotation = true,
                    supportsLatexOutput = true,
                    supportsHandwriting = baseDeclaration.capabilities.supportsHandwriting || handwritten,
                    supportsHandwrittenMathematics = handwritten
                ),
                mathQualifications = qualifications
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Network, parse, or cache failures never grant a specialist profile.
            baseDeclaration
        }
    }

    override suspend fun analyze(
        request: VaultVisualAnalysisRequest,
        pages: List<VaultVisualPagePayload>,
        onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
    ): VaultVisualAnalysisTransportResult {
        require(request.providerId == BuiltinVaultVisualAnalysisCapabilityResolver.OPENROUTER_PROVIDER_ID)
        require(pages.isNotEmpty() && pages.size <= BuiltinVaultVisualAnalysisCapabilityResolver.MAX_PAGES_PER_REQUEST &&
            pages.map { it.page } == request.targets.map { it.page } &&
            pages.map { it.page }.distinct().size == pages.size) {
            "The rendered pages must exactly match the bounded authorized page selection."
        }
        require(pages.all { it.sourceRevision == request.source.revision &&
            it.bytes.size <= BuiltinVaultVisualAnalysisCapabilityResolver.MAX_IMAGE_BYTES.toInt() } &&
            pages.sumOf { it.bytes.size.toLong() } <= BuiltinVaultVisualAnalysisCapabilityResolver.MAX_TOTAL_IMAGE_BYTES) {
            "The selected page images exceed the negotiated source or resource budget."
        }
        val page = pages.first()
        val base = connection.baseUrl()?.trimEnd('/')
            ?: throw IOException("Connect Irminsul to its backend before using remote visual analysis.")
        val token = connection.accessToken()?.takeIf(String::isNotBlank)
            ?: throw IOException("This device is not paired with the Irminsul backend.")
        val apiKey = credentialRepository.getApiKey(BuiltinVaultVisualAnalysisCapabilityResolver.OPENROUTER_PROVIDER_ID)?.takeIf(String::isNotBlank)
            ?: throw IOException("The saved OpenRouter credential is unavailable.")
        val endpoint = validatedEndpoint(base, "v1/visual-analysis/jobs")
        ensureCredentialProvisioned(base, token, apiKey)
        val payload = JSONObject()
            .put("consent_id", request.consent.consentId)
            .put("consent_confirmed", true)
            .put("consent_disclosure_version", "visual-provider-disclosure-v1")
            .put("consent_confirmed_at", request.consent.issuedAtEpochMillis / 1000L)
            .put("source_document_id", request.source.documentId)
            .put("source_revision", request.source.revision)
            .put("page", page.page)
            .put("task", request.task)
            .put("profile", request.profile.name.lowercase())
            .put("provider_id", request.providerId)
            .put("model_id", request.modelId)
            .put("mime_type", page.mimeType)
            .put("width", page.width)
            .put("height", page.height)
            .put("image_base64", Base64.getEncoder().encodeToString(page.bytes))
            .put("pages", JSONArray().apply {
                pages.forEach { selected ->
                    put(JSONObject()
                        .put("page", selected.page)
                        .put("mime_type", selected.mimeType)
                        .put("width", selected.width)
                        .put("height", selected.height)
                        .put("image_base64", Base64.getEncoder().encodeToString(selected.bytes)))
                }
            })
            .toString()
        require(payload.toByteArray(Charsets.UTF_8).size <= MAX_REQUEST_BYTES) {
            "The visual-analysis request exceeds the backend request budget."
        }
        val submitRequest = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(JSON))
            .build()
        val submitted = execute(submitRequest)
        if (submitted.code !in 200..299) {
            throw IOException(when (submitted.code) {
                401 -> "The backend device authorization expired. Reconnect this device."
                403 -> "The backend rejected the visual-analysis consent."
                413 -> "The rendered page exceeds the backend visual-analysis limit."
                422 -> "The backend rejected the visual-analysis request."
                429 -> "The backend visual-analysis queue is full. Try again later."
                in 500..599 -> "The Irminsul backend could not queue visual analysis."
                else -> "The Irminsul backend returned HTTP ${submitted.code}."
            })
        }
        val jobId = JSONObject(submitted.body).optString("job_id")
            .takeIf { it.matches(Regex("[0-9a-fA-F-]{36}")) }
            ?: throw IOException("The backend returned an invalid visual-analysis job identifier.")
        val reportProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit = { progress ->
            try {
                onJobProgress(progress)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                withContext(NonCancellable) {
                    runCatching {
                        val cancel = Request.Builder()
                            .url(validatedEndpoint(base, "v1/visual-analysis/jobs/$jobId"))
                            .header("Authorization", "Bearer $token")
                            .header("Accept", "application/json")
                            .delete()
                            .build()
                        execute(cancel)
                    }
                }
                throw IOException("The accepted job could not be saved locally. Irminsul requested backend cancellation; check job history before submitting again.", error)
            }
        }
        val json = try {
            reportProgress(VaultVisualAnalysisJobProgress(jobId, VaultVisualAnalysisJobStatus.PENDING, System.currentTimeMillis()))
            awaitJobResult(base, token, jobId, reportProgress)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                runCatching {
                    val cancel = Request.Builder()
                        .url(validatedEndpoint(base, "v1/visual-analysis/jobs/$jobId"))
                        .header("Authorization", "Bearer $token")
                        .header("Accept", "application/json")
                        .delete()
                        .build()
                    val cancelled = execute(cancel)
                    val response = runCatching { JSONObject(cancelled.body) }.getOrNull()
                    val status = when (response?.optString("status")) {
                        "PENDING" -> VaultVisualAnalysisJobStatus.PENDING
                        "RUNNING" -> VaultVisualAnalysisJobStatus.RUNNING
                        "CANCEL_REQUESTED" -> VaultVisualAnalysisJobStatus.CANCEL_REQUESTED
                        "SUCCEEDED" -> VaultVisualAnalysisJobStatus.SUCCEEDED
                        "FAILED" -> VaultVisualAnalysisJobStatus.FAILED
                        "CANCELLED" -> VaultVisualAnalysisJobStatus.CANCELLED
                        "OUTCOME_UNKNOWN" -> VaultVisualAnalysisJobStatus.OUTCOME_UNKNOWN
                        else -> VaultVisualAnalysisJobStatus.CANCEL_REQUESTED
                    }
                    val errorCode = response?.optString("error_code")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    runCatching {
                        reportProgress(VaultVisualAnalysisJobProgress(jobId, status, System.currentTimeMillis(), errorCode))
                    }
                }
            }
            throw cancelled
        }
        return parseResult(request, pages.map { it.page }, json)
    }

    /** Reconnects to an accepted job using GET only. It never provisions a key or submits a request. */
    override suspend fun resume(
        request: VaultVisualAnalysisRequest,
        jobId: String,
        onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
    ): VaultVisualAnalysisTransportResult {
        require(jobId.matches(Regex("[0-9a-fA-F-]{36}"))) { "Invalid visual-analysis job identifier." }
        val base = connection.baseUrl()?.trimEnd('/')
            ?: throw IOException("Connect Irminsul to its backend before checking this visual-analysis job.")
        val token = connection.accessToken()?.takeIf(String::isNotBlank)
            ?: throw IOException("This device is not paired with the Irminsul backend.")
        val json = awaitJobResult(base, token, jobId, onJobProgress)
        return parseResult(request, request.targets.map { it.page }, json)
    }

    private fun parseResult(
        request: VaultVisualAnalysisRequest,
        selectedPages: List<Int>,
        json: JSONObject
    ): VaultVisualAnalysisTransportResult {
        require(json.optString("consent_id") == request.consent.consentId &&
            json.optString("source_document_id") == request.source.documentId &&
            json.optString("source_revision") == request.source.revision &&
            json.optString("provider_id") == request.providerId &&
            json.optString("model_id") == request.modelId
        ) { "The backend visual response provenance did not match the authorized request." }
        val modelVersion = json.optString("model_version").takeIf { it.isNotBlank() && it != "null" }
        val allowedPages = selectedPages.toSet()
        val firstPage = selectedPages.firstOrNull()
            ?: throw IOException("The saved visual-analysis job has no selected pages.")
        val blocks = mutableListOf<VaultExtractedBlock>()
        val responsePages = json.optJSONArray("pages")
        if (responsePages == null) {
            require(selectedPages.size == 1 && json.optInt("page", -1) == firstPage) {
                "The backend returned a single-page response for a multi-page request."
            }
            val text = json.optString("text").trim()
            if (text.isNotEmpty()) blocks += VaultExtractedBlock(
                type = "visual-analysis", text = text, location = VaultSourceLocation(page = firstPage),
                readingOrder = 0, semanticRole = "visual-interpretation",
                recognitionMethod = "${request.providerId}/${request.modelId}"
            )
        } else {
            val seen = mutableSetOf<Int>()
            for (index in 0 until responsePages.length()) {
                val item = responsePages.optJSONObject(index)
                    ?: throw IOException("The backend returned an invalid page result.")
                val sourcePage = item.optInt("page", -1)
                val text = item.optString("text").trim()
                if (sourcePage !in allowedPages || !seen.add(sourcePage)) {
                    throw IOException("The backend returned page provenance outside the authorized selection.")
                }
                if (text.isNotEmpty()) blocks += VaultExtractedBlock(
                    type = "visual-analysis", text = text, location = VaultSourceLocation(page = sourcePage),
                    readingOrder = index, semanticRole = "visual-interpretation",
                    recognitionMethod = "${request.providerId}/${request.modelId}"
                )
            }
        }
        if (blocks.isEmpty()) throw IOException("The visual provider returned no page analysis.")
        val partial = json.optString("state") == "partial" ||
            blocks.mapNotNull { it.location?.page }.toSet() != allowedPages
        return VaultVisualAnalysisTransportResult(
            modelVersion = modelVersion,
            blocks = blocks,
            state = if (partial) VaultVisualAnalysisState.PARTIAL else VaultVisualAnalysisState.COMPLETE,
            warnings = if (partial) listOf("The model did not return usable analysis for every selected page.") else emptyList()
        )
    }

    private suspend fun awaitJobResult(
        base: String,
        token: String,
        jobId: String,
        onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
    ): JSONObject {
        val url = validatedEndpoint(base, "v1/visual-analysis/jobs/$jobId")
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(5)
        var lastReportedStatus: VaultVisualAnalysisJobStatus? = null
        while (System.nanoTime() < deadline) {
            val poll = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .get()
                .build()
            val response = execute(poll)
            if (response.code !in 200..299) {
                throw IOException("The backend could not retrieve visual-analysis job status (HTTP ${response.code}).")
            }
            val status = JSONObject(response.body)
            if (status.optString("job_id") != jobId) {
                throw IOException("The backend returned status for a different visual-analysis job.")
            }
            val statusName = status.optString("status")
            val lifecycle = when (statusName) {
                "PENDING" -> VaultVisualAnalysisJobStatus.PENDING
                "RUNNING" -> VaultVisualAnalysisJobStatus.RUNNING
                "CANCEL_REQUESTED" -> VaultVisualAnalysisJobStatus.CANCEL_REQUESTED
                "SUCCEEDED" -> VaultVisualAnalysisJobStatus.SUCCEEDED
                "FAILED" -> VaultVisualAnalysisJobStatus.FAILED
                "CANCELLED" -> VaultVisualAnalysisJobStatus.CANCELLED
                "OUTCOME_UNKNOWN" -> VaultVisualAnalysisJobStatus.OUTCOME_UNKNOWN
                else -> throw IOException("The backend returned an unknown visual-analysis job state.")
            }
            if (lifecycle != lastReportedStatus) {
                onJobProgress(VaultVisualAnalysisJobProgress(
                    jobId = jobId,
                    status = lifecycle,
                    updatedAtEpochMillis = System.currentTimeMillis(),
                    errorCode = status.optString("error_code").takeIf { it.isNotBlank() && it != "null" }
                ))
                lastReportedStatus = lifecycle
            }
            when (statusName) {
                "SUCCEEDED" -> return status.optJSONObject("result")
                    ?: throw IOException("The completed visual-analysis job has no result.")
                "FAILED" -> throw IOException("Visual analysis failed (${status.optString("error_code", "unknown")}).")
                "CANCELLED" -> throw CancellationException("Visual analysis was cancelled.")
                "OUTCOME_UNKNOWN" -> throw IOException(
                    "The backend lost the provider-call outcome during restart. Review the source and confirm a new request before retrying."
                )
                "PENDING", "RUNNING", "CANCEL_REQUESTED" -> delay(750)
                else -> throw IOException("The backend returned an unknown visual-analysis job state.")
            }
        }
        throw IOException("Visual-analysis job $jobId is still running. Do not submit a duplicate request; the backend retains its state.")
    }

    private suspend fun execute(request: Request): HttpResult =
        suspendCancellableCoroutine { continuation ->
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resume(Result.failure(error))
                }
                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use {
                            val body = it.body ?: throw IOException("The backend returned an empty response.")
                            if (body.contentLength() > MAX_RESPONSE_BYTES) {
                                throw IOException("The backend visual response exceeded its size limit.")
                            }
                            val buffer = Buffer()
                            val source = body.source()
                            var total = 0L
                            while (true) {
                                val count = source.read(buffer, minOf(8192L, MAX_RESPONSE_BYTES - total + 1))
                                if (count == -1L) break
                                total += count
                                if (total > MAX_RESPONSE_BYTES) throw IOException("The backend visual response exceeded its size limit.")
                            }
                            Result.success(HttpResult(it.code, buffer.readUtf8()))
                        }
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }.getOrThrow()

    private suspend fun ensureCredentialProvisioned(base: String, token: String, apiKey: String) {
        val credentialUrl = validatedEndpoint(base, "v1/provider-credentials/openrouter")
        val statusRequest = Request.Builder()
            .url(credentialUrl)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .get()
            .build()
        val status = execute(statusRequest)
        if (status.code !in 200..299) {
            throw IOException("The backend could not check the saved OpenRouter credential.")
        }
        val fingerprintMac = Mac.getInstance("HmacSHA256")
        fingerprintMac.init(SecretKeySpec(apiKey.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val fingerprint = fingerprintMac.doFinal(
            "irminsul/provider-credential-fingerprint/v1".toByteArray(Charsets.UTF_8)
        ).joinToString("") { "%02x".format(it) }
        val current = JSONObject(status.body)
        if (current.optBoolean("configured") && current.optString("fingerprint") == fingerprint) return

        val provision = JSONObject()
            .put("provider_id", "openrouter")
            .put("api_key", apiKey)
            .toString()
        val request = Request.Builder()
            .url(credentialUrl)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .put(provision.toRequestBody(JSON))
            .build()
        val result = execute(request)
        if (result.code !in 200..299) {
            throw IOException("The backend could not securely provision the OpenRouter credential.")
        }
    }

    private fun validatedEndpoint(base: String, path: String): String {
        val parsed = base.toHttpUrlOrNull()
            ?: throw IOException("The configured Irminsul backend URL is invalid.")
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            parsed.query != null || parsed.fragment != null || parsed.encodedPath !in listOf("", "/")) {
            throw IOException("Remote visual analysis requires a trusted HTTPS backend origin.")
        }
        return parsed.newBuilder().addPathSegments(path).build().toString()
    }

    private data class HttpResult(val code: Int, val body: String)

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private const val MAX_REQUEST_BYTES = 20 * 1024 * 1024
        private const val MAX_RESPONSE_BYTES = 128 * 1024L
        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(80, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}
