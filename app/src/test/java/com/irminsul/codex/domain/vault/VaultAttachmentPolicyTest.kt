package com.irminsul.codex.domain.vault

import org.junit.Assert.*
import org.junit.Test

class VaultAttachmentPolicyTest {
    @Test fun allowsCommonPassiveMediaAndDocuments() {
        listOf("map.png", "photo.JPEG", "clip.mp4", "manual.pdf", "data.csv", "data.json").forEach {
            assertTrue("$it should be discoverable", VaultAttachmentPolicy.isPreviewable(it))
            assertNotNull(VaultAttachmentPolicy.mimeType(it))
        }
    }

    @Test fun rejectsExecutableAndActiveContentExtensions() {
        listOf("script.js", "page.html", "vector.svg", "app.apk", "archive.zip", "unknown.bin").forEach {
            assertFalse("$it must not be opened through the attachment viewer", VaultAttachmentPolicy.isPreviewable(it))
            assertNull(VaultAttachmentPolicy.mimeType(it))
        }
    }
}
