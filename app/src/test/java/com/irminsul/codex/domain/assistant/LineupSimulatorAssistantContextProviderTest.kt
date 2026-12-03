package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.AccountSectionMetadata
import com.irminsul.codex.domain.model.CharacterSnapshot
import com.irminsul.codex.domain.model.DataValue
import com.irminsul.codex.domain.model.SectionStatus
import com.irminsul.codex.domain.model.StructuredData
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LineupSimulatorAssistantContextProviderTest {
    private val capturedAt = Instant.parse("2026-12-01T12:00:00Z")
    private val retrievedAt = Instant.parse("2026-11-30T09:00:00Z")
    private val clock = Clock.fixed(capturedAt, ZoneOffset.UTC)
    private val furina = CharacterSnapshot(id = 10000046, name = "Furina", level = 90, rarity = 5, element = "Hydro", friendshipLevel = null, activeConstellationCount = null)
    private val yelan = CharacterSnapshot(id = 10000060, name = "Yelan", level = 80, rarity = 5, element = "Hydro", friendshipLevel = null, activeConstellationCount = null)

    @Test
    fun capturesOrderedSelectionAndOwnedRoster() {
        val contributions = provider(
            DataValue.Available(listOf(furina, yelan), retrievedAt),
            selectedIds = listOf(yelan.id, furina.id)
        ).provide(request())
        val active = contributions.single { it.section == AssistantContextSection.ACTIVE_WORKING_STATE }
        val roster = contributions.single { it.section == AssistantContextSection.OWNED_ROSTER }

        assertEquals(AssistantContextDataState.AVAILABLE, active.state)
        assertEquals("2", nestedString(active.payload!!, "selectedCount"))
        assertEquals(yelan.id.toString(), nestedString(active.payload, "selectedCharacterIds", "0"))
        assertEquals("Arrangement only; combat strength, roles, rotations, and synergy are not evaluated.", nestedString(active.payload, "analysisScope"))
        assertEquals(AssistantContextDataState.AVAILABLE, roster.state)
        assertEquals("Furina", nestedString(roster.payload!!, "characters", "0", "name"))
        assertEquals("true", nestedString(roster.payload, "characters", "1", "isSelected"))
        assertEquals(retrievedAt, roster.source.retrievedAt)
    }

    @Test
    fun staleRosterRemainsStaleAndRetainsItsPayload() {
        val staleAt = Instant.parse("2026-11-29T08:00:00Z")
        val roster = provider(
            DataValue.Stale(listOf(furina), staleAt),
            selectedIds = listOf(furina.id),
            lastSuccessfulRetrievedAt = staleAt
        ).provide(request()).single { it.section == AssistantContextSection.OWNED_ROSTER }

        assertEquals(AssistantContextDataState.STALE, roster.state)
        assertEquals(staleAt, roster.source.retrievedAt)
        assertTrue(roster.payload!!.fields.containsKey("characters"))
    }

    @Test
    fun partialRosterMetadataRemainsPartial() {
        val roster = provider(
            DataValue.Available(listOf(furina), retrievedAt),
            status = SectionStatus.PARTIAL
        ).provide(request()).single { it.section == AssistantContextSection.OWNED_ROSTER }

        assertEquals(AssistantContextDataState.PARTIAL, roster.state)
        assertTrue(roster.payload!!.fields.containsKey("characters"))
    }

    @Test
    fun missingUnavailableAndFailedRosterStatesHaveNoInventedPayload() {
        val missing = provider(DataValue.Missing).provide(request()).last()
        assertEquals(AssistantContextDataState.MISSING, missing.state)
        assertNull(missing.payload)

        val unavailable = provider(DataValue.Unavailable).provide(request()).last()
        assertEquals(AssistantContextDataState.UNAVAILABLE, unavailable.state)
        assertNull(unavailable.payload)

        val failed = provider(DataValue.Failed("Roster retrieval failed.")).provide(request()).last()
        assertEquals(AssistantContextDataState.FAILED, failed.state)
        assertEquals("Roster retrieval failed.", failed.message)
        assertNull(failed.payload)
    }

    @Test
    fun keepsSelectedIdsWhenRosterIsUnavailable() {
        val contributions = provider(
            DataValue.Unavailable,
            selectedIds = listOf(furina.id, yelan.id)
        ).provide(request())
        val active = contributions.first()
        val roster = contributions.last()

        assertEquals("2", nestedString(active.payload!!, "selectedCount"))
        assertEquals(furina.id.toString(), nestedString(active.payload, "selectedCharacterIds", "0"))
        assertEquals(AssistantContextDataState.UNAVAILABLE, roster.state)
        assertNull(roster.payload)
    }

    @Test
    fun unresolvedSelectionIsExplicitAndMakesRosterPartial() {
        val contributions = provider(
            DataValue.Available(listOf(furina), retrievedAt),
            selectedIds = listOf(furina.id, 999)
        ).provide(request())
        val active = contributions.first()
        val roster = contributions.last()

        assertEquals("999", nestedString(active.payload!!, "unresolvedSelectedCharacterIds", "0"))
        assertEquals(AssistantContextDataState.PARTIAL, roster.state)
        assertEquals("999", nestedString(roster.payload!!, "unresolvedSelectedCharacterIds", "0"))
    }

    @Test
    fun providerIgnoresOtherFeaturesAndCompiledContextContainsNoCredentials() {
        val provider = provider(DataValue.Available(listOf(furina, yelan), retrievedAt), listOf(furina.id))
        assertTrue(provider.provide(request(activeFeatureId = "character-details")).isEmpty())

        val envelope = AssistantContextCompiler(clock).compile(
            request(),
            listOf(provider)
        )
        val roster = envelope.sections.single { it.section == AssistantContextSection.OWNED_ROSTER }
        assertFalse(roster.payload!!.fields.keys.any { it.contains("cookie", ignoreCase = true) })
        assertFalse(roster.payload.fields.keys.any { it.contains("credential", ignoreCase = true) })
    }

    private fun provider(
        value: DataValue<List<CharacterSnapshot>>,
        selectedIds: List<Int> = emptyList(),
        status: SectionStatus = SectionStatus.SUCCESS,
        lastSuccessfulRetrievedAt: Instant = retrievedAt
    ) = LineupSimulatorAssistantContextProvider(
        roster = value,
        sectionMetadata = AccountSectionMetadata(
            status = status,
            source = "local-test-snapshot",
            retrievedAt = retrievedAt,
            lastSuccessfulRetrievalAt = lastSuccessfulRetrievedAt
        ),
        selectedCharacterIds = selectedIds,
        clock = clock
    )

    private fun request(activeFeatureId: String = LineupSimulatorAssistantContextProvider.FEATURE_ID) =
        AssistantContextRequest(
            activeFeatureId = activeFeatureId,
            activeDestination = "tools.lineup-simulator",
            requestedSections = setOf(AssistantContextSection.OWNED_ROSTER)
        )

    private fun nestedString(root: StructuredData.ObjectValue, vararg path: String): String {
        var current: StructuredData = root
        path.forEach { key ->
            current = when (current) {
                is StructuredData.ObjectValue -> current.fields.getValue(key)
                is StructuredData.ArrayValue -> current.items[key.toInt()]
                is StructuredData.BooleanValue -> return current.value.toString()
                else -> error("Unexpected structured value at $key.")
            }
        }
        return when (current) {
            is StructuredData.StringValue -> current.value
            is StructuredData.NumberValue -> current.value
            is StructuredData.BooleanValue -> current.value.toString()
            else -> error("Expected scalar at ${path.joinToString(".")}.")
        }
    }
}
