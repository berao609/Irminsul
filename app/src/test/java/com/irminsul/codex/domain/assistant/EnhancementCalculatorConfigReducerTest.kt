package com.irminsul.codex.domain.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancementCalculatorConfigReducerTest {
    private val initial = EnhancementCalculatorConfig()

    @Test
    fun selectingItemMovesToPlanAndSetsTypedTargets() {
        val result = EnhancementCalculatorConfigReducer.reduce(
            initial,
            EnhancementCalculatorConfigAction.SelectItem(
                itemId = "10000001",
                subject = EnhancementCalculatorConfig.SubjectType.CHARACTER,
                currentLevel = 40,
                targetLevel = 90,
                ascensionRank = 4,
                normalCurrent = 6,
                normalTarget = 10
            )
        )
        assertTrue(result is EnhancementCalculatorConfigResult.Accepted)
        val state = (result as EnhancementCalculatorConfigResult.Accepted).state
        assertEquals(EnhancementCalculatorConfig.Page.PLAN, state.page)
        assertEquals("10000001", state.selectedItemId)
        assertEquals(40, state.currentLevel)
        assertEquals(90, state.targetLevel)
        assertEquals(6, state.normalCurrent)
    }

    @Test
    fun reducerRejectsInvalidLevelRangeWithoutMutatingState() {
        val result = EnhancementCalculatorConfigReducer.reduce(
            initial,
            EnhancementCalculatorConfigAction.SetLevelTargets(91, 90, 7)
        )
        assertTrue(result is EnhancementCalculatorConfigResult.Rejected)
        assertEquals(1, initial.currentLevel)
        assertEquals(90, initial.targetLevel)
    }

    @Test
    fun reducerRejectsInvalidTalentTargets() {
        val result = EnhancementCalculatorConfigReducer.reduce(
            initial,
            EnhancementCalculatorConfigAction.SetTalentTargets(9, 8, 1, 10, 1, 10)
        )
        assertTrue(result is EnhancementCalculatorConfigResult.Rejected)
    }

    @Test
    fun reducerRejectsPlanNavigationWithoutSelection() {
        val result = EnhancementCalculatorConfigReducer.reduce(
            initial,
            EnhancementCalculatorConfigAction.Navigate(EnhancementCalculatorConfig.Page.PLAN)
        )
        assertTrue(result is EnhancementCalculatorConfigResult.Rejected)
    }

    @Test
    fun clearSelectionReturnsToInitialTargetDefaults() {
        val selected = EnhancementCalculatorConfigReducer.reduce(
            initial,
            EnhancementCalculatorConfigAction.SelectItem("weapon-1", EnhancementCalculatorConfig.SubjectType.WEAPON, 70, 90, 6)
        ) as EnhancementCalculatorConfigResult.Accepted
        val cleared = EnhancementCalculatorConfigReducer.reduce(
            selected.state,
            EnhancementCalculatorConfigAction.ClearSelection
        ) as EnhancementCalculatorConfigResult.Accepted
        assertEquals(EnhancementCalculatorConfig.Page.CHOOSE_TYPE, cleared.state.page)
        assertEquals(null, cleared.state.selectedItemId)
        assertEquals(1, cleared.state.currentLevel)
        assertEquals(90, cleared.state.targetLevel)
    }

    @Test
    fun choosingSubjectClearsSelectionAndOpensItemPicker() {
        val selected = EnhancementCalculatorConfigReducer.reduce(
            initial,
            EnhancementCalculatorConfigAction.SelectItem("char-1", EnhancementCalculatorConfig.SubjectType.CHARACTER)
        ) as EnhancementCalculatorConfigResult.Accepted
        val next = EnhancementCalculatorConfigReducer.reduce(
            selected.state,
            EnhancementCalculatorConfigAction.ChooseSubject(EnhancementCalculatorConfig.SubjectType.WEAPON)
        ) as EnhancementCalculatorConfigResult.Accepted
        assertEquals(EnhancementCalculatorConfig.Page.CHOOSE_ITEM, next.state.page)
        assertEquals(EnhancementCalculatorConfig.SubjectType.WEAPON, next.state.subjectType)
        assertEquals(null, next.state.selectedItemId)
    } 
    @Test
    fun reducerStoresFiltersAndPreservesSelectionTargets() {
        val selected = EnhancementCalculatorConfigReducer.reduce(
            initial,
            EnhancementCalculatorConfigAction.SelectItem(
                itemId = "char-1", subject = EnhancementCalculatorConfig.SubjectType.CHARACTER,
                currentLevel = 50, targetLevel = 80, ascensionRank = 5,
                normalCurrent = 6, normalTarget = 9, skillCurrent = 5, skillTarget = 8,
                burstCurrent = 7, burstTarget = 10
            )
        ) as EnhancementCalculatorConfigResult.Accepted
        val filtered = EnhancementCalculatorConfigReducer.reduce(
            selected.state,
            EnhancementCalculatorConfigAction.SetFilters(element = "Cryo", weaponType = "Sword", rarity = 5, ownedOnly = true)
        ) as EnhancementCalculatorConfigResult.Accepted
        assertEquals("char-1", filtered.state.selectedItemId)
        assertEquals(50, filtered.state.currentLevel)
        assertEquals(80, filtered.state.targetLevel)
        assertEquals(5, filtered.state.currentAscensionRank)
        assertEquals(6, filtered.state.normalCurrent)
        assertEquals(9, filtered.state.normalTarget)
        assertEquals(5, filtered.state.skillCurrent)
        assertEquals(8, filtered.state.skillTarget)
        assertEquals(7, filtered.state.burstCurrent)
        assertEquals(10, filtered.state.burstTarget)
        assertEquals("Cryo", filtered.state.elementFilter)
        assertEquals("Sword", filtered.state.weaponTypeFilter)
        assertEquals(5, filtered.state.rarityFilter)
        assertEquals(true, filtered.state.ownedOnly)
    }

    @Test
    fun invalidRarityFilterIsRejectedWithoutChangingState() {
        val invalid = EnhancementCalculatorConfigReducer.reduce(
            initial,
            EnhancementCalculatorConfigAction.SetFilters(element = "Hydro", weaponType = "Bow", rarity = 6, ownedOnly = true)
        )
        assertTrue(invalid is EnhancementCalculatorConfigResult.Rejected)
        assertEquals(null, initial.elementFilter)
        assertEquals(null, initial.weaponTypeFilter)
        assertEquals(null, initial.rarityFilter)
        assertEquals(false, initial.ownedOnly)
    }

    @Test
    fun choosingSubjectClearsItemAndKeepsFilterPreferences() {
        val configured = EnhancementCalculatorConfigReducer.reduce(
            initial,
            EnhancementCalculatorConfigAction.SetFilters(element = "Electro", weaponType = "Catalyst", ownedOnly = true)
        ) as EnhancementCalculatorConfigResult.Accepted
        val next = EnhancementCalculatorConfigReducer.reduce(
            configured.state,
            EnhancementCalculatorConfigAction.ChooseSubject(EnhancementCalculatorConfig.SubjectType.WEAPON)
        ) as EnhancementCalculatorConfigResult.Accepted
        assertEquals(null, next.state.selectedItemId)
        assertEquals(EnhancementCalculatorConfig.Page.CHOOSE_ITEM, next.state.page)
        assertEquals(EnhancementCalculatorConfig.SubjectType.WEAPON, next.state.subjectType)
        assertEquals("Electro", next.state.elementFilter)
        assertEquals("Catalyst", next.state.weaponTypeFilter)
        assertEquals(true, next.state.ownedOnly)
    }

}
