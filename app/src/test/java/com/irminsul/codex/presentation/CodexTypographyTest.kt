package com.irminsul.codex.presentation

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class CodexTypographyTest {
    @Test
    fun sharedTypographyMatchesApprovedRoleSizesAndWeights() {
        assertRole(CodexTypography.displayLarge, 22, FontWeight.Bold)
        assertRole(CodexTypography.headlineLarge, 20, FontWeight.SemiBold)
        assertRole(CodexTypography.headlineMedium, 18, FontWeight.SemiBold)
        assertRole(CodexTypography.titleLarge, 16, FontWeight.SemiBold)
        assertRole(CodexTypography.bodyMedium, 14, FontWeight.Normal)
        assertRole(CodexTypography.bodySmall, 12, FontWeight.Normal)
        assertRole(CodexTypography.labelSmall, 10, FontWeight.Medium)
    }

    private fun assertRole(style: TextStyle, sizeSp: Int, weight: FontWeight) {
        assertEquals(sizeSp.toFloat(), style.fontSize.value, 0.01f)
        assertEquals(weight, style.fontWeight)
    }
}
