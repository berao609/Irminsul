package com.irminsul.codex.domain.vault

import org.junit.Assert.*
import org.junit.Test

class VaultLinkResolverTest {
    private fun file(id: String, path: String) = VaultFile(id, path.substringAfterLast('/'), path, 10, 1, false)

    @Test fun resolvesRelativePathAndExtensionlessWikilinks() {
        val source = file("a", "Projects/Plan.md")
        val target = file("b", "Projects/Design.md")
        val docs = mapOf(
            "a" to VaultMarkdownParser.parse("[[Design]]", "Plan.md"),
            "b" to VaultMarkdownParser.parse("# Design", "Design.md")
        )
        val result = VaultLinkResolver.build(listOf(source, target), docs, source)
        assertEquals(target, result.links.single().target)
    }

    @Test fun resolvesAliasesAndReportsAmbiguousNames() {
        val source = file("a", "index.md")
        val first = file("b", "one/Overview.md")
        val second = file("c", "two/Overview.md")
        val docs = mapOf(
            "a" to VaultMarkdownParser.parse("[[Overview]]", "index.md"),
            "b" to VaultMarkdownParser.parse("---\naliases: [Start]\n---\n# One", "Overview.md"),
            "c" to VaultMarkdownParser.parse("# Two", "Overview.md")
        )
        val result = VaultLinkResolver.build(listOf(source, first, second), docs, source)
        assertTrue(result.links.single().isAmbiguous)
        val aliasDocs = docs + ("a" to VaultMarkdownParser.parse("[[Start]]", "index.md"))
        assertEquals(first, VaultLinkResolver.build(listOf(source, first, second), aliasDocs, source).links.single().target)
    }

    @Test fun buildsBacklinksOnlyForUniquelyResolvedTargets() {
        val source = file("a", "Notes/source.md")
        val selected = file("b", "Notes/target.md")
        val docs = mapOf(
            "a" to VaultMarkdownParser.parse("[[target]]", "source.md"),
            "b" to VaultMarkdownParser.parse("# Target", "target.md")
        )
        val result = VaultLinkResolver.build(listOf(source, selected), docs, selected)
        assertEquals(source, result.backlinks.single().source)
        assertTrue(result.links.isEmpty())
    }

    @Test fun normalizesRelativeParentSegments() {
        val source = file("a", "Folder/Sub/source.md")
        val target = file("b", "Folder/target.md")
        val docs = mapOf("a" to VaultMarkdownParser.parse("[[../target]]", "source.md"))
        assertEquals(target, VaultLinkResolver.build(listOf(source, target), docs, source).links.single().target)
    }
    @Test fun buildsWholeVaultGraphWithResolvedEdges() {
        val first = file("a", "Notes/First.md")
        val second = file("b", "Notes/Second.md")
        val third = file("c", "Notes/Third.md")
        val docs = mapOf(
            "a" to VaultMarkdownParser.parse("[[Second]] and [[Third]]", "First.md"),
            "b" to VaultMarkdownParser.parse("[[First]]", "Second.md"),
            "c" to VaultMarkdownParser.parse("# Third", "Third.md")
        )

        val graph = VaultLinkResolver.buildGraph(listOf(first, second, third), docs)

        assertEquals(3, graph.indexedNoteCount)
        assertEquals(3, graph.nodes.size)
        assertEquals(3, graph.edges.size)
        assertEquals(0, graph.unresolvedLinkCount)
        assertEquals(0, graph.skippedNoteCount)
    }

    @Test fun graphCountsAmbiguousAndMissingLinksWithoutGuessing() {
        val source = file("a", "index.md")
        val first = file("b", "one/Overview.md")
        val second = file("c", "two/Overview.md")
        val docs = mapOf(
            "a" to VaultMarkdownParser.parse("[[Overview]] and [[Missing]]", "index.md"),
            "b" to VaultMarkdownParser.parse("# One", "Overview.md"),
            "c" to VaultMarkdownParser.parse("# Two", "Overview.md")
        )

        val graph = VaultLinkResolver.buildGraph(listOf(source, first, second), docs)

        assertTrue(graph.edges.isEmpty())
        assertEquals(2, graph.unresolvedLinkCount)
    }

    @Test fun graphReportsNotesOutsideTheParsedSnapshot() {
        val included = file("a", "included.md")
        val skipped = file("b", "skipped.md")
        val docs = mapOf("a" to VaultMarkdownParser.parse("# Included", "included.md"))

        val graph = VaultLinkResolver.buildGraph(listOf(included, skipped), docs)

        assertEquals(listOf(included), graph.nodes)
        assertEquals(1, graph.skippedNoteCount)
    }

    @Test fun graphDoesNotCreateEdgesToNotesOutsideTheParsedSnapshot() {
        val source = file("a", "index.md")
        val skipped = file("b", "target.md")
        val docs = mapOf("a" to VaultMarkdownParser.parse("[[target]]", "index.md"))

        val graph = VaultLinkResolver.buildGraph(listOf(source, skipped), docs)

        assertEquals(listOf(source), graph.nodes)
        assertTrue(graph.edges.isEmpty())
        assertEquals(1, graph.unresolvedLinkCount)
        assertEquals(1, graph.skippedNoteCount)
    }


}
