package com.irminsul.codex.presentation

internal enum class VisualsDestination(val title: String, val isFullScreen: Boolean = false) {
    OVERVIEW("Battle Chronicles"),
    CHARACTER_ROSTER("All Characters", isFullScreen = true),
    CHARACTER_DETAILS("Character Details", isFullScreen = true),
    WEAPON_ROSTER("Weapon Roster", isFullScreen = true),
    WORLD_EXPLORATION("World Exploration", isFullScreen = true),
    SPIRAL_ABYSS("Spiral Abyss", isFullScreen = true),
    IMAGINARIUM_THEATER("Imaginarium Theater", isFullScreen = true),
    STYGIAN_ONSLAUGHT("Stygian Onslaught", isFullScreen = true),
    ACCOUNT_ANALYSIS("Account Analysis")
}

internal object VisualsNavigationStack {
    fun navigate(
        current: List<VisualsDestination>,
        destination: VisualsDestination
    ): List<VisualsDestination> =
        if (current.lastOrNull() == destination) current else current + destination

    fun back(current: List<VisualsDestination>): List<VisualsDestination> =
        if (current.size > 1) current.dropLast(1) else current
}
