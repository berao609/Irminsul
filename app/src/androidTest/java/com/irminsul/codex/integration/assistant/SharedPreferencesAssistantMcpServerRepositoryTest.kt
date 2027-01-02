package com.irminsul.codex.integration.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.assistant.AssistantMcpServerConfiguration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedPreferencesAssistantMcpServerRepositoryTest {
    private lateinit var context: Context
    private lateinit var repository: SharedPreferencesAssistantMcpServerRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("irminsul_mcp_servers", Context.MODE_PRIVATE)
            .edit().clear().commit()
        repository = SharedPreferencesAssistantMcpServerRepository(context)
    }

    @Test
    fun savesListsAndUpdatesServerConfiguration() = runTest {
        repository.save(server())
        assertEquals(listOf(server()), repository.list())

        repository.save(server().copy(displayName = "Updated", enabled = true))
        assertEquals("Updated", repository.list().single().displayName)
        assertEquals(true, repository.list().single().enabled)
    }

    @Test
    fun deleteRemovesOnlyTheSelectedServer() = runTest {
        repository.save(server("alpha"))
        repository.save(server("beta"))

        repository.delete("alpha")

        assertEquals(listOf("beta"), repository.list().map { it.serverId })
    }

    @Test
    fun activeConfigurationAdmissionRejectsDisabledChangedOrRemovedServer() = runTest {
        val configured = server().copy(enabled = true)
        repository.save(configured)
        var calls = 0

        val admitted = repository.withActiveConfiguration(configured) {
            calls++
            "called"
        }
        assertTrue(admitted is com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Admitted)
        assertEquals(1, calls)

        repository.save(configured.copy(enabled = false))
        val disabled = repository.withActiveConfiguration(configured) { calls++; "unexpected" }
        assertEquals(com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Denied, disabled)

        repository.save(configured.copy(endpoint = "https://other.example.com/v1"))
        val replaced = repository.withActiveConfiguration(configured) { calls++; "unexpected" }
        assertEquals(com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Denied, replaced)

        repository.delete(configured.serverId)
        val removed = repository.withActiveConfiguration(configured) { calls++; "unexpected" }
        assertEquals(com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Denied, removed)
        assertEquals(1, calls)
    }

    @Test
    fun serverRemovalWaitsForAnAlreadyAdmittedEffectToFinish() = runTest {
        val configured = server().copy(enabled = true)
        repository.save(configured)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val effect = async {
            repository.withActiveConfiguration(configured) {
                started.complete(Unit)
                release.await()
                "completed"
            }
        }
        started.await()

        val removal = async {
            repository.delete(configured.serverId)
        }
        runCurrent()
        assertFalse(removal.isCompleted)

        release.complete(Unit)
        val admission = effect.await()
        removal.await()

        assertTrue(admission is com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Admitted)
        assertTrue(repository.list().isEmpty())
    }

    @Test
    fun malformedStoredCatalogueFailsClosed() = runTest {
        context.getSharedPreferences("irminsul_mcp_servers", Context.MODE_PRIVATE)
            .edit().putString("servers_v1", "not-json").commit()

        assertThrows(Exception::class.java) {
            kotlinx.coroutines.runBlocking { repository.list() }
        }
    }

    @Test
    fun catalogueIsBounded() = runTest {
        repeat(32) { index -> repository.save(server("server$index")) }
        assertEquals(32, repository.list().size)

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { repository.save(server("overflow")) }
        }
    }

    private fun server(id: String = "research") = AssistantMcpServerConfiguration.create(
        serverId = id,
        displayName = "Research",
        endpoint = "https://mcp.example.com/v1",
        credentialReference = "credential:mcp:$id"
    )
}
