package com.irminsul.codex.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IrminsulAsciiWallpaperRendererTest {
    @Test
    fun previewLuminanceMakesDarkArtworkVisibleAtThumbnailSize() {
        assertTrue(asciiPreviewLuminance(0.01f) > 0.09f)
        assertEquals(1f, asciiPreviewLuminance(1f), 0f)
    }

    @Test
    fun glyphRampMapsDarkCellsToSpacesAndBrightCellsToDenseGlyphs() {
        assertEquals(' ', asciiGlyphForLuminance(0f))
        assertEquals('@', asciiGlyphForLuminance(1f))
        val ramp = " .,:-~=+*#%@"
        assertTrue(ramp.indexOf(asciiGlyphForLuminance(0.8f)) > ramp.indexOf(asciiGlyphForLuminance(0.2f)))
    }

    @Test
    fun glyphRampClampsOutOfRangeLuminance() {
        assertEquals(' ', asciiGlyphForLuminance(-1f))
        assertEquals('@', asciiGlyphForLuminance(2f))
    }

    @Test
    fun originalWallpaperCollectionIsPreserved() {
        assertEquals(
            listOf("NONE", "AURORA", "SUNSET", "OCEAN", "MIDNIGHT"),
            IrminsulWallpaper.entries.map { it.name }
        )
    }

    @Test
    fun firstLaunchDefaultsToPureAmoledBlack() {
        assertEquals(IrminsulWallpaper.NONE.name, DEFAULT_IRMINSUL_WALLPAPER_NAME)
    }
}
