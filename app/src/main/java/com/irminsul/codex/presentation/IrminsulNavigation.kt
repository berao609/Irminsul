package com.irminsul.codex.presentation

import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.Lucide

/**
 * Primary destinations are intentionally limited to five.
 * Memory and Knowledge remain independently accessible inside Library.
 */
internal enum class IrminsulDestination(
    val label: String,
    val icon: ImageVector
) {
    HOME("Home", Lucide.Home),
    ASSISTANT("Assistant", Lucide.MessageCircle),
    LIBRARY("Library", Lucide.BookOpen),
    PROJECTS("Projects", Lucide.Folder),
    AGENTS("Agents", Lucide.Bot)
}

internal enum class LibrarySection(val label: String) {
    MEMORY("Memory"),
    KNOWLEDGE("Knowledge")
}
