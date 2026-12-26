package com.irminsul.codex.integration.agent

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.agent.AgentSpecialistAvailability
import com.irminsul.codex.domain.agent.AgentSpecialistEligibilityPolicy
import com.irminsul.codex.domain.agent.AgentSpecialistKind
import com.irminsul.codex.domain.agent.AgentSpecialistManifest
import com.irminsul.codex.domain.agent.AgentSpecialistPreference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RoomAgentSpecialistPreferenceRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomAgentSpecialistPreferenceRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java).build()
        repository = RoomAgentSpecialistPreferenceRepository(database.agentSpecialistPreferenceDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun explicitChoiceRoundTripsAndIsObserved() = runBlocking {
        val manifest = optionalManifest()
        repository.setEnabled(manifest, enabled = false, updatedAtEpochMillis = 123L)

        val expected = AgentSpecialistPreference(manifest.id, false, 123L)
        assertEquals(expected, repository.getPreference(manifest.id))
        assertEquals(listOf(expected), repository.observePreferences().first())
        assertFalse(
            AgentSpecialistEligibilityPolicy.evaluate(
                manifest,
                repository.getPreference(manifest.id),
                AgentSpecialistAvailability.AVAILABLE
            ).eligible
        )
    }

    @Test
    fun clearingOverrideReturnsControlToCurrentManifestDefault() = runBlocking {
        val manifest = optionalManifest(defaultEnabled = false)
        repository.setEnabled(manifest, enabled = true, updatedAtEpochMillis = 456L)
        repository.clearOverride(manifest)

        assertEquals(null, repository.getPreference(manifest.id))
        assertFalse(
            AgentSpecialistEligibilityPolicy.evaluate(
                manifest,
                repository.getPreference(manifest.id),
                AgentSpecialistAvailability.AVAILABLE
            ).eligible
        )
    }

    @Test
    fun requiredBaselineCannotBeChangedOrGivenAnOverride() {
        val baseline = manifest(AgentSpecialistKind.GENERAL)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.setEnabled(baseline, false, 1L) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.clearOverride(baseline) }
        }
    }

    @Test
    fun preferenceForOneSpecialistDoesNotChangeAnother() = runBlocking {
        val first = optionalManifest(id = "irminsul.vision")
        val second = optionalManifest(id = "irminsul.document")
        repository.setEnabled(first, false, 1L)

        assertEquals(false, repository.getPreference(first.id)?.enabled)
        assertEquals(null, repository.getPreference(second.id))
        assertTrue(
            AgentSpecialistEligibilityPolicy.evaluate(
                second, null, AgentSpecialistAvailability.AVAILABLE
            ).eligible
        )
    }

    private fun optionalManifest(
        id: String = "irminsul.vision",
        defaultEnabled: Boolean = true
    ) = manifest(AgentSpecialistKind.SPECIALIST, id, defaultEnabled)

    private fun manifest(
        kind: AgentSpecialistKind,
        id: String = "irminsul.general",
        defaultEnabled: Boolean = true
    ) = AgentSpecialistManifest(
        id = id,
        name = "Test Agent",
        description = "Test capability",
        category = "test",
        version = 1,
        kind = kind,
        capabilities = setOf("test"),
        defaultEnabled = defaultEnabled
    )
}
