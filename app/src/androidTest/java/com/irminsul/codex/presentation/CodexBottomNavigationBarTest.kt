package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CodexBottomNavigationBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun primaryDestinationsRenderAndSelectionUpdates() {
        val selectedTab = mutableStateOf(CodexTab.HOME)

        composeRule.setContent {
            MaterialTheme {
                CodexBottomNavigationBar(
                    selectedTab = selectedTab.value,
                    onTabSelected = { selectedTab.value = it }
                )
            }
        }

        composeRule.onNodeWithText("Home").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithText("Visuals").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithText("Tools").assertIsDisplayed()
        composeRule.onNodeWithText("Account").assertIsDisplayed()

        composeRule.onNodeWithText("Visuals").performClick()
        composeRule.runOnIdle {
            assertEquals(CodexTab.VISUALS, selectedTab.value)
        }
        composeRule.onNodeWithText("Visuals").assertIsSelected()

        composeRule.onNodeWithText("Tools").performClick()
        composeRule.runOnIdle {
            assertEquals(CodexTab.TOOLS, selectedTab.value)
        }

        composeRule.onNodeWithText("Account").performClick()
        composeRule.runOnIdle {
            assertEquals(CodexTab.ACCOUNT, selectedTab.value)
        }

        assertEquals(
            0,
            composeRule.onAllNodesWithContentDescription("Open AI assistant")
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun primaryNavigationDestinationsMeetMinimumTouchTarget() {
        composeRule.setContent {
            MaterialTheme {
                CodexBottomNavigationBar(
                    selectedTab = CodexTab.HOME,
                    onTabSelected = {}
                )
            }
        }

        listOf("Home", "Visuals", "Tools", "Account").forEach { label ->
            assertMinimumTouchTarget(composeRule.onNodeWithText(label))
        }
    }

    @Test
    fun primaryScreenHeaderProvidesAccessibleAiActionAndMinimumTouchTarget() {
        var openedAiAssistant = false

        composeRule.setContent {
            MaterialTheme {
                CodexScreenHeader(
                    title = "Irminsul Codex",
                    uid = "",
                    serverName = null,
                    onOpenAi = { openedAiAssistant = true }
                )
            }
        }

        assertTrue(
            composeRule.onNodeWithText("Irminsul Codex")
                .fetchSemanticsNode().config.contains(SemanticsProperties.Heading)
        )
        val aiAction = composeRule.onNodeWithContentDescription("Open AI assistant")
        aiAction.assertIsDisplayed()
        assertMinimumTouchTarget(aiAction)
        aiAction.performClick()
        composeRule.runOnIdle {
            assertEquals(true, openedAiAssistant)
        }
    }


    @Test
    fun accountAndToolsPrimaryHeaderCanKeepAiActionWithoutTitleOrUid() {
        composeRule.setContent {
            MaterialTheme {
                CodexScreenHeader(
                    title = "",
                    uid = "",
                    serverName = null,
                    onOpenAi = {}
                )
            }
        }

        composeRule.onAllNodesWithText("Account").assertCountEquals(0)
        composeRule.onAllNodesWithText("Tools").assertCountEquals(0)
        composeRule.onAllNodesWithText("UID").assertCountEquals(0)
        composeRule.onNodeWithContentDescription("Open AI assistant").assertIsDisplayed()
    }

    @Test
    fun nestedDestinationHeaderActionsMeetMinimumTouchTargetAndRemainAccessible() {
        var wentBack = false
        var openedAiAssistant = false

        composeRule.setContent {
            MaterialTheme {
                CodexDestinationHeader(
                    title = "Settings",
                    onBack = { wentBack = true },
                    onOpenAi = { openedAiAssistant = true }
                )
            }
        }

        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        assertTrue(
            composeRule.onNodeWithText("Settings")
                .fetchSemanticsNode().config.contains(SemanticsProperties.Heading)
        )
        val backAction = composeRule.onNodeWithContentDescription("Back")
        val aiAction = composeRule.onNodeWithContentDescription("Open AI assistant")
        backAction.assertIsDisplayed()
        aiAction.assertIsDisplayed()
        assertMinimumTouchTarget(backAction)
        assertMinimumTouchTarget(aiAction)

        backAction.performClick()
        aiAction.performClick()
        composeRule.runOnIdle {
            assertTrue(wentBack)
            assertTrue(openedAiAssistant)
        }
    }

    @Test
    fun nestedDestinationLayoutRendersTitleContentAndBackAction() {
        var wentBack = false

        composeRule.setContent {
            MaterialTheme {
                CodexNestedDestinationLayout(
                    title = "Settings",
                    onBack = { wentBack = true }
                ) {
                    repeat(30) { index ->
                        androidx.compose.material3.Text("Scroll item $index")
                    }
                    androidx.compose.material3.Text("Bottom content")
                }
            }
        }

        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        assertTrue(
            composeRule.onNodeWithText("Settings")
                .fetchSemanticsNode().config.contains(SemanticsProperties.Heading)
        )
        composeRule.onNodeWithText("Scroll item 0").assertIsDisplayed()
        composeRule.onNodeWithText("Bottom content")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.runOnIdle {
            assertEquals(true, wentBack)
        }
    }


    @Test
    fun immersiveDestinationUsesFloatingBackAndAiActionsWithoutTitleOrDivider() {
        var wentBack = false
        var openedAiAssistant = false

        composeRule.setContent {
            MaterialTheme {
                CodexNestedDestinationLayout(
                    title = "Enhancement Calculator",
                    onBack = { wentBack = true },
                    onOpenAi = { openedAiAssistant = true },
                    immersive = true
                ) {
                    androidx.compose.material3.Text("Immersive content")
                }
            }
        }

        composeRule.onAllNodesWithText("Enhancement Calculator").assertCountEquals(0)
        composeRule.onNodeWithText("Immersive content").assertIsDisplayed()
        val back = composeRule.onNodeWithContentDescription("Back")
        val ai = composeRule.onNodeWithContentDescription("Open AI assistant")
        back.assertIsDisplayed()
        ai.assertIsDisplayed()
        assertMinimumTouchTarget(back)
        assertMinimumTouchTarget(ai)
        back.performClick()
        ai.performClick()
        composeRule.runOnIdle {
            assertTrue(wentBack)
            assertTrue(openedAiAssistant)
        }
    }

    @Test
    fun accountSettingsRetainsPrimaryNavigation() {
        val state = AppNavigationState()
            .navigateAccount(AccountDestination.SETTINGS)
            .selectTab(CodexTab.ACCOUNT)

        composeRule.setContent {
            MaterialTheme {
                CodexPrimaryNavigationBar(
                    navigationState = state,
                    onTabSelected = {}
                )
            }
        }

        composeRule.onNodeWithText("Home").assertIsDisplayed()
        composeRule.onNodeWithText("Visuals").assertIsDisplayed()
        composeRule.onNodeWithText("Tools").assertIsDisplayed()
        composeRule.onNodeWithText("Account").assertIsDisplayed().assertIsSelected()
    }

    @Test
    fun expandedCharacterDetailsHidesPrimaryNavigation() {
        val state = AppNavigationState()
            .navigateVisuals(VisualsDestination.CHARACTER_DETAILS)
            .selectTab(CodexTab.VISUALS)

        composeRule.setContent {
            MaterialTheme {
                CodexPrimaryNavigationBar(
                    navigationState = state,
                    onTabSelected = {}
                )
            }
        }

        composeRule.onAllNodesWithText("Home").assertCountEquals(0)
        composeRule.onAllNodesWithText("Visuals").assertCountEquals(0)
    }

    @Test
    fun expandedVisualsDestinationsHidePrimaryNavigation() {
        val navigationState = mutableStateOf(AppNavigationState())

        composeRule.setContent {
            MaterialTheme {
                CodexPrimaryNavigationBar(
                    navigationState = navigationState.value,
                    onTabSelected = {}
                )
            }
        }

        listOf(
            VisualsDestination.CHARACTER_ROSTER,
            VisualsDestination.WORLD_EXPLORATION,
            VisualsDestination.SPIRAL_ABYSS,
            VisualsDestination.IMAGINARIUM_THEATER,
            VisualsDestination.STYGIAN_ONSLAUGHT
        ).forEach { destination ->
            composeRule.runOnIdle {
                navigationState.value = AppNavigationState()
                    .navigateVisuals(destination)
                    .selectTab(CodexTab.VISUALS)
            }
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("Home").assertCountEquals(0)
            composeRule.onAllNodesWithText("Visuals").assertCountEquals(0)
            composeRule.onAllNodesWithText("Tools").assertCountEquals(0)
            composeRule.onAllNodesWithText("Account").assertCountEquals(0)
        }

        composeRule.runOnIdle {
            navigationState.value = AppNavigationState().selectTab(CodexTab.VISUALS)
        }
        composeRule.onNodeWithText("Home").assertIsDisplayed()
        composeRule.onNodeWithText("Visuals").assertIsDisplayed().assertIsSelected()
    }

    @Test
    fun enhancementCalculatorHidesPrimaryNavigation() {
        val state = AppNavigationState()
            .navigateTools(ToolsDestination.ENHANCEMENT_CALCULATOR)
            .selectTab(CodexTab.TOOLS)

        composeRule.setContent {
            MaterialTheme {
                CodexPrimaryNavigationBar(
                    navigationState = state,
                    onTabSelected = {}
                )
            }
        }

        composeRule.onAllNodesWithText("Home").assertCountEquals(0)
        composeRule.onAllNodesWithText("Visuals").assertCountEquals(0)
        composeRule.onAllNodesWithText("Tools").assertCountEquals(0)
        composeRule.onAllNodesWithText("Account").assertCountEquals(0)
    }

    @Test
    fun returningFromExpandedCharacterDetailsRestoresSelectedVisualsNavigation() {
        val navigationState = mutableStateOf(
            AppNavigationState()
                .navigateVisuals(VisualsDestination.CHARACTER_DETAILS)
                .selectTab(CodexTab.VISUALS)
        )

        composeRule.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Column {
                    CodexPrimaryNavigationBar(
                        navigationState = navigationState.value,
                        onTabSelected = { tab ->
                            navigationState.value = navigationState.value.selectTab(tab)
                        }
                    )
                    androidx.compose.material3.Button(
                        onClick = { navigationState.value = navigationState.value.back() }
                    ) {
                        androidx.compose.material3.Text("Back from details")
                    }
                }
            }
        }

        composeRule.onAllNodesWithText("Home").assertCountEquals(0)
        composeRule.onAllNodesWithText("Visuals").assertCountEquals(0)

        composeRule.onNodeWithText("Back from details").performClick()

        composeRule.onNodeWithText("Home").assertIsDisplayed()
        composeRule.onNodeWithText("Visuals").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithText("Tools").assertIsDisplayed()
        composeRule.onNodeWithText("Account").assertIsDisplayed()
    }

    private fun assertMinimumTouchTarget(node: SemanticsNodeInteraction) {
        val bounds = node.getUnclippedBoundsInRoot()
        val minimumSize = 48.dp
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
        assertTrue("Touch target width was $width, expected at least $minimumSize", width >= minimumSize)
        assertTrue("Touch target height was $height, expected at least $minimumSize", height >= minimumSize)
    }
}
