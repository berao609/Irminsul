package com.irminsul.codex.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OcrImageRegionTest {
    @Test
    fun parsesPersistedRenderedPixelRegion() {
        assertEquals(
            OcrImageRegion(left = 1, top = 2, right = 101, bottom = 52, width = 512, height = 256),
            OcrImageRegion.parse("region:rendered-pixel:1,2,101,52@512x256")
        )
    }

    @Test
    fun rejectsMalformedOrOutOfBoundsRegion() {
        assertNull(OcrImageRegion.parse("region:rendered-pixel:1,2,101,52"))
        assertNull(OcrImageRegion.parse("region:rendered-pixel:-1,2,101,52@512x256"))
        assertNull(OcrImageRegion.parse("region:rendered-pixel:1,2,513,52@512x256"))
        assertNull(OcrImageRegion.parse("region:rendered-pixel:10,20,5,40@512x256"))
        assertNull(OcrImageRegion.parse("region:rendered-pixel:1,2,101,52@0x256"))
    }
}
