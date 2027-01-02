package com.irminsul.codex.integration.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultVisualPreparationBudgetTest {
    @Test fun acceptsBoundedPreparationLimits() {
        val budget = VaultVisualPreparationBudget(
            maxSourceBytes = 32L * 1024 * 1024,
            maxPages = 4,
            maxPixelsPerPage = 12_000_000,
            maxDimension = 4096,
            maxEncodedBytesPerPage = 4 * 1024 * 1024
        )
        assertEquals(4, budget.maxPages)
        assertEquals(88, budget.jpegQuality)
    }

    @Test fun rejectsUnboundedOrInvalidLimits() {
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualPreparationBudget(0, 1, 100, 100, 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualPreparationBudget(100, 0, 100, 100, 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualPreparationBudget(100, 1, 0, 100, 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualPreparationBudget(100, 1, 100, 0, 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualPreparationBudget(100, 1, 100, 100, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualPreparationBudget(100, 1, 100, 100, 100, 39)
        }
    }
}
