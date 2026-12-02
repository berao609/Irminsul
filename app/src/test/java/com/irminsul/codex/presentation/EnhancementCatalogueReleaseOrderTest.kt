package com.irminsul.codex.presentation

import com.irminsul.codex.data.catalogue.EnhancementCatalogueEntry
import com.irminsul.codex.data.catalogue.EnhancementSubjectType
import com.irminsul.codex.domain.model.CharacterSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class EnhancementCatalogueReleaseOrderTest {
    @Test
    fun sortsWeaponsByFirstReleaseDateNewestFirstAndUnknownDatesLast() {
        val entries = listOf(
            weapon("new", "A Teaspoon of Transcendence"),
            weapon("middle", "Aqua Simulacra"),
            weapon("old", "Amos' Bow"),
            weapon("unknown", "Unknown Weapon")
        )

        assertEquals(
            listOf("A Teaspoon of Transcendence", "Aqua Simulacra", "Amos' Bow", "Unknown Weapon"),
            sortEnhancementCatalogueByRelease(entries).map { it.name }
        )
    }

    @Test
    fun sortsCharactersByReleaseNewestFirst() {
        val entries = listOf(
            character("amber", "Amber"),
            character("vesna", "Vesna"),
            character("xiao", "Xiao")
        )

        assertEquals(
            listOf("Vesna", "Xiao", "Amber"),
            sortEnhancementCatalogueByRelease(entries).map { it.name }
        )
    }

    @Test
    fun sortsCalculatorCharactersByRarityThenLevelThenReleaseDate() {
        val entries = listOf(
            character("amber", "Amber", 5),
            character("vesna", "Vesna", 5),
            character("xiao", "Xiao", 5),
            character("bennett", "Bennett", 4),
            character("varka", "Varka", 5)
        )
        val accountCharacters = listOf(
            accountCharacter(100, "Amber", 20, 5),
            accountCharacter(101, "Vesna", 90, 5),
            accountCharacter(102, "Xiao", 90, 5),
            accountCharacter(103, "Bennett", 90, 4)
        )

        assertEquals(
            listOf("Vesna", "Xiao", "Amber", "Varka", "Bennett"),
            sortEnhancementCatalogueByRelease(entries, accountCharacters).map { it.name }
        )
    }

    private fun character(id: String, name: String, rarity: Int = 5) = EnhancementCatalogueEntry(
        id = id,
        name = name,
        rarity = rarity,
        subjectType = EnhancementSubjectType.CHARACTER
    )

    private fun accountCharacter(id: Int, name: String, level: Int, rarity: Int) = CharacterSnapshot(
        id = id,
        name = name,
        level = level,
        rarity = rarity,
        element = null,
        friendshipLevel = null,
        activeConstellationCount = null
    )

    private fun weapon(id: String, name: String) = EnhancementCatalogueEntry(
        id = id,
        name = name,
        rarity = 5,
        subjectType = EnhancementSubjectType.WEAPON
    )
}
