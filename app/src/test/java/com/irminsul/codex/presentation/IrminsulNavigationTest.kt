package com.irminsul.codex.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IrminsulNavigationTest {
    @Test
    fun primaryNavigationHasAtMostFiveDestinations() {
        assertTrue(IrminsulDestination.entries.size <= 5)
        assertEquals(
            listOf("Home", "Assistant", "Library", "Projects", "Agents"),
            IrminsulDestination.entries.map(IrminsulDestination::label)
        )
    }

    @Test
    fun libraryKeepsMemoryAndKnowledgeAsSeparateSections() {
        assertEquals(
            listOf("Memory", "Knowledge", "Documents"),
            LibrarySection.entries.map(LibrarySection::label)
        )
    }
}
