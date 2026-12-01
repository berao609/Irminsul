package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.AccountSectionMetadata
import com.irminsul.codex.domain.model.ArtifactSnapshot
import com.irminsul.codex.domain.model.CharacterSnapshot
import com.irminsul.codex.domain.model.DataValue
import com.irminsul.codex.domain.model.SectionStatus
import com.irminsul.codex.domain.model.StatValueSnapshot
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.model.WeaponSnapshot
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterDetailsAssistantContextProviderTest {
    private val capturedAt = Instant.parse("2026-12-01T10:00:00Z")
    private val retrievedAt = Instant.parse("2026-11-30T09:00:00Z")
    private val clock = Clock.fixed(capturedAt, ZoneOffset.UTC)
    private val character = CharacterSnapshot(
        id = 10000002,
        name = "Furina",
        level = 90,
        rarity = 5,
        element = "Hydro",
        friendshipLevel = 10,
        activeConstellationCount = 2,
        weapon = DataValue.Available(
            WeaponSnapshot(
                id = 12401,
                name = "Splendor of Tranquil Waters",
                icon = null,
                type = 1,
                rarity = 5,
                level = 90,
                ascensionLevel = 6,
                typeName = "Sword",
                description = "A weapon description.",
                refinementLevel = 1,
                mainProperty = StatValueSnapshot(ATTACK_PROPERTY, "ATK", "44", null, "542", null, null),
                subProperty = StatValueSnapshot(ENERGY_PROPERTY, "Energy Recharge", null, null, "30.6%", null, null)
            ),
            retrievedAt
        ),
        artifacts = DataValue.Available(
            listOf(
                ArtifactSnapshot(
                    id = 1,
                    name = "Golden Troupe",
                    icon = null,
                    slot = 1,
                    slotName = "Flower of Life",
                    rarity = 5,
                    level = 20,
                    set = null,
                    mainProperty = StatValueSnapshot(HP_PROPERTY, "HP", null, null, "4780", null, null),
                    subProperties = emptyList()
                )
            ),
            retrievedAt
        ),
        selectedProperties = listOf(
            StatValueSnapshot(HP_PROPERTY, "HP", "10000", "5000", "15000", null, null)
        )
    )

    @Test
    fun providesSelectedCharacterAndStructuredBuildData() {
        val provider = provider(DataValue.Available(listOf(character), retrievedAt))
        val request = request()
        val contributions = provider.provide(request)

        assertEquals(
            listOf(
                AssistantContextSection.ACTIVE_WORKING_STATE,
                AssistantContextSection.CHARACTER_BUILD
            ),
            contributions.map { it.section }
        )
        val active = contributions[0]
        assertEquals(AssistantContextDataState.AVAILABLE, active.state)
        assertEquals(capturedAt, active.source.capturedAt)
        assertEquals(
            "visuals.character-details",
            (active.payload!!.fields["destination"] as StructuredData.StringValue).value
        )
        assertEquals(
            "Furina",
            (active.payload.fields["selectedCharacterName"] as StructuredData.StringValue).value
        )

        val build = contributions[1]
        assertEquals(AssistantContextDataState.AVAILABLE, build.state)
        assertEquals(retrievedAt, build.source.retrievedAt)
        assertEquals(retrievedAt, build.source.lastSuccessfulRetrievedAt)
        assertEquals(
            "local-test-snapshot",
            build.source.provenance
        )
        val payload = build.payload!!
        assertEquals(
            "Splendor of Tranquil Waters",
            nestedString(payload, "weapon", "value", "name")
        )
        assertEquals("Golden Troupe", nestedString(payload, "artifacts", "items", "0", "name"))
        assertEquals("15000", nestedString(payload, "selectedStats", "0", "final"))
        assertTrue(payload.fields.containsKey("talents"))
        assertTrue(payload.fields.containsKey("constellations"))
    }

    @Test
    fun staleRosterRemainsStaleAndRetainsAvailableCharacterPayload() {
        val staleAt = Instant.parse("2026-11-29T08:00:00Z")
        val contributions = provider(
            DataValue.Stale(listOf(character), staleAt),
            lastSuccessfulRetrievedAt = staleAt
        ).provide(request())
        val build = contributions.single { it.section == AssistantContextSection.CHARACTER_BUILD }

        assertEquals(AssistantContextDataState.STALE, build.state)
        assertEquals(staleAt, build.source.retrievedAt)
        assertEquals(staleAt, build.source.lastSuccessfulRetrievedAt)
        assertTrue(build.payload!!.fields.containsKey("id"))
    }

    @Test
    fun partialRosterMetadataIsPreserved() {
        val contributions = provider(
            DataValue.Available(listOf(character), retrievedAt),
            status = SectionStatus.PARTIAL
        ).provide(request())
        val build = contributions.single { it.section == AssistantContextSection.CHARACTER_BUILD }

        assertEquals(AssistantContextDataState.PARTIAL, build.state)
        assertTrue(build.payload!!.fields.containsKey("id"))
    }

    @Test
    fun missingAndFailedRosterStatesDoNotInventCharacterPayload() {
        val missing = provider(DataValue.Missing).provide(request())
            .single { it.section == AssistantContextSection.CHARACTER_BUILD }
        assertEquals(AssistantContextDataState.MISSING, missing.state)
        assertNull(missing.payload)

        val failed = provider(DataValue.Failed("Character retrieval failed.")).provide(request())
            .single { it.section == AssistantContextSection.CHARACTER_BUILD }
        assertEquals(AssistantContextDataState.FAILED, failed.state)
        assertNull(failed.payload)
        assertEquals("Character retrieval failed.", failed.message)
    }

    @Test
    fun requestedCharacterFallsBackToFirstDisplayedCharacter() {
        val contributions = provider(
            DataValue.Available(listOf(character), retrievedAt),
            selectedCharacterId = 999
        ).provide(request())
        val active = contributions.first()

        assertEquals(
            "10000002",
            (active.payload!!.fields["selectedCharacterId"] as StructuredData.NumberValue).value
        )
    }

    @Test
    fun providerDoesNotContributeOutsideCharacterDetailsFeature() {
        val contributions = provider(
            DataValue.Available(listOf(character), retrievedAt)
        ).provide(request(activeFeatureId = "enhancement-calculator"))

        assertTrue(contributions.isEmpty())
    }

    @Test
    fun compiledCharacterContextContainsNoCredentialFields() {
        val envelope = AssistantContextCompiler(clock).compile(
            request(AssistantContextSection.CHARACTER_BUILD),
            listOf(provider(DataValue.Available(listOf(character), retrievedAt)))
        )

        val build = envelope.sections.single { it.section == AssistantContextSection.CHARACTER_BUILD }
        assertEquals(AssistantContextDataState.AVAILABLE, build.state)
        assertFalse(build.payload!!.fields.keys.any { it.contains("cookie", ignoreCase = true) })
    }

    private fun provider(
        value: DataValue<List<CharacterSnapshot>>,
        status: SectionStatus = SectionStatus.SUCCESS,
        selectedCharacterId: Int? = character.id,
        lastSuccessfulRetrievedAt: Instant = retrievedAt
    ) = CharacterDetailsAssistantContextProvider(
        characters = value,
        sectionMetadata = AccountSectionMetadata(
            status = status,
            source = "local-test-snapshot",
            retrievedAt = retrievedAt,
            lastSuccessfulRetrievalAt = lastSuccessfulRetrievedAt
        ),
        selectedCharacterId = selectedCharacterId,
        clock = clock
    )

    private fun request(
        vararg sections: AssistantContextSection,
        activeFeatureId: String = CharacterDetailsAssistantContextProvider.FEATURE_ID
    ) = AssistantContextRequest(
        activeFeatureId = activeFeatureId,
        activeDestination = "visuals.character-details",
        requestedSections = sections.toSet()
    )

    private fun nestedString(
        root: StructuredData.ObjectValue,
        vararg path: String
    ): String {
        var current: StructuredData = root
        path.forEach { key ->
            current = when (current) {
                is StructuredData.ObjectValue -> current.fields.getValue(key)
                is StructuredData.ArrayValue -> current.items[key.toInt()]
                else -> error("Unexpected structured value at $key.")
            }
        }
        return (current as StructuredData.StringValue).value
    }

    companion object {
        private const val ATTACK_PROPERTY = 1
        private const val ENERGY_PROPERTY = 2
        private const val HP_PROPERTY = 3
    }
}
