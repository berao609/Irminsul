package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Test

class VaultWriteRecoveryPolicyAcceptanceTest {
    private val original = "original markdown".toByteArray()
    private val replacement = "replacement markdown".toByteArray()

    @Test
    fun exactReplacementIsRecognizedAsCompletedWithoutRestoration() {
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.ALREADY_COMPLETE,
            VaultWriteRecoveryPolicy.decide(replacement, original, replacement)
        )
    }

    @Test
    fun exactOriginalIsRecognizedAsUntouched() {
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.ORIGINAL_INTACT,
            VaultWriteRecoveryPolicy.decide(original, original, replacement)
        )
    }

    @Test
    fun emptyAndRecognizedReplacementPrefixesAreRestorable() {
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.RESTORE_ORIGINAL,
            VaultWriteRecoveryPolicy.decide(byteArrayOf(), original, replacement)
        )
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.RESTORE_ORIGINAL,
            VaultWriteRecoveryPolicy.decide(replacement.copyOfRange(0, 7), original, replacement)
        )
    }

    @Test
    fun unknownOrNonPrefixPartialContentIsNeverRestoredOver() {
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.CONFLICT,
            VaultWriteRecoveryPolicy.decide("user edit".toByteArray(), original, replacement)
        )
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.CONFLICT,
            VaultWriteRecoveryPolicy.decide(
                replacement.copyOfRange(3, 11),
                original,
                replacement
            )
        )
    }

    @Test
    fun longerMixedContentIsTreatedAsUnknown() {
        assertEquals(
            VaultWriteRecoveryPolicy.Decision.CONFLICT,
            VaultWriteRecoveryPolicy.decide(replacement + "external".toByteArray(), original, replacement)
        )
    }
}
