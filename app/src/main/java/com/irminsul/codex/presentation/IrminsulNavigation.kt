package com.irminsul.codex.presentation

import com.composables.icons.lucide.R

/**
 * Primary destinations are intentionally limited to five.
 * Memory and Knowledge remain independently accessible inside Library.
 */
internal enum class IrminsulDestination(
    val label: String,
    val iconRes: Int
) {
    HOME("Home", R.drawable.lucide_ic_house),
    ASSISTANT("Assistant", R.drawable.lucide_ic_message_circle),
    LIBRARY("Library", R.drawable.lucide_ic_book_open),
    PROJECTS("Projects", R.drawable.lucide_ic_folder),
    AGENTS("Agents", R.drawable.lucide_ic_bot)
}

internal enum class LibrarySection(val label: String) {
    VAULT("Vault"),
    MEMORY("Memory"),
    KNOWLEDGE("Knowledge"),
    DOCUMENTS("Documents")
}

internal val DEFAULT_LIBRARY_SECTION = LibrarySection.VAULT
