package com.irminsul.codex.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationStateTest {
    @Test
    fun switchingTabsPreservesEachIndependentStack() {
        val state = AppNavigationState()
            .navigateVisuals(VisualsDestination.CHARACTER_ROSTER)
            .navigateTools(ToolsDestination.ENHANCEMENT_CALCULATOR)

        val restored = state
            .selectTab(CodexTab.HOME)
            .selectTab(CodexTab.VISUALS)

        assertEquals(VisualsDestination.CHARACTER_ROSTER, restored.currentVisualsDestination)

        val tools = restored.selectTab(CodexTab.TOOLS)
        assertEquals(ToolsDestination.ENHANCEMENT_CALCULATOR, tools.currentToolsDestination)
    }

    @Test
    fun backOnlyPopsTheSelectedTabsStack() {
        val state = AppNavigationState()
            .navigateVisuals(VisualsDestination.CHARACTER_ROSTER)
            .navigateTools(ToolsDestination.ENHANCEMENT_CALCULATOR)
            .selectTab(CodexTab.VISUALS)

        val backed = state.back()

        assertEquals(listOf(VisualsDestination.OVERVIEW), backed.visualsStack)
        assertEquals(
            listOf(ToolsDestination.OVERVIEW, ToolsDestination.ENHANCEMENT_CALCULATOR),
            backed.toolsStack
        )
    }

    @Test
    fun fullScreenIsLimitedToExpandedVisualsDestination() {
        val state = AppNavigationState()
            .navigateVisuals(VisualsDestination.CHARACTER_DETAILS)
            .selectTab(CodexTab.VISUALS)

        assertTrue(state.isFullScreenDestination)
        assertFalse(state.selectTab(CodexTab.TOOLS).isFullScreenDestination)
        assertFalse(
            state.navigateVisuals(VisualsDestination.OVERVIEW)
                .isFullScreenDestination
        )
    }

    @Test
    fun rootBackDoesNotRemoveRootDestination() {
        val state = AppNavigationState(selectedTab = CodexTab.TOOLS)

        assertFalse(state.currentTabCanGoBack)
        assertEquals(state, state.back())
    }

    @Test
    fun accountSettingsIsNestedAndBackReturnsToAccountOverview() {
        val state = AppNavigationState()
            .navigateAccount(AccountDestination.SETTINGS)
            .selectTab(CodexTab.ACCOUNT)

        assertTrue(state.currentTabCanGoBack)
        assertEquals(AccountDestination.SETTINGS, state.currentAccountDestination)

        val backed = state.back()
        assertEquals(listOf(AccountDestination.OVERVIEW), backed.accountStack)
        assertFalse(backed.currentTabCanGoBack)
    }

    @Test
    fun accountSettingsStackIsPreservedWhenSwitchingTabs() {
        val state = AppNavigationState()
            .navigateAccount(AccountDestination.SETTINGS)
            .selectTab(CodexTab.VISUALS)
            .selectTab(CodexTab.ACCOUNT)

        assertEquals(AccountDestination.SETTINGS, state.currentAccountDestination)
    }

    @Test
    fun saverRoundTripsAllTabStacksAndSelection() {
        val state = AppNavigationState()
            .navigateVisuals(VisualsDestination.CHARACTER_ROSTER)
            .navigateVisuals(VisualsDestination.CHARACTER_DETAILS)
            .navigateTools(ToolsDestination.ENHANCEMENT_CALCULATOR)
            .selectTab(CodexTab.ACCOUNT)

        @Suppress("UNCHECKED_CAST")
        val saver = AppNavigationState.Saver as androidx.compose.runtime.saveable.Saver<AppNavigationState, Any>
        val scope = object : androidx.compose.runtime.saveable.SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }
        val saved = with(saver) { scope.save(state) }
        val restored = saver.restore(saved!!)

        assertEquals(state, restored)
    }
}
