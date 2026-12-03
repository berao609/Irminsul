package com.irminsul.codex.presentation

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class CodexTextRolesTest {
    @Test
    fun rolesMatchOwnerApprovedTypographyScale() {
        assertRole(CodexTextRoles.display, 22f, FontWeight.Bold)
        assertRole(CodexTextRoles.screenTitle, 20f, FontWeight.SemiBold)
        assertRole(CodexTextRoles.secondaryTitle, 18f, FontWeight.SemiBold)
        assertRole(CodexTextRoles.sectionTitle, 16f, FontWeight.SemiBold)
        assertRole(CodexTextRoles.body, 14f, FontWeight.Normal)
        assertRole(CodexTextRoles.supportingBody, 12f, FontWeight.Normal)
        assertRole(CodexTextRoles.compactLabel, 10f, FontWeight.Medium)
    }

    private fun assertRole(style: androidx.compose.ui.text.TextStyle, size: Float, weight: FontWeight) {
        assertEquals(size, style.fontSize.value, 0f)
        assertEquals(weight, style.fontWeight)
    }
}
