package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultMarkdownParserTest {
    @Test fun parsesYamlSubsetWithoutChangingSource() {
        val source = """---
title: Home
aliases:
  - Start
  - "Welcome"
tags: [notes, planning]
custom: keep-this
---
# Heading

Body #project and [[Other note|Other]].
"""
        val parsed = VaultMarkdownParser.parse(source)
        assertEquals("Home", parsed.frontmatter["title"])
        assertEquals("keep-this", parsed.frontmatter["custom"])
        assertEquals(listOf("Start", "Welcome"), parsed.aliases)
        assertEquals(listOf("notes", "planning", "project"), parsed.tags)
        assertEquals("Other note", parsed.links.single().target)
        assertEquals("Other", parsed.links.single().label)
        assertTrue(parsed.rawFrontmatter!!.contains("custom: keep-this"))
        assertTrue(source.contains(parsed.rawFrontmatter!!))
    }

    @Test fun extractsEmbedsAndMarkdownAttachmentsSeparatelyFromNoteLinks() {
        val parsed = VaultMarkdownParser.parse(
            "See [[Guide]] and ![[Note]] and ![[assets/map.png]] plus [manual](docs/manual.pdf) and ![cover](cover.webp)."
        )
        assertEquals(setOf("Guide", "Note"), parsed.links.map { it.target }.toSet())
        assertEquals(setOf("assets/map.png", "docs/manual.pdf", "cover.webp"), parsed.attachments.map { it.target }.toSet())
    }

    @Test fun ignoresFrontmatterAndFencedCodeWhenExtractingBodyLinksAndTags() {
        val parsed = VaultMarkdownParser.parse(
            "---\ntags: [meta]\n---\n```md\n[[Fake]] #fake\n```\n[[Real]] #real"
        )
        assertEquals(listOf("Real"), parsed.links.map { it.target })
        assertEquals(listOf("meta", "real"), parsed.tags)
    }

    @Test fun leavesMalformedFrontmatterAsOrdinaryMarkdown() {
        val source = "---\ntitle: incomplete\n# Heading\n[[Target]]"
        val parsed = VaultMarkdownParser.parse(source)
        assertNull(parsed.rawFrontmatter)
        assertEquals(listOf("Target"), parsed.links.map { it.target })
    }

    @Test fun resolvesAliasesAndBuildsBacklinksWithoutGuessingAmbiguousNames() {
        val index = VaultMarkdownIndex.build(
            listOf(
                VaultIndexEntry("a", "folder/A.md", aliases = listOf("First"), links = listOf(VaultMarkdownLink("First"), VaultMarkdownLink("Shared"))),
                VaultIndexEntry("b", "B.md", links = listOf(VaultMarkdownLink("A"))),
                VaultIndexEntry("c", "C.md", aliases = listOf("Shared")),
                VaultIndexEntry("d", "D.md", aliases = listOf("Shared"))
            )
        )
        assertEquals("a", index.resolutions["a"]!![0].resolvedDocumentId)
        assertEquals(listOf("c", "d"), index.resolutions["a"]!![1].ambiguousDocumentIds)
        assertEquals(listOf("a", "b"), index.backlinks["a"])
        assertTrue(index.backlinks["c"].isNullOrEmpty())
    }

    @Test fun resolvesRelativePathsAndCaseInsensitiveMarkdownExtensions() {
        val index = VaultMarkdownIndex.build(
            listOf(
                VaultIndexEntry("source", "notes/Today.md", links = listOf(
                    VaultMarkdownLink("../reference/Guide.MD"),
                    VaultMarkdownLink("Local")
                )),
                VaultIndexEntry("guide", "reference/Guide.md"),
                VaultIndexEntry("local", "notes/Local.markdown")
            )
        )
        assertEquals("guide", index.resolutions["source"]!![0].resolvedDocumentId)
        assertEquals("local", index.resolutions["source"]!![1].resolvedDocumentId)
        assertEquals(listOf("source"), index.backlinks["guide"])
    }

    @Test fun doesNotTreatExternalLinksAsVaultAttachments() {
        val parsed = VaultMarkdownParser.parse("[site](https://example.com) [mail](mailto:a@example.com)")
        assertTrue(parsed.links.isEmpty())
        assertTrue(parsed.attachments.isEmpty())
    }
}
