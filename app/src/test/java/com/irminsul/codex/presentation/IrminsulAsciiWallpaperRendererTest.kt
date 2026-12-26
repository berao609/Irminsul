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
    fun everyWallpaperMapsToItsIntendedScene() {
        assertEquals(null, IrminsulWallpaper.NONE.toAsciiScene())
        assertEquals(IrminsulAsciiSceneView.Scene.AURORA, IrminsulWallpaper.AURORA.toAsciiScene())
        assertEquals(IrminsulAsciiSceneView.Scene.SAKURA_SUNSET, IrminsulWallpaper.SUNSET.toAsciiScene())
        assertEquals(IrminsulAsciiSceneView.Scene.OCEAN, IrminsulWallpaper.OCEAN.toAsciiScene())
        assertEquals(IrminsulAsciiSceneView.Scene.MIDNIGHT, IrminsulWallpaper.MIDNIGHT.toAsciiScene())
    }

    @Test
    fun animationClockPreservesElapsedTimeAcrossPauseAndResume() {
        val clock = AsciiWallpaperAnimationClock()
        clock.start(1_000L)
        assertEquals(250L, clock.elapsedMillis(1_250L))
        clock.pause(1_400L)
        assertEquals(400L, clock.elapsedMillis(1_900L))
        clock.start(2_000L)
        assertEquals(550L, clock.elapsedMillis(2_150L))
        clock.pause(2_150L)
        assertEquals(550L, clock.elapsedMillis(9_000L))
    }

    @Test
    fun animationClockStartIsIdempotentAndNeverMovesBackwards() {
        val clock = AsciiWallpaperAnimationClock()
        clock.start(5_000L)
        clock.start(7_000L)
        assertEquals(100L, clock.elapsedMillis(5_100L))
        clock.pause(4_000L)
        assertEquals(0L, clock.elapsedMillis(8_000L))
    }

    @Test
    fun firstLaunchDefaultsToPureAmoledBlack() {
        assertEquals(IrminsulWallpaper.NONE.name, DEFAULT_IRMINSUL_WALLPAPER_NAME)
    }
}
