package com.irminsul.codex.presentation

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class IrminsulTextRolesTest {
    @Test
    fun rolesUseTheIrminsulTypographyScale() {
        assertRole(IrminsulTextRoles.display, 22f, FontWeight.Bold)
        assertRole(IrminsulTextRoles.screenTitle, 20f, FontWeight.SemiBold)
        assertRole(IrminsulTextRoles.secondaryTitle, 18f, FontWeight.SemiBold)
        assertRole(IrminsulTextRoles.sectionTitle, 16f, FontWeight.SemiBold)
        assertRole(IrminsulTextRoles.body, 14f, FontWeight.Normal)
        assertRole(IrminsulTextRoles.supportingBody, 12f, FontWeight.Normal)
        assertRole(IrminsulTextRoles.compactLabel, 10f, FontWeight.Medium)
    }

    private fun assertRole(style: androidx.compose.ui.text.TextStyle, size: Float, weight: FontWeight) {
        assertEquals(size, style.fontSize.value, 0f)
        assertEquals(weight, style.fontWeight)
    }
}
