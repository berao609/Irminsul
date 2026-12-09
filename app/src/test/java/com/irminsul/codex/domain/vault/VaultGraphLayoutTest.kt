package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class VaultGraphLayoutTest {
    private fun file(id: String) = VaultFile(id, "$id.md", "$id.md", 10, 1, false)

    @Test
    fun layoutIsDeterministicAndKeepsEveryNodeInsideCanvasBounds() {
        val a = file("alpha")
        val b = file("beta")
        val c = file("gamma")
        val graph = VaultGraphIndex(
            nodes = listOf(a, b, c),
            edges = listOf(VaultResolvedLink(a, VaultMarkdownLink("beta", null, null, false, true), b)),
            indexedNoteCount = 3,
            skippedNoteCount = 0,
            unresolvedLinkCount = 0
        )

        val first = VaultGraphLayout.positions(graph)
        val second = VaultGraphLayout.positions(graph)

        assertEquals(first, second)
        assertEquals(3, first.size)
        first.values.forEach { point ->
            assertTrue(point.x in 0.04f..0.96f)
            assertTrue(point.y in 0.04f..0.96f)
        }
        assertTrue(first.values.distinct().size > 1)
        val linkedDistance = distance(first.getValue("alpha"), first.getValue("beta"))
        val unrelatedDistance = distance(first.getValue("alpha"), first.getValue("gamma"))
        assertTrue("Linked notes should form a closer cluster", linkedDistance < unrelatedDistance)
    }

    @Test
    fun simulationKeepsNodesFloatingAndRemainsDeterministic() {
        val a = file("alpha")
        val b = file("beta")
        val c = file("gamma")
        val graph = VaultGraphIndex(
            nodes = listOf(a, b, c),
            edges = listOf(VaultResolvedLink(a, VaultMarkdownLink("beta", null, null, false, true), b)),
            indexedNoteCount = 3,
            skippedNoteCount = 0,
            unresolvedLinkCount = 0
        )
        val first = VaultGraphSimulation(graph)
        val second = VaultGraphSimulation(graph)
        val initial = first.positions()
        initial.values.forEach { point ->
            assertTrue("Initial nodes should start in a centered cloud", distance(point, VaultGraphPosition(0.5f, 0.5f)) <= 0.2201f)
        }

        repeat(90) {
            first.step(1f / 60f)
            second.step(1f / 60f)
        }

        val moved = first.positions()
        assertTrue("Nodes should continue to drift after the initial layout", initial != moved)
        assertEquals("The same graph and frame sequence must be deterministic", moved, second.positions())
        moved.values.forEach { point ->
            assertTrue(point.x in 0.19f..0.81f)
            assertTrue(point.y in 0.19f..0.81f)
            assertTrue("Nodes should stay inside the circular center region",
                distance(point, VaultGraphPosition(0.5f, 0.5f)) <= 0.3001f)
        }
    }

    private fun distance(a: VaultGraphPosition, b: VaultGraphPosition): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    @Test
    fun emptyAndSingleNodeGraphsHaveStableLayouts() {
        val empty = VaultGraphIndex(emptyList(), emptyList(), 0, 0, 0)
        assertTrue(VaultGraphLayout.positions(empty).isEmpty())

        val only = file("only")
        val single = VaultGraphIndex(listOf(only), emptyList(), 1, 0, 0)
        assertEquals(mapOf("only" to VaultGraphPosition(0.5f, 0.5f)), VaultGraphLayout.positions(single))
        assertEquals(mapOf("only" to VaultGraphPosition(0.5f, 0.5f)), VaultGraphSimulation(single).positions())
    }
}
