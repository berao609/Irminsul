package com.irminsul.codex.presentation

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class IrminsulColorSchemeTest {
    @Test
    fun appCanvasUsesTrueBlackForAmoledDisplays() {
        assertEquals(0xFF000000.toInt(), IrminsulDarkColors.background.toArgb())
    }

    @Test
    fun elevatedSurfacesRemainDistinctFromTheBlackCanvas() {
        assertNotEquals(
            IrminsulDarkColors.background,
            IrminsulDarkColors.surface
        )
        assertNotEquals(
            IrminsulDarkColors.surface,
            IrminsulDarkColors.surfaceContainer
        )
        assertNotEquals(
            IrminsulDarkColors.surfaceContainer,
            IrminsulDarkColors.surfaceContainerHigh
        )
    }

    @Test
    fun primaryAccentUsesTheApprovedMintColor() {
        assertEquals(0xFF7DE0B2.toInt(), IrminsulDarkColors.primary.toArgb())
    }
}
