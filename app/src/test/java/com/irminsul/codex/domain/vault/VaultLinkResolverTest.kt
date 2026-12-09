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

    @Test fun graphContainsOnlyUniquelyResolvedLinks() {
        val source = file("a", "source.md")
        val target = file("b", "target.md")
        val docs = mapOf(
            "a" to VaultMarkdownParser.parse("[[target]] [[absent]]", "source.md"),
            "b" to VaultMarkdownParser.parse("# Target", "target.md")
        )
        val graph = VaultLinkResolver.buildGraph(listOf(source, target), docs)
        assertEquals(2, graph.nodes.size)
        assertEquals(1, graph.edges.size)
        assertEquals(1, graph.unresolvedLinkCount)
    }

    @Test fun graphCountsAmbiguousTargetsAndSkippedNotes() {
        val source = file("a", "index.md")
        val one = file("b", "one/Overview.md")
        val two = file("c", "two/Overview.md")
        val skipped = file("d", "skipped.md")
        val docs = mapOf(
            "a" to VaultMarkdownParser.parse("[[Overview]]", "index.md"),
            "b" to VaultMarkdownParser.parse("# One", "Overview.md"),
            "c" to VaultMarkdownParser.parse("# Two", "Overview.md")
        )
        val graph = VaultLinkResolver.buildGraph(listOf(source, one, two, skipped), docs)
        assertEquals(3, graph.indexedNoteCount)
        assertEquals(1, graph.unresolvedLinkCount)
        assertEquals(1, graph.skippedNoteCount)
        assertTrue(graph.edges.isEmpty())
    }
}
