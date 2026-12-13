package com.irminsul.codex.integration.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrant
import com.irminsul.codex.domain.assistant.AssistantCapabilityPermission
import kotlinx.coroutines.runBlocking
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
