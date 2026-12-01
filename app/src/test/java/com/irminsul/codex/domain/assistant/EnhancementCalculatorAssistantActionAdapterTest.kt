package com.irminsul.codex.domain.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancementCalculatorAssistantActionAdapterTest {
    private val initial = EnhancementCalculatorConfig()

    @Test
    fun selectCharacterAndWeaponMapThroughSharedReducer() {
        val character = EnhancementCalculatorAssistantActionAdapter.apply(
            initial, EnhancementCalculatorAssistantAction.SelectCharacter("10000001")
        ) as EnhancementCalculatorAssistantActionResult.Accepted
        assertEquals(EnhancementCalculatorConfig.SubjectType.CHARACTER, character.state.subjectType)
        assertEquals("10000001", character.state.selectedItemId)
        assertEquals(EnhancementCalculatorConfig.Page.PLAN, character.state.page)

        val weapon = EnhancementCalculatorAssistantActionAdapter.apply(
            character.state, EnhancementCalculatorAssistantAction.SelectWeapon("weapon-1")
        ) as EnhancementCalculatorAssistantActionResult.Accepted
        assertEquals(EnhancementCalculatorConfig.SubjectType.WEAPON, weapon.state.subjectType)
        assertEquals("weapon-1", weapon.state.selectedItemId)
    }

    @Test
    fun setTargetsAndClearSelectionAreReducerOwned() {
        val selected = EnhancementCalculatorAssistantActionAdapter.apply(
            initial, EnhancementCalculatorAssistantAction.SelectCharacter("character-1")
        ) as EnhancementCalculatorAssistantActionResult.Accepted
        val levels = EnhancementCalculatorAssistantActionAdapter.apply(
            selected.state, EnhancementCalculatorAssistantAction.SetLevelTargets(40, 90, 4)
        ) as EnhancementCalculatorAssistantActionResult.Accepted
        assertEquals(40, levels.state.currentLevel)
        assertEquals(90, levels.state.targetLevel)
        assertEquals(4, levels.state.currentAscensionRank)

        val talents = EnhancementCalculatorAssistantActionAdapter.apply(
            levels.state, EnhancementCalculatorAssistantAction.SetTalentTargets(6, 10, 8, 10, 8, 10)
        ) as EnhancementCalculatorAssistantActionResult.Accepted
        assertEquals(6, talents.state.normalCurrent)
        assertEquals(8, talents.state.skillCurrent)
        assertEquals(10, talents.state.burstTarget)

        val cleared = EnhancementCalculatorAssistantActionAdapter.apply(
            talents.state, EnhancementCalculatorAssistantAction.ClearSelection
        ) as EnhancementCalculatorAssistantActionResult.Accepted
        assertEquals(null, cleared.state.selectedItemId)
        assertEquals(EnhancementCalculatorConfig.Page.CHOOSE_TYPE, cleared.state.page)
        assertEquals(1, cleared.state.currentLevel)
        assertEquals(90, cleared.state.targetLevel)
    }

    @Test
    fun invalidTargetsAreRejectedAndOriginalStatePreserved() {
        val selected = EnhancementCalculatorAssistantActionAdapter.apply(
            initial, EnhancementCalculatorAssistantAction.SelectCharacter("character-1")
        ) as EnhancementCalculatorAssistantActionResult.Accepted
        val result = EnhancementCalculatorAssistantActionAdapter.apply(
            selected.state, EnhancementCalculatorAssistantAction.SetLevelTargets(91, 90, 7)
        )
        assertTrue(result is EnhancementCalculatorAssistantActionResult.Rejected)
        val rejected = result as EnhancementCalculatorAssistantActionResult.Rejected
        assertTrue(rejected.reason.isNotBlank())
        assertEquals(selected.state, rejected.state)
    }

    @Test
    fun invalidSelectionAndWeaponTalentTargetsAreRejected() {
        val blank = EnhancementCalculatorAssistantActionAdapter.apply(
            initial, EnhancementCalculatorAssistantAction.SelectCharacter(" ")
        )
        assertTrue(blank is EnhancementCalculatorAssistantActionResult.Rejected)

        val weapon = EnhancementCalculatorAssistantActionAdapter.apply(
            initial, EnhancementCalculatorAssistantAction.SelectWeapon("weapon-1")
        ) as EnhancementCalculatorAssistantActionResult.Accepted
        val talents = EnhancementCalculatorAssistantActionAdapter.apply(
            weapon.state, EnhancementCalculatorAssistantAction.SetTalentTargets(1, 10, 1, 10, 1, 10)
        )
        assertTrue(talents is EnhancementCalculatorAssistantActionResult.Rejected)
        assertEquals(weapon.state, (talents as EnhancementCalculatorAssistantActionResult.Rejected).state)
    }
}
