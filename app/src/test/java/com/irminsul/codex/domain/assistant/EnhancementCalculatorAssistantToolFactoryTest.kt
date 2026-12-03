package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancementCalculatorAssistantToolFactoryTest {
    @Test
    fun factoryRegistersBoundedCalculatorTools() {
        val state = EnhancementCalculatorConfig()
        val registry = AssistantToolRegistry(EnhancementCalculatorAssistantToolFactory.create({ state }, {}))

        assertEquals(
            listOf(
                "calculator.clear_selection",
                "calculator.select_character",
                "calculator.select_weapon",
                "calculator.set_level_targets",
                "calculator.set_talent_targets"
            ),
            registry.definitions().map { it.id }
        )
        assertTrue(registry.definitions().all { it.risk == AssistantToolRisk.REVERSIBLE })
    }

    @Test
    fun selectCharacterDispatchUsesReducerAndUpdatesSharedState() {
        var state = EnhancementCalculatorConfig()
        val registry = AssistantToolRegistry(EnhancementCalculatorAssistantToolFactory.create({ state }, { state = it }))
        val result = AssistantToolDispatcher(registry).dispatch(
            call("calculator.select_character", objectValue("characterId" to string("10000005"))),
            AssistantToolExecutionPolicy(canExecuteActions = true)
        )

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals("10000005", state.selectedItemId)
        assertEquals(EnhancementCalculatorConfig.SubjectType.CHARACTER, state.subjectType)
    }

    @Test
    fun invalidTargetsAreRejectedWithoutChangingState() {
        var state = EnhancementCalculatorConfig(selectedItemId = "10000005")
        val before = state
        val registry = AssistantToolRegistry(EnhancementCalculatorAssistantToolFactory.create({ state }, { state = it }))
        val result = AssistantToolDispatcher(registry).dispatch(
            call("calculator.set_level_targets", objectValue(
                "current" to number("80"), "target" to number("70"), "ascensionRank" to number("6")
            )),
            AssistantToolExecutionPolicy(canExecuteActions = true)
        )

        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, result.status)
        assertEquals(before, state)
    }

    @Test
    fun talentToolRejectsWeaponSelection() {
        var state = EnhancementCalculatorConfig(
            subjectType = EnhancementCalculatorConfig.SubjectType.WEAPON,
            selectedItemId = "weapon-1"
        )
        val registry = AssistantToolRegistry(EnhancementCalculatorAssistantToolFactory.create({ state }, { state = it }))
        val result = AssistantToolDispatcher(registry).dispatch(
            call("calculator.set_talent_targets", objectValue(
                "normalCurrent" to number("1"), "normalTarget" to number("2"),
                "skillCurrent" to number("1"), "skillTarget" to number("2"),
                "burstCurrent" to number("1"), "burstTarget" to number("2")
            )),
            AssistantToolExecutionPolicy(canExecuteActions = true)
        )

        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, result.status)
        assertEquals(EnhancementCalculatorConfig.SubjectType.WEAPON, state.subjectType)
    }

    @Test
    fun clearToolResetsSelectionAndTargets() {
        var state = EnhancementCalculatorConfig(
            page = EnhancementCalculatorConfig.Page.PLAN,
            selectedItemId = "10000005",
            currentLevel = 40,
            targetLevel = 80
        )
        val registry = AssistantToolRegistry(EnhancementCalculatorAssistantToolFactory.create({ state }, { state = it }))
        val result = AssistantToolDispatcher(registry).dispatch(
            call("calculator.clear_selection", objectValue()),
            AssistantToolExecutionPolicy(canExecuteActions = true)
        )

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals(EnhancementCalculatorConfig(), state)
    }

    private fun call(tool: String, args: StructuredData.ObjectValue) = AssistantToolCall("test-call", tool, args)
    private fun objectValue(vararg fields: Pair<String, StructuredData>) = StructuredData.ObjectValue(fields.toMap())
    private fun string(value: String) = StructuredData.StringValue(value)
    private fun number(value: String) = StructuredData.NumberValue(value)
}
