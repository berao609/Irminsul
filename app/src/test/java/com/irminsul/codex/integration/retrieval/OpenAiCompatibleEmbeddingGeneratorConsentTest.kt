package com.irminsul.codex.integration.retrieval

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatibleEmbeddingGeneratorConsentTest {
    @Test
    fun consentRevokedDuringNetworkRequestPreventsVectorsFromBeingReturned() = runBlocking {
        val original = EmbeddingEndpointConfiguration(
            endpoint = "https://embeddings.example.test/v1",
            modelId = "test-model",
            apiKey = "test-secret"
        )
        var current: EmbeddingEndpointConfiguration? = original
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                current = null
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"data":[{"index":0,"embedding":[1.0,0.0]}]}"""
                        .toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val generator = OpenAiCompatibleEmbeddingGenerator({ current }, client)

        var rejected = false
        try {
            generator.embed(listOf("private source text"), original.indexModelId)
        } catch (failure: IllegalStateException) {
            rejected = failure.message?.contains("revoked") == true
        }
        assertTrue("A response must not be accepted after consent is revoked.", rejected)
    }

    @Test
    fun credentialReplacementDuringNetworkRequestPreventsVectorsFromBeingReturned() = runBlocking {
        val original = EmbeddingEndpointConfiguration(
            endpoint = "https://embeddings.example.test/v1",
            modelId = "test-model",
            apiKey = "old-secret"
        )
        var current: EmbeddingEndpointConfiguration? = original
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                current = original.copy(apiKey = "replacement-secret")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"data":[{"index":0,"embedding":[1.0,0.0]}]}"""
                        .toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val generator = OpenAiCompatibleEmbeddingGenerator({ current }, client)

        var rejected = false
        try {
            generator.embed(listOf("private source text"), original.indexModelId)
        } catch (failure: IllegalArgumentException) {
            rejected = failure.message?.contains("changed") == true
        }
        assertTrue("A response must not be accepted after credentials change.", rejected)
    }
}
