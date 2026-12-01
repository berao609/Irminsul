package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantContextCompilerTest {
    private val generatedAt = Instant.parse("2026-12-01T10:00:00Z")
    private val compiler = AssistantContextCompiler(
        Clock.fixed(generatedAt, ZoneOffset.UTC)
    )

    @Test
    fun compileIncludesActiveStateAndOnlyRequestedSupportingSections() {
        val request = request(
            AssistantContextSection.OWNED_ROSTER,
            AssistantContextSection.DETERMINISTIC_RESULTS
        )
        val envelope = compiler.compile(
            request,
            listOf(
                provider(
                    contribution(
                        AssistantContextSection.ACTIVE_WORKING_STATE,
                        owner = "character-details",
                        state = AssistantContextDataState.AVAILABLE,
                        payload = objectOf("characterId" to number("10000002"))
                    ),
                    contribution(
                        AssistantContextSection.OWNED_ROSTER,
                        owner = "account-snapshot",
                        state = AssistantContextDataState.STALE,
                        payload = objectOf("count" to number("42"))
                    ),
                    contribution(
                        AssistantContextSection.DETERMINISTIC_RESULTS,
                        owner = "account-analysis",
                        state = AssistantContextDataState.PARTIAL,
                        payload = objectOf("recommendationCount" to number("2"))
                    ),
                    contribution(
                        AssistantContextSection.DAILY_NOTE,
                        owner = "daily-note",
                        state = AssistantContextDataState.AVAILABLE,
                        payload = objectOf("resin" to number("120"))
                    )
                )
            )
        )

        assertEquals(1, envelope.schemaVersion)
        assertEquals(generatedAt, envelope.generatedAt)
        assertEquals("character-details", envelope.activeFeatureId)
        assertEquals(
            listOf(
                AssistantContextSection.ACTIVE_WORKING_STATE,
                AssistantContextSection.OWNED_ROSTER,
                AssistantContextSection.DETERMINISTIC_RESULTS
            ),
            envelope.sections.map { it.section }
        )
        assertEquals(AssistantContextDataState.STALE, envelope.sections[1].state)
        assertEquals("account-snapshot", envelope.sections[1].source.sourceId)
        assertEquals(AssistantContextDataState.PARTIAL, envelope.sections[2].state)
    }

    @Test
    fun compileMarksRequestedSectionUnavailableWhenNoProviderSuppliesIt() {
        val envelope = compiler.compile(
            request(AssistantContextSection.MATERIAL_INVENTORY, activeFeatureId = "enhancement-calculator"),
            listOf(
                provider(
                    contribution(
                        AssistantContextSection.ACTIVE_WORKING_STATE,
                        owner = "enhancement-calculator",
                        state = AssistantContextDataState.AVAILABLE,
                        payload = objectOf("targetLevel" to number("90"))
                    )
                )
            )
        )

        val inventory = envelope.sections.single { it.section == AssistantContextSection.MATERIAL_INVENTORY }
        assertEquals(AssistantContextDataState.UNAVAILABLE, inventory.state)
        assertNull(inventory.payload)
        assertEquals(AssistantContextSourceKind.NONE, inventory.source.kind)
        assertTrue(inventory.message.orEmpty().contains("No context provider"))
    }

    @Test
    fun compileRejectsMissingActiveFeatureContribution() {
        expectIllegalArgument {
            compiler.compile(
                request(),
                listOf(
                    provider(
                        contribution(
                            AssistantContextSection.ACTIVE_WORKING_STATE,
                            owner = "different-feature",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("selection" to string("wrong"))
                        )
                    )
                )
            )
        }
    }

    @Test
    fun compileRejectsDuplicateActiveContributions() {
        expectIllegalArgument {
            compiler.compile(
                request(),
                listOf(
                    provider(
                        contribution(
                            AssistantContextSection.ACTIVE_WORKING_STATE,
                            owner = "character-details",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("characterId" to number("1"))
                        ),
                        contribution(
                            AssistantContextSection.ACTIVE_WORKING_STATE,
                            owner = "character-details",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("characterId" to number("2"))
                        )
                    )
                )
            )
        }
    }

    @Test
    fun compileRejectsDuplicateRequestedFactContributions() {
        expectIllegalArgument {
            compiler.compile(
                request(AssistantContextSection.OWNED_ROSTER),
                listOf(
                    provider(
                        contribution(
                            AssistantContextSection.ACTIVE_WORKING_STATE,
                            owner = "character-details",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("characterId" to number("1"))
                        ),
                        contribution(
                            AssistantContextSection.OWNED_ROSTER,
                            owner = "snapshot-a",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("count" to number("10"))
                        ),
                        contribution(
                            AssistantContextSection.OWNED_ROSTER,
                            owner = "snapshot-b",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("count" to number("11"))
                        )
                    )
                )
            )
        }
    }

    @Test
    fun compileRejectsSensitiveFieldNamesEvenWhenNestedInArrays() {
        expectIllegalArgument {
            compiler.compile(
                request(),
                listOf(
                    provider(
                        contribution(
                            AssistantContextSection.ACTIVE_WORKING_STATE,
                            owner = "character-details",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf(
                                "selected" to StructuredData.ArrayValue(
                                    listOf(objectOf("api_key" to string("must-not-pass")))
                                )
                            )
                        )
                    )
                )
            )
        }
    }

    @Test
    fun failedContributionRequiresAnExplanationAndNoPayload() {
        expectIllegalArgument {
            contribution(
                AssistantContextSection.DAILY_NOTE,
                owner = "daily-note",
                state = AssistantContextDataState.FAILED
            )
        }
    }

    private fun request(
        vararg requested: AssistantContextSection,
        activeFeatureId: String = "character-details"
    ) =
        AssistantContextRequest(
            activeFeatureId = activeFeatureId,
            activeDestination = if (activeFeatureId == "enhancement-calculator") "tools.enhancement-calculator" else "visuals.character-details",
            requestedSections = requested.toSet()
        )

    private fun provider(vararg items: AssistantContextContribution) =
        AssistantContextProvider { items.toList() }

    private fun contribution(
        section: AssistantContextSection,
        owner: String,
        state: AssistantContextDataState,
        payload: StructuredData.ObjectValue? = null,
        message: String? = null
    ) = AssistantContextContribution(
        section = section,
        ownerId = owner,
        source = AssistantContextSource(
            sourceId = owner,
            kind = AssistantContextSourceKind.APP_STATE,
            capturedAt = generatedAt,
            provenance = "test fixture"
        ),
        state = state,
        payload = payload,
        message = message
    )

    private fun objectOf(vararg fields: Pair<String, StructuredData>) =
        StructuredData.ObjectValue(fields.toMap())

    private fun string(value: String) = StructuredData.StringValue(value)
    private fun number(value: String) = StructuredData.NumberValue(value)

    private fun expectIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
