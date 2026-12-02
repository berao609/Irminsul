package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.irminsul.codex.domain.model.CharacterSkillSnapshot
import com.irminsul.codex.domain.model.CharacterSnapshot
import com.irminsul.codex.domain.model.WeaponPassive
import com.irminsul.codex.domain.repository.WeaponPassiveRepository
import com.irminsul.codex.presentation.viewmodel.WeaponPassiveViewModel
import org.junit.Assert.assertEquals
import java.time.Instant
import org.junit.Rule
import org.junit.Test

class CharacterShowcaseSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val weaponPassiveViewModel = WeaponPassiveViewModel(
        object : WeaponPassiveRepository {
            override suspend fun getPassive(
                weaponName: String?,
                refinementLevel: Int
            ): WeaponPassive? = null
        }
    )

    @Test
    fun selectedCharacterDisplaysItsDetailAndTalentInformation() {
        val characters = listOf(
            CharacterSnapshot(
                id = 100,
                name = "Amber",
                level = 40,
                rarity = 4,
                element = "Pyro",
                friendshipLevel = 2,
                activeConstellationCount = 0,
                skills = listOf(
                    CharacterSkillSnapshot(
                        id = 1,
                        type = 1,
                        name = "Explosive Puppet",
                        level = 2,
                        description = "Baron Bunny attracts nearby enemies.",
                        icon = null,
                        isUnlocked = true,
                        isEnhanced = false,
                        enhancedDescription = null,
                        canBeEnhanced = false,
                        rawAffixes = null,
                        rawEnhancementIndexes = null
                    )
                )
            ),
            CharacterSnapshot(
                id = 200,
                name = "Kaeya",
                level = 50,
                rarity = 4,
                element = "Cryo",
                friendshipLevel = 3,
                activeConstellationCount = 1
            )
        )

        composeRule.setContent {
            MaterialTheme {
                CharacterShowcaseSection(
                    characters = characters,
                    selectedCharacterId = 100,
                    onCharacterSelected = {},
                    weaponPassiveViewModel = weaponPassiveViewModel
                )
            }
        }

        composeRule.onAllNodesWithText("Amber")[0].assertIsDisplayed()
        composeRule.onAllNodesWithText("Amber")[1].assertIsDisplayed()
        composeRule.onNodeWithText("Level 40").assertIsDisplayed()
        composeRule.onNodeWithText("Talents").assertIsDisplayed()
        composeRule.onNodeWithText("Explosive Puppet").assertIsDisplayed()
        composeRule.onNodeWithText("Constellations").assertIsDisplayed()
        composeRule.onNodeWithText("Build inspection").assertIsDisplayed()
    }

    @Test
    fun selectingTalentExpandsItsDescriptionAndSelectingAgainCollapsesIt() {
        val characters = listOf(
            CharacterSnapshot(
                id = 100,
                name = "Amber",
                level = 40,
                rarity = 4,
                element = "Pyro",
                friendshipLevel = 2,
                activeConstellationCount = 0,
                skills = listOf(
                    CharacterSkillSnapshot(
                        id = 1,
                        type = 1,
                        name = "Explosive Puppet",
                        level = 2,
                        description = "Baron Bunny attracts nearby enemies.",
                        icon = null,
                        isUnlocked = true,
                        isEnhanced = false,
                        enhancedDescription = null,
                        canBeEnhanced = false,
                        rawAffixes = null,
                        rawEnhancementIndexes = null
                    )
                )
            )
        )

        composeRule.setContent {
            MaterialTheme {
                CharacterShowcaseSection(
                    characters = characters,
                    selectedCharacterId = 100,
                    onCharacterSelected = {},
                    weaponPassiveViewModel = weaponPassiveViewModel
                )
            }
        }

        composeRule.onAllNodesWithText("Baron Bunny attracts nearby enemies.")
            .assertCountEquals(0)

        composeRule.onNode(hasText("Explosive Puppet") and hasClickAction()).performClick()
        composeRule.onNodeWithText("Baron Bunny attracts nearby enemies.")
            .assertIsDisplayed()

        composeRule.onNode(hasText("Explosive Puppet") and hasClickAction()).performClick()
        composeRule.onAllNodesWithText("Baron Bunny attracts nearby enemies.")
            .assertCountEquals(0)
    }

    @Test
    fun selectingRosterCharacterEmitsItsId() {
        val characters = listOf(
            CharacterSnapshot(
                id = 100,
                name = "Amber",
                level = 40,
                rarity = 4,
                element = "Pyro",
                friendshipLevel = 2,
                activeConstellationCount = 0
            ),
            CharacterSnapshot(
                id = 200,
                name = "Kaeya",
                level = 50,
                rarity = 4,
                element = "Cryo",
                friendshipLevel = 3,
                activeConstellationCount = 1
            )
        )
        var selectedId: Int? = null

        composeRule.setContent {
            MaterialTheme {
                CharacterShowcaseSection(
                    characters = characters,
                    selectedCharacterId = 100,
                    onCharacterSelected = { selectedId = it },
                    weaponPassiveViewModel = weaponPassiveViewModel,
                    initialRosterExpanded = true,
                    showSelectedDetail = false
                )
            }
        }

        composeRule.onNodeWithText("Character Roster").assertIsDisplayed()
        composeRule.onNodeWithText("2 of 2 characters shown").assertIsDisplayed()
        composeRule.onAllNodesWithText("Kaeya").fetchSemanticsNodes()
        composeRule.onAllNodesWithText("Kaeya")[1].performClick()

        composeRule.runOnIdle {
            assertEquals(200, selectedId)
        }
    }

    @Test
    fun expandedWeaponDisplaysRetrievedPassiveNameAndDescription() {
        val viewModel = WeaponPassiveViewModel(
            object : WeaponPassiveRepository {
                override suspend fun getPassive(
                    weaponName: String?,
                    refinementLevel: Int
                ): WeaponPassive = WeaponPassive(
                    name = "Example Passive",
                    description = "Increases the wielder's damage."
                )
            }
        )

        composeRule.setContent {
            MaterialTheme {
                CharacterShowcaseSection(
                    characters = listOf(characterWithWeapon()),
                    selectedCharacterId = 100,
                    onCharacterSelected = {},
                    weaponPassiveViewModel = viewModel
                )
            }
        }

        composeRule.onNodeWithText("Example Weapon").performClick()
        composeRule.waitUntil(5_000) {
            viewModel.uiState.value["11501:2"]?.isLoaded == true
        }
        composeRule.waitForIdle()
        assertEquals(
            "Example Passive",
            viewModel.uiState.value["11501:2"]?.passive?.name
        )
        composeRule.onNodeWithText("Weapon passive").assertIsDisplayed()
        composeRule.onNodeWithText("Example Passive").fetchSemanticsNode()
        composeRule.onNodeWithText("Increases the wielder's damage.").fetchSemanticsNode()
    }

    @Test
    fun expandedWeaponDisplaysUnavailableMessageWhenPassiveIsMissing() {
        val viewModel = WeaponPassiveViewModel(
            object : WeaponPassiveRepository {
                override suspend fun getPassive(
                    weaponName: String?,
                    refinementLevel: Int
                ): WeaponPassive? = null
            }
        )

        composeRule.setContent {
            MaterialTheme {
                CharacterShowcaseSection(
                    characters = listOf(characterWithWeapon()),
                    selectedCharacterId = 100,
                    onCharacterSelected = {},
                    weaponPassiveViewModel = viewModel
                )
            }
        }

        composeRule.onNodeWithText("Example Weapon").performClick()
        composeRule.waitUntil(5_000) {
            viewModel.uiState.value["11501:2"]?.isLoaded == true
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "No passive description is available from the game-data source."
        ).fetchSemanticsNode()
    }

    @Test
    fun excludesBothManekinsFromCharacterRosterAndSelectionCarousel() {
        val characters = listOf(
            CharacterSnapshot(id = 100, name = "Amber", level = 40, rarity = 4, element = "Pyro", friendshipLevel = 2, activeConstellationCount = 0),
            CharacterSnapshot(id = 300, name = "Manekin", level = 1, rarity = 5, element = "Unknown", friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 301, name = "Manekina", level = 1, rarity = 5, element = "Unknown", friendshipLevel = null, activeConstellationCount = null)
        )

        composeRule.setContent {
            MaterialTheme {
                CharacterShowcaseSection(
                    characters = characters,
                    selectedCharacterId = 100,
                    onCharacterSelected = {},
                    weaponPassiveViewModel = weaponPassiveViewModel,
                    initialRosterExpanded = true,
                    showSelectedDetail = false
                )
            }
        }

        composeRule.onNodeWithText("1 of 1 characters shown").assertIsDisplayed()
        composeRule.onAllNodesWithText("Manekin").assertCountEquals(0)
        composeRule.onAllNodesWithText("Manekina").assertCountEquals(0)
        composeRule.onAllNodesWithText("Amber").assertCountEquals(2)
    }

    private fun characterWithWeapon() = CharacterSnapshot(
        id = 100,
        name = "Amber",
        level = 40,
        rarity = 4,
        element = "Pyro",
        friendshipLevel = 2,
        activeConstellationCount = 0,
        weapon = com.irminsul.codex.domain.model.DataValue.Available(
            com.irminsul.codex.domain.model.WeaponSnapshot(
                id = 11501,
                name = "Example Weapon",
                icon = null,
                type = 1,
                rarity = 4,
                level = 40,
                ascensionLevel = 1,
                typeName = "Bow",
                description = "A test weapon.",
                refinementLevel = 2,
                mainProperty = null,
                subProperty = null
            ),
            retrievedAt = Instant.parse("2026-11-30T00:00:00Z")
        )
    )

}
