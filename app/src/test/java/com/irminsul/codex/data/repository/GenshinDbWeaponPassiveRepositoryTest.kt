package com.irminsul.codex.data.repository

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking

class GenshinDbWeaponPassiveRepositoryTest {
    @Test
    fun requestsSelectedRefinementAndCachesSuccessfulResult() = runBlocking {
        val requests = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    """{"effectName":"Example Passive","r3":{"description":"Refinement three effect"}}"""
                        .toResponseBody("application/json".toMediaType())
                )
                .build()
        }.build()
        val repository = GenshinDbWeaponPassiveRepository(client)

        val first = repository.getPassive("Wolf's Gravestone", 3)
        val second = repository.getPassive("Wolf's Gravestone", 3)

        assertNotNull(first)
        assertEquals("Example Passive", first?.name)
        assertEquals("Refinement three effect", first?.description)
        assertEquals(first, second)
        assertEquals(1, requests.get())
    }

    @Test
    fun returnsNullForHttpFailure() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(503)
                .message("Unavailable")
                .body("{}".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        assertNull(GenshinDbWeaponPassiveRepository(client).getPassive("Example Weapon", 1))
    }

    @Test
    fun rejectsResponseLargerThanConfiguredLimit() = runBlocking {
        val oversized = " ".repeat(1_048_577)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(oversized.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        assertNull(GenshinDbWeaponPassiveRepository(client).getPassive("Example Weapon", 1))
    }

    @Test
    fun parsesWrappedAndRefinementMapResults() {
        val repository = GenshinDbWeaponPassiveRepository()
        val result = repository.parse(
            """{"result":{"effectName":"Example","refinement":{"5":{"description":"R5 effect"}}}}""",
            5
        )

        assertEquals("R5 effect", result?.description)
    }
}
