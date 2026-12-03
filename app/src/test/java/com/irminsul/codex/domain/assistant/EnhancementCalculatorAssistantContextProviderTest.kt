package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancementCalculatorAssistantContextProviderTest {
    private val capturedAt = Instant.parse("2026-12-01T12:00:00Z")
    private val clock = Clock.fixed(capturedAt, ZoneOffset.UTC)

    @Test
    fun capturesCurrentCalculatorSelectionsAndTargets() {
        val contributions = provider().provide(request())
        val active = contributions.single { it.section == AssistantContextSection.ACTIVE_WORKING_STATE }

        assertEquals(AssistantContextDataState.AVAILABLE, active.state)
        assertEquals("Furina", string(active.payload!!, "selectedItemName"))
        assertEquals("90", string(active.payload, "targetLevel"))
        assertEquals("8", string(active.payload, "talentTargets", "1", "targetLevel"))
        assertEquals("Hydro", string(active.payload, "filters", "element"))
        assertEquals("AVAILABLE", string(active.payload, "catalogueState"))
    }

    @Test
    fun exposesOnlyDeterministicPlanOutputAsCalculationResult() {
        val result = provider().provide(request())
            .single { it.section == AssistantContextSection.DETERMINISTIC_RESULTS }

        assertEquals(AssistantContextDataState.AVAILABLE, result.state)
        assertEquals(
            "Deterministic application calculation",
            string(result.payload!!, "authority")
        )
        assertEquals("46", string(result.payload, "materials", "0", "required"))
    }

    @Test
    fun doesNotInventMaterialTotalsBeforeCalculation() {
        val result = provider(
            state = sampleState().copy(
                calculationState = EnhancementCalculatorWorkingState.CalculationState.NOT_RUN,
                materials = emptyList()
            )
        ).provide(request()).single { it.section == AssistantContextSection.DETERMINISTIC_RESULTS }

        assertEquals(AssistantContextDataState.UNAVAILABLE, result.state)
        assertNull(result.payload)
    }

    @Test
    fun preservesDeterministicCalculationFailureWithoutInventingResults() {
        val contributions = provider(
            state = sampleState().copy(
                calculationState = EnhancementCalculatorWorkingState.CalculationState.FAILED,
                calculationIssue = "Candidate cost data is incomplete.",
                materials = emptyList()
            )
        ).provide(request())
        val result = contributions.single { it.section == AssistantContextSection.DETERMINISTIC_RESULTS }
        val inventory = contributions.single { it.section == AssistantContextSection.MATERIAL_INVENTORY }

        assertEquals(AssistantContextDataState.FAILED, result.state)
        assertEquals("Candidate cost data is incomplete.", result.message)
        assertNull(result.payload)
        assertEquals(AssistantContextDataState.UNAVAILABLE, inventory.state)
        assertNull(inventory.payload)
    }

    @Test
    fun emptySuccessfulPlanDoesNotClaimInventoryIsMissing() {
        val contributions = provider(
            state = sampleState().copy(materials = emptyList())
        ).provide(request())
        val inventory = contributions.single { it.section == AssistantContextSection.MATERIAL_INVENTORY }

        assertEquals(AssistantContextDataState.UNAVAILABLE, inventory.state)
        assertNull(inventory.payload)
    }

    @Test
    fun preservesPartialInventoryAndUnknownQuantities() {
        val inventory = provider(
            state = sampleState().copy(
                materials = sampleState().materials.mapIndexed { index, material ->
                    material.copy(
                        ownedQuantity = if (index == 0) 12L else null,
                        inventoryLookupCompleted = index == 0
                    )
                }
            )
        ).provide(request()).single { it.section == AssistantContextSection.MATERIAL_INVENTORY }

        assertEquals(AssistantContextDataState.PARTIAL, inventory.state)
        assertEquals("12", string(inventory.payload!!, "materials", "0", "ownedQuantity"))
        assertEquals(StructuredData.NullValue, nested(inventory.payload, "materials", "1", "ownedQuantity"))
        assertFalse(
            (nested(inventory.payload, "materials", "1", "inventoryLookupCompleted") as StructuredData.BooleanValue).value
        )
    }

    @Test
    fun rejectsNoCredentialDataAndIgnoresOtherFeatures() {
        val provider = provider()
        assertTrue(provider.provide(request(activeFeatureId = "character-details")).isEmpty())

        val envelope = AssistantContextCompiler(clock).compile(request(), listOf(provider))
        val serializedKeys = envelope.sections.flatMap { it.payload?.fields?.keys.orEmpty() }
        assertFalse(serializedKeys.any { it.contains("cookie", ignoreCase = true) })
        assertFalse(serializedKeys.any { it.contains("credential", ignoreCase = true) })
    }

    private fun provider(state: EnhancementCalculatorWorkingState = sampleState()) =
        EnhancementCalculatorAssistantContextProvider(state, clock)

    private fun sampleState() = EnhancementCalculatorWorkingState(
        page = "PLAN",
        subjectType = "CHARACTER",
        selectedItemId = "10000046",
        selectedItemName = "Furina",
        selectedItemRarity = 5,
        currentLevel = 80,
        targetLevel = 90,
        currentAscensionRank = 5,
        talents = listOf(
            EnhancementCalculatorWorkingState.TalentTarget("Normal Attack", 1, 1),
            EnhancementCalculatorWorkingState.TalentTarget("Elemental Skill", 6, 8),
            EnhancementCalculatorWorkingState.TalentTarget("Elemental Burst", 8, 10)
        ),
        selectedElementFilter = "Hydro",
        selectedWeaponTypeFilter = null,
        selectedRarityFilter = null,
        ownedOnly = true,
        catalogueState = EnhancementCalculatorWorkingState.CatalogueState.AVAILABLE,
        calculationState = EnhancementCalculatorWorkingState.CalculationState.AVAILABLE,
        materials = listOf(
            EnhancementCalculatorWorkingState.Material("mat-1", "Talent Book", 46, 12, true),
            EnhancementCalculatorWorkingState.Material("mat-2", "Boss Material", 18, null, false)
        )
    )

    private fun request(activeFeatureId: String = EnhancementCalculatorAssistantContextProvider.FEATURE_ID) =
        AssistantContextRequest(
            activeFeatureId = activeFeatureId,
            activeDestination = "tools.enhancement-calculator",
            requestedSections = setOf(
                AssistantContextSection.DETERMINISTIC_RESULTS,
                AssistantContextSection.MATERIAL_INVENTORY
            )
        )

    private fun string(root: StructuredData.ObjectValue, vararg path: String): String =
        when (val value = nested(root, *path)) {
            is StructuredData.StringValue -> value.value
            is StructuredData.NumberValue -> value.value
            else -> error("Expected string or number at ${path.joinToString(".")}.")
        }

    private fun nested(root: StructuredData.ObjectValue, vararg path: String): StructuredData {
        var current: StructuredData = root
        path.forEach { key ->
            current = when (current) {
                is StructuredData.ObjectValue -> current.fields.getValue(key)
                is StructuredData.ArrayValue -> current.items[key.toInt()]
                else -> error("Unexpected structured value at $key.")
            }
        }
        return current
    }
}
