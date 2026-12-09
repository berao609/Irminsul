package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultAdjacencyMatrixTest {
    private fun file(id: String) = VaultFile(id, "$id.md", "$id.md", 10, 1, false)

    @Test
    fun matrixPreservesLinkDirectionAndIgnoresUnresolvedTargets() {
        val a = file("alpha")
        val b = file("beta")
        val c = file("gamma")
        val graph = VaultGraphIndex(
            nodes = listOf(a, b, c),
            edges = listOf(
                VaultResolvedLink(a, VaultMarkdownLink("beta", null, null, false, true), b),
                VaultResolvedLink(c, VaultMarkdownLink("missing", null, null, false, true), null)
            ),
            indexedNoteCount = 3,
            skippedNoteCount = 0,
            unresolvedLinkCount = 1
        )

        val matrix = VaultAdjacencyMatrix.from(graph)

        assertEquals(listOf(a, b, c), matrix.nodes)
        assertTrue(matrix.hasLink("alpha", "beta"))
        assertFalse(matrix.hasLink("beta", "alpha"))
        assertFalse(matrix.hasLink("gamma", "alpha"))
    }

    @Test
    fun matrixBoundsRowsAndColumnsToConfiguredLimit() {
        val nodes = (1..4).map { file("note$it") }
        val graph = VaultGraphIndex(nodes, emptyList(), 4, 0, 0)

        val matrix = VaultAdjacencyMatrix.from(graph, maxNodes = 2)

        assertEquals(listOf(nodes[0], nodes[1]), matrix.nodes)
        assertFalse(matrix.hasLink("note3", "note1"))
    }
}
