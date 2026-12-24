package com.irminsul.codex.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IrminsulNavigationTest {
    @Test
    fun homeIsTheFirstDestinationAndOpensTheGraphWorkspace() {
        assertEquals(IrminsulDestination.HOME, IrminsulDestination.entries.first())
    }

    @Test
    fun primaryNavigationHasAtMostFiveDestinations() {
        assertTrue(IrminsulDestination.entries.size <= 5)
        assertEquals(
            listOf("Home", "Assistant", "Library", "Projects", "Agents"),
            IrminsulDestination.entries.map(IrminsulDestination::label)
        )
    }

    @Test
    fun libraryOpensOnVaultAndKeepsOtherSectionsAvailable() {
        assertEquals(LibrarySection.VAULT, DEFAULT_LIBRARY_SECTION)
        assertEquals(
            listOf("Vault", "Memory", "Knowledge", "Documents"),
            LibrarySection.entries.map(LibrarySection::label)
        )
    }
}
