package com.irminsul.codex.presentation

import org.junit.Assert.assertEquals
import org.junit.Test

class EnhancementCalculatorMaterialOrderingTest {
    @Test
    fun sortsKnownRarityDescendingAndPinsCrownFirst() {
        val items = listOf(
            material("112005", "Damaged Mask", 1),
            material("104102", "Brilliant Diamond Fragment", 3),
            material("104361", "Philosophies of Elysium", 4),
            material("113005", "Dvalin's Sigh", 5),
            material("104319", "Crown of Insight", 5),
            material("104101", "Brilliant Diamond Sliver", 2),
            material("unknown", "Unverified", null)
        )

        val sorted = sortCalculatorMaterialsByRarity(items)

        assertEquals(
            listOf("104319", "113005", "104361", "104102", "104101", "112005", "unknown"),
            sorted.map { it.id }
        )
    }

    private fun material(id: String, name: String, rarity: Int?) =
        CalculatorMaterial(id, name, 1L, "", "", rarity)
}
