package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.irminsul.codex.domain.model.CharacterSnapshot
import com.irminsul.codex.domain.model.DataValue
import com.irminsul.codex.domain.model.WeaponSnapshot
import org.junit.Rule
import org.junit.Test

class WeaponShowcaseSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersEquippedWeaponsAndEquippedCharacterNames() {
        composeRule.setContent {
            MaterialTheme {
                WeaponShowcaseSection(
                    characters = listOf(
                        character(1, "Amber", weapon(10, "Sharpshooter's Oath", 3, "Bow")),
                        character(2, "Kaeya", weapon(11, "Harbinger of Dawn", 3, "Sword"))
                    )
                )
            }
        }

        composeRule.onNodeWithText("2 of 2 weapons").assertIsDisplayed()
        composeRule.onNodeWithText("Sharpshooter's Oath").assertIsDisplayed()
        composeRule.onNodeWithText("Harbinger of Dawn").assertIsDisplayed()
        composeRule.onNodeWithText("Amber").assertIsDisplayed()
        composeRule.onNodeWithText("Kaeya").assertIsDisplayed()
        composeRule.onNodeWithText("This is not a complete inventory of unequipped weapons.", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun rarityFilterUpdatesVisibleWeaponCountAndCanBeCleared() {
        composeRule.setContent {
            MaterialTheme {
                WeaponShowcaseSection(
                    characters = listOf(
                        character(1, "Amber", weapon(10, "Sharpshooter's Oath", 3, "Bow")),
                        character(2, "Kaeya", weapon(11, "Favonius Sword", 4, "Sword"))
                    )
                )
            }
        }

        composeRule.onNodeWithText("2 of 2 weapons").assertIsDisplayed()
        composeRule.onNodeWithText("Rarity: All").performClick()
        composeRule.onNodeWithText("4★").performClick()

        composeRule.onNodeWithText("1 of 2 weapons").assertIsDisplayed()
        composeRule.onNodeWithText("Favonius Sword").assertIsDisplayed()
        composeRule.onNodeWithText("Sharpshooter's Oath").assertDoesNotExist()

        composeRule.onNodeWithText("Clear filters").performClick()
        composeRule.onNodeWithText("2 of 2 weapons").assertIsDisplayed()
        composeRule.onNodeWithText("Sharpshooter's Oath").assertIsDisplayed()
    }

    @Test
    fun missingEquippedWeaponDataShowsEmptyState() {
        composeRule.setContent {
            MaterialTheme {
                WeaponShowcaseSection(characters = listOf(characterWithoutWeapon(1, "Amber")))
            }
        }

        composeRule.onNodeWithText("0 of 0 weapons").assertIsDisplayed()
        composeRule.onNodeWithText(
            "No equipped weapon data is available in the retrieved character roster."
        ).assertIsDisplayed()
    }

    private fun character(id: Int, name: String, weapon: WeaponSnapshot) =
        CharacterSnapshot(
            id = id,
            name = name,
            level = 1,
            rarity = 4,
            element = null,
            friendshipLevel = null,
            activeConstellationCount = null,
            weapon = DataValue.Available(weapon, null)
        )

    private fun characterWithoutWeapon(id: Int, name: String) =
        CharacterSnapshot(
            id = id,
            name = name,
            level = 1,
            rarity = 4,
            element = null,
            friendshipLevel = null,
            activeConstellationCount = null,
            weapon = DataValue.Missing
        )

    private fun weapon(id: Int, name: String, rarity: Int, typeName: String) =
        WeaponSnapshot(
            id = id,
            name = name,
            icon = null,
            type = null,
            rarity = rarity,
            level = 1,
            ascensionLevel = 0,
            typeName = typeName,
            description = null,
            refinementLevel = 1,
            mainProperty = null,
            subProperty = null
        )
}
