package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.nio.charset.StandardCharsets

class VaultContentRevisionTest {
    @Test
    fun identicalSourceBytesProduceIdenticalRevision() {
        val bytes = "Title\n\nBody\n".toByteArray(StandardCharsets.UTF_8)

        assertEquals(VaultContentRevision.from(bytes), VaultContentRevision.from(bytes.copyOf()))
    }

    @Test
    fun anyByteChangeProducesDifferentRevision() {
        val original = "Title\nBody".toByteArray(StandardCharsets.UTF_8)
        val externallyEdited = "Title\nExternal edit".toByteArray(StandardCharsets.UTF_8)

        assertNotEquals(
            VaultContentRevision.from(original),
            VaultContentRevision.from(externallyEdited)
        )
    }

    @Test
    fun sameLengthExternalEditProducesDifferentRevisionEvenWhenMetadataCouldMatch() {
        val original = "alpha".toByteArray(StandardCharsets.UTF_8)
        val replacement = "bravo".toByteArray(StandardCharsets.UTF_8)

        assertEquals(original.size, replacement.size)
        assertNotEquals(
            VaultContentRevision.from(original),
            VaultContentRevision.from(replacement)
        )
    }

    @Test
    fun interruptedWritePolicyNeverRestoresAmbiguousPartialContent() {
        val original = "original note".toByteArray(StandardCharsets.UTF_8)
        val replacement = "replacement note".toByteArray(StandardCharsets.UTF_8)

        assertEquals(
            VaultWriteRecoveryPolicy.Decision.CONFLICT,
            VaultWriteRecoveryPolicy.decide(replacement.copyOfRange(0, 5), original, replacement)
        )
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.CONFLICT,
            VaultWriteRecoveryPolicy.decide(byteArrayOf(), original, replacement)
        )
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.ORIGINAL_INTACT,
            VaultWriteRecoveryPolicy.decide(original, original, replacement)
        )
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.ALREADY_COMPLETE,
            VaultWriteRecoveryPolicy.decide(replacement, original, replacement)
        )
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.CONFLICT,
            VaultWriteRecoveryPolicy.decide("external change".toByteArray(), original, replacement)
        )
    }

    @Test
    fun revisionIsAFullSha256HexDigest() {
        val revision = VaultContentRevision.from(byteArrayOf())

        assertEquals(64, revision.length)
        assertEquals(revision.lowercase(), revision)
        assertEquals(true, revision.all { it in '0'..'9' || it in 'a'..'f' })
    }
}
