package com.irminsul.codex.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IrminsulAsciiSceneViewTest {
    @Test
    fun eachSceneDrawsItsOwnStaticFrameAtThumbnailSize() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val signatures = IrminsulAsciiSceneView.Scene.entries.map { scene ->
            val view = IrminsulAsciiSceneView(context)
            view.configure(scene, isPreview = true)
            val width = 448
            val height = 896
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, width, height)

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                view.draw(Canvas(bitmap))
                val sample = IntArray(64)
                for (index in sample.indices) {
                    val x = (index * 67) % width
                    val y = (index * 131) % height
                    sample[index] = bitmap.getPixel(x, y)
                }
                sample.fold(1L) { hash, pixel -> hash * 31L + pixel }
            } finally {
                bitmap.recycle()
            }
        }

        assertEquals("All four wallpaper scenes must be represented", 4, signatures.size)
        assertEquals("Each scene should produce a distinct static frame", 4, signatures.toSet().size)
        assertNotEquals(signatures[0], signatures[1])
    }
}
