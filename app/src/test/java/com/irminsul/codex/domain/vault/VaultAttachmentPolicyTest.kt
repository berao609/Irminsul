package com.irminsul.codex.domain.vault

import org.junit.Assert.*
import org.junit.Test

class VaultAttachmentPolicyTest {
    @Test fun allowsCommonPassiveMediaAndDocuments() {
        listOf("map.png", "photo.JPEG", "clip.mp4", "manual.pdf", "data.json").forEach {
            assertTrue("$it should be discoverable", VaultAttachmentPolicy.isPreviewable(it))
            assertNotNull(VaultAttachmentPolicy.mimeType(it))
        }
    }

    @Test fun classifiesNonPreviewableAttachmentsWithoutOpeningThem() {
        assertEquals("text/html", VaultAttachmentPolicy.mimeType("page.html"))
        assertEquals("text/css", VaultAttachmentPolicy.mimeType("theme.css"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            VaultAttachmentPolicy.mimeType("book.xlsx")
        )
        assertEquals("image/bmp", VaultAttachmentPolicy.mimeType("scan.bmp"))
        listOf("data.csv", "page.html", "theme.css", "book.xlsx", "data.tsv").forEach {
            assertFalse("$it is not supported by the passive attachment preview", VaultAttachmentPolicy.isPreviewable(it))
        }
    }

    @Test fun rejectsExecutableAndActiveContentExtensions() {
        listOf("script.js", "vector.svg", "app.apk", "archive.zip", "unknown.bin").forEach {
            assertFalse("$it must not be opened through the attachment viewer", VaultAttachmentPolicy.isPreviewable(it))
            assertNull(VaultAttachmentPolicy.mimeType(it))
        }
    }
}
