package com.irminsul.codex.domain.vault

import org.junit.Assert.*
import org.junit.Test

class VaultSearchEngineTest {
    private fun file(id: String, name: String, path: String = name) =
        VaultFile(id, name, path, 40, 1, false)
    private fun note(file: VaultFile, content: String) =
        VaultNote(file, content, "revision-" + file.documentId)

    @Test fun ranksTitleAndMetadataAboveBodyMatchesAndKeepsProvenance() {
        val atlas = file("1", "atlas.md", "Projects/atlas.md")
        val other = file("2", "meeting.md")
        val notes = mapOf("1" to note(atlas, "# Atlas\nA long project plan."),
            "2" to note(other, "We discussed the atlas in this meeting."))
        val docs = mapOf("1" to VaultMarkdownParser.parse("---\ntitle: Atlas\naliases: [Project Atlas]\ntags: [research]\n---\n# Overview", "atlas.md"),
            "2" to VaultMarkdownParser.parse(notes.getValue("2").content, "meeting.md"))
        val results = VaultSearchEngine.search("atlas", listOf(atlas, other), docs, notes)
        assertEquals(listOf("1", "2"), results.map { it.file.documentId })
        assertEquals("revision-1", results.first().sourceRevision)
        assertTrue(results.first().matchedFields.contains("title"))
    }

    @Test fun supportsMultipleTermsAndReturnsSourceSnippet() {
        val source = file("1", "notes.md")
        val body = "Nothing here\nA local graph connects memory and projects."
        val note = note(source, body)
        val result = VaultSearchEngine.search("graph memory", listOf(source),
            mapOf("1" to VaultMarkdownParser.parse(body, "notes.md")), mapOf("1" to note))
        assertEquals(1, result.size)
        assertEquals("A local graph connects memory and projects.", result.single().snippet)
    }

    @Test fun ignoresEmptyQueriesAndEnforcesResultLimit() {
        val source = file("1", "atlas.md")
        val note = note(source, "Atlas")
        val docs = mapOf("1" to VaultMarkdownParser.parse("Atlas", "atlas.md"))
        val notes = mapOf("1" to note)
        assertTrue(VaultSearchEngine.search("   ", listOf(source), docs, notes).isEmpty())
        assertEquals(1, VaultSearchEngine.search("atlas", listOf(source), docs, notes, limit = 1).size)
        try {
            VaultSearchEngine.search("atlas", listOf(source), docs, notes, limit = 101)
            fail("Expected invalid result limit")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun usesWholeTokenBoundariesLikeSharedLocalRetrieval() {
        val source = file("1", "catalog.md")
        val note = note(source, "The catalog contains entries.")
        val docs = mapOf("1" to VaultMarkdownParser.parse(note.content, "catalog.md"))
        assertTrue(VaultSearchEngine.search("cat", listOf(source), docs, mapOf("1" to note)).isEmpty())
        assertEquals(1, VaultSearchEngine.search("catalog", listOf(source), docs, mapOf("1" to note)).size)
    }

    @Test fun doesNotReturnUnmatchedNotes() {
        val source = file("1", "unrelated.md")
        val note = note(source, "Completely different text")
        val docs = mapOf("1" to VaultMarkdownParser.parse(note.content, "unrelated.md"))
        assertTrue(VaultSearchEngine.search("missing", listOf(source), docs, mapOf("1" to note)).isEmpty())
    }
}
