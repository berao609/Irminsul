package com.irminsul.codex.domain.vault

import org.junit.Assert.*
import org.junit.Test

class VaultMarkdownParserTest {
    @Test fun parsesCommonFrontmatterScalarsAndLists() {
        val source = """---
title: Project Atlas
aliases:
  - Atlas
  - The Atlas project
tags: [work, "long-term"]
custom:
  nested: value
---

# Heading
Body"""
        val parsed = VaultMarkdownParser.parse(source, "fallback.md")
        assertEquals("Project Atlas", parsed.title)
        assertEquals(listOf("Atlas", "The Atlas project"), parsed.aliases)
        assertEquals(listOf("work", "long-term"), parsed.tags)
        assertTrue(parsed.hasFrontmatter)
        assertTrue(source.startsWith("---\ntitle: Project Atlas"))
    }

    @Test fun extractsInlineTagsAndIgnoresCodeAndFencedExamples() {
        val tick = 96.toChar()
        val fence = tick.toString().repeat(3)
        val source = "# Notes\nUse #project/atlas and #research.\n" +
            tick + "#not-a-tag" + tick + "\n" + fence + "md\n#not-a-tag-either\n[[not-a-link]]\n" + fence
        val parsed = VaultMarkdownParser.parse(source, "notes.md")
        assertEquals(listOf("project/atlas", "research"), parsed.tags)
        assertTrue(parsed.links.isEmpty())
    }

    @Test fun parsesWikilinksAliasesHeadingsAndEmbeds() {
        val source = "See [[Design/Overview#Goals|the goals]].\n![[Assets/diagram.png]]\n[[Daily note]]"
        val links = VaultMarkdownParser.parse(source, "source.md").links
        assertEquals(3, links.size)
        assertEquals("Design/Overview", links[0].target)
        assertEquals("Goals", links[0].heading)
        assertEquals("the goals", links[0].label)
        assertTrue(links[1].isEmbed)
        assertEquals("Assets/diagram.png", links[1].target)
        assertFalse(links[2].isEmbed)
    }

    @Test fun parsesLocalMarkdownLinksAndSkipsExternalTargets() {
        val source = "[Local](../Notes/plan.md#Next)\n[Web](https://example.com)\n![Image](../assets/map.webp)"
        val links = VaultMarkdownParser.parse(source, "source.md").links
        assertEquals(2, links.size)
        assertEquals("../Notes/plan.md", links[0].target)
        assertEquals("Next", links[0].heading)
        assertTrue(links[1].isEmbed)
    }

    @Test fun classifiesReferencedMediaAndDocumentsAsAttachments() {
        val source = "![Map](Assets/map.webp)\\n[Guide](Docs/guide.pdf)\\n[[Notes/next]]\\n[Website](https://example.com)"
        val parsed = VaultMarkdownParser.parse(source, "source.md")
        assertEquals(listOf("Assets/map.webp", "Docs/guide.pdf"), parsed.attachments.map { it.target })
        assertEquals(listOf("Notes/next"), parsed.links.filterNot { it in parsed.attachments }.map { it.target })
    }

    @Test fun usesFirstHeadingThenFilenameAsTitleFallback() {
        assertEquals("Heading title", VaultMarkdownParser.parse("## Heading title", "note.md").title)
        assertEquals("plain-note", VaultMarkdownParser.parse("Body only", "plain-note.md").title)
    }

    @Test fun malformedOrMissingFrontmatterIsNotConsumed() {
        val parsed = VaultMarkdownParser.parse("---\ntitle: Still body\n", "note.md")
        assertFalse(parsed.hasFrontmatter)
        assertEquals("note", parsed.title)
    }
}
