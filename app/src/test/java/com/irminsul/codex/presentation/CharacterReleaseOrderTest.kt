package com.irminsul.codex.presentation

import com.irminsul.codex.domain.model.CharacterSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class CharacterReleaseOrderTest {
    @Test
    fun sortsByFirstReleaseNewestFirstAndKeepsUnknownNamesLast() {
        val input = listOf(
            CharacterSnapshot(id = 3, name = "Vesna", level = 1, rarity = 5, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 2, name = "Xiao", level = 1, rarity = 5, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 1, name = "Amber", level = 1, rarity = 4, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 4, name = "Albedo", level = 1, rarity = 5, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 5, name = "Unknown Character", level = 1, rarity = 4, element = null, friendshipLevel = null, activeConstellationCount = null)
        )
        assertEquals(
            listOf("Vesna", "Xiao", "Albedo", "Amber", "Unknown Character"),
            sortCharactersByRelease(input).map { it.name }
        )
    }

    @Test
    fun sortsByRarityThenLevelThenNewestReleaseChronology() {
        val input = listOf(
            CharacterSnapshot(id = 1, name = "Amber", level = 90, rarity = 4, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 2, name = "Xiao", level = 80, rarity = 5, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 3, name = "Albedo", level = 90, rarity = 5, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 4, name = "Varka", level = 90, rarity = 5, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 5, name = "Vesna", level = 80, rarity = 5, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 6, name = "Dahlia", level = 90, rarity = 4, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 7, name = "Kaeya", level = 80, rarity = 4, element = null, friendshipLevel = null, activeConstellationCount = null)
        )

        assertEquals(
            listOf("Varka", "Albedo", "Vesna", "Xiao", "Dahlia", "Amber", "Kaeya"),
            sortCharactersByRelease(input).map { it.name }
        )
    }

    @Test
    fun sortsCharactersWithinSameReleaseUpdateAlphabetically() {
        val input = listOf(
            CharacterSnapshot(id = 2, name = "Kaeya", level = 90, rarity = 4, element = null, friendshipLevel = null, activeConstellationCount = null),
            CharacterSnapshot(id = 1, name = "Amber", level = 90, rarity = 4, element = null, friendshipLevel = null, activeConstellationCount = null)
        )
        assertEquals(listOf("Amber", "Kaeya"), sortCharactersByRelease(input).map { it.name })
    }
}
