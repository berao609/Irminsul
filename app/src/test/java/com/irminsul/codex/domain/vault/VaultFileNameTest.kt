package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultFileNameTest {
    @Test fun addsMarkdownExtensionWithoutChangingUnicodeName() {
        assertEquals("東京 Café.md", VaultFileName.validate("東京 Café"))
    }

    @Test fun preservesExistingMarkdownExtension() {
        assertEquals("notes.MD", VaultFileName.validate("notes.MD"))
    }

    @Test fun preservesMarkdownLongExtension() {
        assertEquals("notes.markdown", VaultFileName.validate("notes.markdown"))
    }

    @Test fun rejectsPathTraversalAndSeparators() {
        assertThrows(IllegalArgumentException::class.java) { VaultFileName.validate("../secret") }
        assertThrows(IllegalArgumentException::class.java) { VaultFileName.validate("folder/note") }
        assertThrows(IllegalArgumentException::class.java) { VaultFileName.validate("..") }
    }

    @Test fun rejectsBlankControlAndOversizedNames() {
        assertThrows(IllegalArgumentException::class.java) { VaultFileName.validate("  ") }
        assertThrows(IllegalArgumentException::class.java) { VaultFileName.validate("bad\nname") }
        assertThrows(IllegalArgumentException::class.java) { VaultFileName.validate("x".repeat(101)) }
    }
}
