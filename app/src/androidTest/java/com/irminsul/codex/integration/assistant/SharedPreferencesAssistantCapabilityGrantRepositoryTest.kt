package com.irminsul.codex.integration.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrant
import com.irminsul.codex.domain.assistant.AssistantCapabilityPermission
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedPreferencesAssistantCapabilityGrantRepositoryTest {
    @Test
    fun grantsPersistAcrossRepositoryInstancesAndRevokeImmediately() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("irminsul_capability_grants", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val grant = AssistantCapabilityGrant(
            "mcp.example-server",
            "1.2.0",
            setOf(
                AssistantCapabilityPermission.NETWORK_ACCESS,
                AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT
            )
        )
        SharedPreferencesAssistantCapabilityGrantRepository(context).save(grant)
        assertEquals(
            listOf(grant),
            SharedPreferencesAssistantCapabilityGrantRepository(context).loadAll()
        )
        SharedPreferencesAssistantCapabilityGrantRepository(context).revoke(grant.capabilityId)
        assertTrue(SharedPreferencesAssistantCapabilityGrantRepository(context).loadAll().isEmpty())
    }

    @Test
    fun revocationWaitsForAdmittedEffectAndBlocksSubsequentAdmission() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("irminsul_capability_grants", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val repository = SharedPreferencesAssistantCapabilityGrantRepository(context)
        val grant = AssistantCapabilityGrant(
            "mcp.admission-test",
            "1",
            setOf(
                AssistantCapabilityPermission.NETWORK_ACCESS,
                AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT
            )
        )
        repository.save(grant)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val execution = async {
            repository.withActiveGrant(grant.capabilityId, grant.manifestVersion, grant.permissions) {
                entered.complete(Unit)
                release.await()
                "effect-finished"
            }
        }
        entered.await()
        val revocation = async { repository.revoke(grant.capabilityId) }
        yield()
        assertTrue("Revocation must wait for the admitted effect", !revocation.isCompleted)
        release.complete(Unit)
        assertEquals(
            com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Admitted("effect-finished"),
            execution.await()
        )
        revocation.await()
        val afterRevoke = repository.withActiveGrant(
            grant.capabilityId, grant.manifestVersion, grant.permissions
        ) { "must-not-run" }
        assertEquals(
            com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Denied,
            afterRevoke
        )
    }

    @Test
    fun unknownStoredPermissionFailsClosed() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("irminsul_capability_grants", Context.MODE_PRIVATE)
        preferences.edit()
            .putString("grant.mcp.corrupt.version", "1")
            .putStringSet("grant.mcp.corrupt.permissions", setOf("NETWORK_ACCESS", "UNKNOWN_PERMISSION"))
            .commit()
        val grants = SharedPreferencesAssistantCapabilityGrantRepository(context).loadAll()
        assertTrue(grants.none { it.capabilityId == "mcp.corrupt" })
        preferences.edit().remove("grant.mcp.corrupt.version")
            .remove("grant.mcp.corrupt.permissions").commit()
        Unit
    }
}
