package com.irminsul.codex.presentation

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class IrminsulTypographyTest {
    @Test
    fun typographyUsesTheSharedMaterialScale() {
        assertStyle(IrminsulTypography.headlineMedium, 22f, FontWeight.SemiBold)
        assertStyle(IrminsulTypography.headlineSmall, 20f, FontWeight.SemiBold)
        assertStyle(IrminsulTypography.titleLarge, 18f, FontWeight.SemiBold)
        assertStyle(IrminsulTypography.titleMedium, 16f, FontWeight.Medium)
        assertStyle(IrminsulTypography.bodyMedium, 14f, FontWeight.Normal)
        assertStyle(IrminsulTypography.bodySmall, 12f, FontWeight.Normal)
        assertStyle(IrminsulTypography.labelSmall, 11f, FontWeight.Medium)
    }

    private fun assertStyle(
        style: androidx.compose.ui.text.TextStyle,
        size: Float,
        weight: FontWeight
    ) {
        assertEquals(size, style.fontSize.value, 0f)
        assertEquals(weight, style.fontWeight)
    }
}
