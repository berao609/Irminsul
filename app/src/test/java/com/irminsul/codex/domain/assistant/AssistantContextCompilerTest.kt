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
    private val compiler = AssistantContextCompiler(Clock.fixed(generatedAt, ZoneOffset.UTC))

    @Test
    fun compileIncludesActiveStateAndOnlyRequestedSupportingSections() {
        val request = request(AssistantContextSection.MEMORY, AssistantContextSection.DETERMINISTIC_RESULTS)
        val envelope = compiler.compile(
            request,
            listOf(
                provider(
                    contribution(
                        AssistantContextSection.ACTIVE_WORKING_STATE,
                        owner = "assistant",
                        state = AssistantContextDataState.AVAILABLE,
                        payload = objectOf("activeTask" to string("review notes"))
                    ),
                    contribution(
                        AssistantContextSection.MEMORY,
                        owner = "memory-store",
                        state = AssistantContextDataState.STALE,
                        payload = objectOf("recordCount" to number("42"))
                    ),
                    contribution(
                        AssistantContextSection.DETERMINISTIC_RESULTS,
                        owner = "project-planner",
                        state = AssistantContextDataState.PARTIAL,
                        payload = objectOf("openTaskCount" to number("2"))
                    ),
                    contribution(
                        AssistantContextSection.KNOWLEDGE,
                        owner = "knowledge-store",
                        state = AssistantContextDataState.AVAILABLE,
                        payload = objectOf("entityCount" to number("9"))
                    )
                )
            )
        )

        assertEquals(1, envelope.schemaVersion)
        assertEquals(generatedAt, envelope.generatedAt)
        assertEquals("assistant", envelope.activeFeatureId)
        assertEquals(
            listOf(
                AssistantContextSection.ACTIVE_WORKING_STATE,
                AssistantContextSection.MEMORY,
                AssistantContextSection.DETERMINISTIC_RESULTS
            ),
            envelope.sections.map { it.section }
        )
        assertEquals(AssistantContextDataState.STALE, envelope.sections[1].state)
        assertEquals("memory-store", envelope.sections[1].source.sourceId)
        assertEquals(AssistantContextDataState.PARTIAL, envelope.sections[2].state)
    }

    @Test
    fun compileMarksRequestedSectionUnavailableWhenNoProviderSuppliesIt() {
        val envelope = compiler.compile(
            request(AssistantContextSection.PROJECTS, activeFeatureId = "project-workspace"),
            listOf(
                provider(
                    contribution(
                        AssistantContextSection.ACTIVE_WORKING_STATE,
                        owner = "project-workspace",
                        state = AssistantContextDataState.AVAILABLE,
                        payload = objectOf("projectId" to string("project-1"))
                    )
                )
            )
        )

        val projects = envelope.sections.single { it.section == AssistantContextSection.PROJECTS }
        assertEquals(AssistantContextDataState.UNAVAILABLE, projects.state)
        assertNull(projects.payload)
        assertEquals(AssistantContextSourceKind.NONE, projects.source.kind)
        assertTrue(projects.message.orEmpty().contains("No context provider"))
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
                            owner = "assistant",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("selection" to string("one"))
                        ),
                        contribution(
                            AssistantContextSection.ACTIVE_WORKING_STATE,
                            owner = "assistant",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("selection" to string("two"))
                        )
                    )
                )
            )
        }
    }

    @Test
    fun compileRejectsDuplicateRequestedContributions() {
        expectIllegalArgument {
            compiler.compile(
                request(AssistantContextSection.MEMORY),
                listOf(
                    provider(
                        contribution(
                            AssistantContextSection.ACTIVE_WORKING_STATE,
                            owner = "assistant",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("active" to string("yes"))
                        ),
                        contribution(
                            AssistantContextSection.MEMORY,
                            owner = "memory-a",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf("count" to number("10"))
                        ),
                        contribution(
                            AssistantContextSection.MEMORY,
                            owner = "memory-b",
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
                            owner = "assistant",
                            state = AssistantContextDataState.AVAILABLE,
                            payload = objectOf(
                                "items" to StructuredData.ArrayValue(
                                    listOf(objectOf("apiKey" to string("never-send")))
                                )
                            )
                        )
                    )
                )
            )
        }
    }

    private fun request(
        vararg sections: AssistantContextSection,
        activeFeatureId: String = "assistant"
    ) = AssistantContextRequest(
        activeFeatureId = activeFeatureId,
        activeDestination = activeFeatureId,
        requestedSections = sections.toSet()
    )

    private fun provider(vararg values: AssistantContextContribution) =
        AssistantContextProvider { values.toList() }

    private fun contribution(
        section: AssistantContextSection,
        owner: String,
        state: AssistantContextDataState,
        payload: StructuredData.ObjectValue
    ) = AssistantContextContribution(
        section = section,
        ownerId = owner,
        source = AssistantContextSource(
            sourceId = owner,
            kind = when (section) {
                AssistantContextSection.ACTIVE_WORKING_STATE -> AssistantContextSourceKind.APP_STATE
                AssistantContextSection.MEMORY,
                AssistantContextSection.KNOWLEDGE -> AssistantContextSourceKind.LOCAL_MEMORY
                AssistantContextSection.PROJECTS,
                AssistantContextSection.TASKS -> AssistantContextSourceKind.PROJECT_STORE
                else -> AssistantContextSourceKind.EXTERNAL_INTEGRATION
            },
            provenance = "test fixture"
        ),
        state = state,
        payload = payload
    )

    private fun objectOf(vararg values: Pair<String, StructuredData>) =
        StructuredData.ObjectValue(values.toMap())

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
