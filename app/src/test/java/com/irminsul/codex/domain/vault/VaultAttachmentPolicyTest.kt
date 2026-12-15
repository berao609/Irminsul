package com.irminsul.codex.domain.vault

import org.junit.Assert.*
import org.junit.Test

class VaultAttachmentPolicyTest {
    @Test fun allowsCommonPassiveMediaAndDocuments() {
        listOf("map.png", "photo.JPEG", "clip.mp4", "manual.pdf", "data.csv", "data.json", "data.tsv", "book.xlsx", "page.html", "theme.css").forEach {
            assertTrue("$it should be discoverable", VaultAttachmentPolicy.isPreviewable(it))
            assertNotNull(VaultAttachmentPolicy.mimeType(it))
        }
    }

    @Test fun classifiesMarkupAndWorkbookWithoutOpeningThemAsPassivePreviews() {\n        assertEquals("text/html", VaultAttachmentPolicy.mimeType("page.html"))\n        assertEquals("text/css", VaultAttachmentPolicy.mimeType("theme.css"))\n        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", VaultAttachmentPolicy.mimeType("book.xlsx"))\n        listOf("page.html", "theme.css", "book.xlsx").forEach { assertFalse(VaultAttachmentPolicy.isPreviewable(it)) }\n    }\n\n    @Test fun rejectsExecutableAndActiveContentExtensions() {
        listOf("script.js", "vector.svg", "app.apk", "archive.zip", "unknown.bin").forEach {
            assertFalse("$it must not be opened through the attachment viewer", VaultAttachmentPolicy.isPreviewable(it))
            assertNull(VaultAttachmentPolicy.mimeType(it))
        }
    }
}
