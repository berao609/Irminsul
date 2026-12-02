package com.irminsul.codex.domain.model

/**
 * Identifies non-playable mannequin records that can appear in source character datasets.
 * Keep these records out of playable-character presentation and enhancement selection.
 */
object CharacterRosterRules {
    private val excludedCharacterNames = setOf("manekin", "manekina")

    fun isExcludedCharacter(name: String?): Boolean =
        name?.trim()?.lowercase()?.let { it in excludedCharacterNames } ?: false
}
