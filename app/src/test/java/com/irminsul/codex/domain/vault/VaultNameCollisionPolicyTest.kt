package com.irminsul.codex.domain.vault

import org.junit.Assert.assertThrows
import org.junit.Test

class VaultNameCollisionPolicyTest {
    @Test fun creationRejectsCaseInsensitiveCollision() {
        assertThrows(IllegalStateException::class.java) {
            VaultNameCollisionPolicy.requireUnique(
                "Notes.md",
                listOf(VaultSiblingName("existing", "notes.MD"))
            )
        }
    }

    @Test fun renameIgnoresOnlyTheSourceDocumentAndStillRejectsOtherCollisions() {
        VaultNameCollisionPolicy.requireUnique(
            "renamed.md",
            listOf(VaultSiblingName("source", "renamed.md")),
            excludingDocumentId = "source"
        )
        assertThrows(IllegalStateException::class.java) {
            VaultNameCollisionPolicy.requireUnique(
                "renamed.md",
                listOf(VaultSiblingName("source", "old.md"), VaultSiblingName("other", "RENAMED.MD")),
                excludingDocumentId = "source"
            )
        }
    }
}
