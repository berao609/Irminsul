package com.irminsul.codex.presentation

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Renders the existing Irminsul wallpaper compositions as a character field.
 *
 * The scene geometry and palettes intentionally mirror the original Canvas art:
 * aurora ribbons and mountain silhouettes, a warm sun over layered peaks,
 * underwater light and particles, and a quiet star field over mountains.
 */
@Composable
internal fun IrminsulAsciiWallpaperLayer(
    wallpaper: IrminsulWallpaper,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    preview: Boolean = false
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isForeground by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isForeground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var elapsedNanos by remember(wallpaper) { mutableStateOf(0L) }
    LaunchedEffect(wallpaper, animate, isForeground) {
        if (!animate || !isForeground || wallpaper == IrminsulWallpaper.NONE) {
            elapsedNanos = 0L
            return@LaunchedEffect
        }
        while (true) {
            delay(33L)
            elapsedNanos += 33_000_000L
        }
    }

    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            style = Paint.Style.FILL
        }
    }

    Canvas(modifier) {
        val canvas = drawContext.canvas.nativeCanvas
        canvas.drawColor(android.graphics.Color.BLACK)
        if (wallpaper == IrminsulWallpaper.NONE || size.width <= 0f || size.height <= 0f) {
            return@Canvas
        }
        drawAsciiWallpaper(
            canvas = canvas,
            paint = paint,
            wallpaper = wallpaper,
            width = size.width,
            height = size.height,
            timeSeconds = elapsedNanos / 1_000_000_000f,
            density = density,
            preview = preview
        )
    }
}

/** Stable luminance-to-character mapping, kept pure for deterministic unit tests. */
private const val ASCII_GLYPH_RAMP = " .,:-~=+*#%@"
private val ASCII_GLYPH_TEXT = Array(ASCII_GLYPH_RAMP.length) { ASCII_GLYPH_RAMP[it].toString() }

internal fun asciiPreviewLuminance(luminance: Float): Float = sqrt(luminance.coerceIn(0f, 1f))

internal fun asciiGlyphForLuminance(luminance: Float): Char {
    return ASCII_GLYPH_RAMP[asciiGlyphIndexForLuminance(luminance)]
}

private fun asciiGlyphIndexForLuminance(luminance: Float): Int {
    val normalized = luminance.coerceIn(0f, 1f)
    return (normalized * (ASCII_GLYPH_RAMP.length - 1)).roundToInt()
}

private class AsciiCell {
    var color: Int = android.graphics.Color.BLACK
    var luminance: Float = 0f
}

private val AURORA_COLOR_STOPS = intArrayOf(0xFF020817.toInt(), 0xFF09213A.toInt(), 0xFF061522.toInt(), 0xFF010609.toInt())
private val SUNSET_COLOR_STOPS = intArrayOf(0xFF32105C.toInt(), 0xFF9B3E75.toInt(), 0xFFFF9B70.toInt(), 0xFF23113C.toInt())
private val OCEAN_COLOR_STOPS = intArrayOf(0xFF042B55.toInt(), 0xFF087D9D.toInt(), 0xFF03415C.toInt(), 0xFF001827.toInt())
private val MIDNIGHT_COLOR_STOPS = intArrayOf(0xFF02040C.toInt(), 0xFF101A35.toInt(), 0xFF050A18.toInt())

private fun drawAsciiWallpaper(
    canvas: AndroidCanvas,
    paint: Paint,
    wallpaper: IrminsulWallpaper,
    width: Float,
    height: Float,
    timeSeconds: Float,
    density: Float,
    preview: Boolean
) {
    // A stable, moderate grid keeps the visual recognisably ASCII without
    // generating thousands of tiny glyphs on high-density displays.
    val cellWidth = 5.8f * density
    val cellHeight = 8.8f * density
    val columns = (width / cellWidth).toInt().coerceAtLeast(1)
    val rows = (height / cellHeight).toInt().coerceAtLeast(1)
    val actualCellWidth = width / columns
    val actualCellHeight = height / rows

    paint.textSize = actualCellHeight * 0.76f
    val baselineOffset = -(paint.ascent() + paint.descent()) / 2f
    val saveCount = canvas.save()
    val cell = AsciiCell()
    canvas.clipRect(0f, 0f, width, height)

    for (row in 0 until rows) {
        val y = (row + 0.5f) / rows
        val centerY = (row + 0.5f) * actualCellHeight + baselineOffset
        for (column in 0 until columns) {
            val x = (column + 0.5f) / columns
            sampleAsciiWallpaper(wallpaper, x, y, width / height, timeSeconds, cell)
            val displayLuminance = if (preview) asciiPreviewLuminance(cell.luminance) else cell.luminance
            val glyphIndex = asciiGlyphIndexForLuminance(displayLuminance)
            if (glyphIndex == 0) continue
            paint.color = if (preview) blend(cell.color, android.graphics.Color.WHITE, 0.30f) else cell.color
            canvas.drawText(
                ASCII_GLYPH_TEXT[glyphIndex],
                (column + 0.5f) * actualCellWidth,
                centerY,
                paint
            )
        }
    }
    canvas.restoreToCount(saveCount)
}

private fun sampleAsciiWallpaper(
    wallpaper: IrminsulWallpaper,
    x: Float,
    y: Float,
    aspect: Float,
    time: Float,
    result: AsciiCell
) {
    val base = when (wallpaper) {
        IrminsulWallpaper.AURORA -> verticalGradient(
            y,
            AURORA_COLOR_STOPS
        )
        IrminsulWallpaper.SUNSET -> verticalGradient(
            y,
            SUNSET_COLOR_STOPS
        )
        IrminsulWallpaper.OCEAN -> verticalGradient(
            y,
            OCEAN_COLOR_STOPS
        )
        IrminsulWallpaper.MIDNIGHT -> verticalGradient(
            y,
            MIDNIGHT_COLOR_STOPS
        )
        IrminsulWallpaper.NONE -> android.graphics.Color.BLACK
    }

    var color = base
    var luminance = colorLuminance(base) * 1.25f

    when (wallpaper) {
        IrminsulWallpaper.AURORA -> {
            val ribbonOne = 0.34f + sin(x * 10.5f + time * 0.24f) * 0.13f + sin(x * 4.2f - time * 0.10f) * 0.035f
            val ribbonTwo = 0.46f + sin(x * 8.0f - time * 0.18f + 1.4f) * 0.095f
            val ribbonThree = 0.27f + sin(x * 13.0f + time * 0.13f + 2.1f) * 0.055f
            val d1 = abs(y - ribbonOne)
            val d2 = abs(y - ribbonTwo)
            val d3 = abs(y - ribbonThree)
            if (d1 < 0.045f) {
                luminance = max(luminance, 0.70f + (1f - d1 / 0.035f) * 0.24f)
                color = blend(base, 0xFF16D6A0.toInt(), 0.70f)
            } else if (d2 < 0.038f) {
                luminance = max(luminance, 0.62f + (1f - d2 / 0.038f) * 0.20f)
                color = blend(base, 0xFF24AFCB.toInt(), 0.68f)
            } else if (d3 < 0.026f) {
                luminance = max(luminance, 0.58f + (1f - d3 / 0.026f) * 0.18f)
                color = blend(base, 0xFF8C75E8.toInt(), 0.66f)
            }
            if (y < 0.30f && starAt(x, y, 97, 0.955f)) {
                val twinkle = 0.72f + (sin(time * 1.4f + x * 31f + y * 17f) + 1f) * 0.14f
                luminance = max(luminance, twinkle)
                color = 0xFFEAFBFF.toInt()
            }
            val mountain = mountainMask(x, y, 0.62f, 0.12f, 2.1f)
                .coerceAtLeast(mountainMask(x, y, 0.73f, 0.10f, 5.7f))
                .coerceAtLeast(mountainMask(x, y, 0.84f, 0.08f, 8.3f))
            if (mountain > 0f) {
                luminance = max(luminance, 0.30f + mountain * 0.20f)
                color = blend(color, 0xFF031A29.toInt(), 0.78f)
            }
        }
        IrminsulWallpaper.SUNSET -> {
            // Falling sakura: tiny blossoms drift diagonally and loop at a slow,
            // staggered pace so the warm sunset remains visible beneath them.
            val driftX = (x * 17f + sin(time * 0.16f + y * 8f) * 0.035f + time * 0.018f) % 1f
            val fallY = (y * 13f + time * 0.075f + x * 2.7f) % 1f
            val blossomDistance = min(abs(driftX - 0.22f), min(abs(driftX - 0.54f), abs(driftX - 0.83f)))
            if (fallY < 0.035f && blossomDistance < 0.018f) {
                luminance = max(luminance, 0.78f)
                color = 0xFFFFC5D9.toInt()
            } else if (fallY in 0.035f..0.052f && blossomDistance < 0.010f) {
                luminance = max(luminance, 0.55f)
                color = 0xFFFFAFCB.toInt()
            }
            val dx = (x - 0.70f) * aspect
            val dy = y - 0.57f
            val sunDistance = kotlin.math.sqrt(dx * dx + dy * dy)
            if (sunDistance < 0.13f) {
                val edge = (1f - sunDistance / 0.13f).coerceIn(0f, 1f)
                luminance = max(luminance, 0.78f + edge * 0.20f)
                color = blend(base, 0xFFFFE5A0.toInt(), 0.92f)
            }
            val first = mountainMask(x, y, 0.69f, 0.11f, 1.8f)
            val second = mountainMask(x, y, 0.80f, 0.10f, 4.9f)
            val third = mountainMask(x, y, 0.91f, 0.07f, 7.1f)
            when {
                third > 0f -> {
                    luminance = max(luminance, 0.38f)
                    color = blend(color, 0xFF100D21.toInt(), 0.92f)
                }
                second > 0f -> {
                    luminance = max(luminance, 0.44f)
                    color = blend(color, 0xFF201337.toInt(), 0.90f)
                }
                first > 0f -> {
                    luminance = max(luminance, 0.48f)
                    color = blend(color, 0xFF391C55.toInt(), 0.86f)
                }
            }
        }
        IrminsulWallpaper.OCEAN -> {
            val lightBand = 0.58f + sin(x * 11f + time * 0.34f) * 0.045f
            val distance = abs(y - lightBand)
            if (distance < 0.045f) {
                luminance = max(luminance, 0.48f + (1f - distance / 0.045f) * 0.34f)
                color = blend(base, 0xFF40E2D2.toInt(), 0.74f)
            }
            val bubblePhase = (y * 7.5f + time * 0.10f + x * 3.1f) % 1f
            val bubbleX = abs((x * 13f + sin(time * 0.16f + y * 19f) * 0.012f) % 1f - 0.5f)
            if (bubblePhase in 0.02f..0.055f && bubbleX < 0.018f) {
                luminance = max(luminance, 0.76f)
                color = 0xFFB4F5F1.toInt()
            }
            // Slow, independently phased silhouettes: fish glide horizontally;
            // jellyfish pulse and drift upward through the water column.
            val fishPhase = (time * 0.055f + y * 1.7f) % 1f
            val fishCenter = fishPhase
            val fishY = 0.36f + sin(time * 0.22f + x * 8f) * 0.12f
            val fishLocalX = abs(x - fishCenter)
            if (fishLocalX < 0.050f && abs(y - fishY) < 0.014f) {
                luminance = max(luminance, 0.72f)
                color = 0xFFB8F1E9.toInt()
            } else if (fishLocalX in 0.050f..0.068f && abs(y - fishY) < 0.020f) {
                luminance = max(luminance, 0.56f)
                color = 0xFF72D7D0.toInt()
            }
            val jellyX = (0.18f + (time * 0.018f) % 0.68f + sin(time * 0.19f) * 0.035f)
            val jellyY = 0.70f - ((time * 0.025f) % 0.34f)
            val jellyDx = abs(x - jellyX)
            val jellyDy = y - jellyY
            if (jellyDy in -0.026f..0f && jellyDx < 0.026f && jellyDx > 0.008f) {
                luminance = max(luminance, 0.70f)
                color = 0xFF9DE8F1.toInt()
            } else if (jellyDy in 0f..0.055f && jellyDx < 0.018f &&
                sin((jellyDy * 180f) + time * 1.8f) > 0.15f) {
                luminance = max(luminance, 0.52f)
                color = 0xFF72C9E5.toInt()
            }
            val seabed = mountainMask(x, y, 0.86f, 0.055f, 3.4f)
            if (seabed > 0f) {
                luminance = max(luminance, 0.34f)
                color = blend(color, 0xFF001A2A.toInt(), 0.90f)
            }
        }
        IrminsulWallpaper.MIDNIGHT -> {
            if (starAt(x, y, 131, 0.972f)) {
                val twinkle = 0.62f + (sin(time * 0.85f + x * 22f + y * 13f) + 1f) * 0.18f
                luminance = max(luminance, twinkle)
                color = 0xFFE7EDFF.toInt()
            }
            val milkyWayCenter = 0.43f + (x - 0.5f) * 0.34f + sin(x * 5.0f) * 0.025f
            val milkyWayDistance = abs(y - milkyWayCenter)
            val dustNoise = abs(sin(x * 91f + y * 67f) * sin(x * 37f - y * 113f))
            val milkyWay = (1f - milkyWayDistance / 0.19f).coerceIn(0f, 1f) * (0.35f + dustNoise * 0.65f)
            if (milkyWay > 0.10f) {
                luminance = max(luminance, 0.22f + milkyWay * 0.48f)
                color = blend(color, 0xFF9BA8D8.toInt(), milkyWay * 0.52f)
            }
            if (starAt(x, y, 131, 0.965f)) {
                val twinkle = 0.52f + (sin(time * 1.35f + x * 29f + y * 17f) + 1f) * 0.22f
                luminance = max(luminance, twinkle)
                color = 0xFFF0F2FF.toInt()
            }
            val first = mountainMask(x, y, 0.79f, 0.075f, 2.7f)
            val second = mountainMask(x, y, 0.91f, 0.055f, 6.2f)
            if (first > 0f) {
                luminance = max(luminance, 0.34f)
                color = blend(color, 0xFF080F20.toInt(), 0.86f)
            }
            if (second > 0f) {
                luminance = max(luminance, 0.30f)
                color = blend(color, 0xFF030711.toInt(), 0.94f)
            }
        }
        IrminsulWallpaper.NONE -> Unit
    }

    result.color = color
    result.luminance = luminance.coerceIn(0f, 1f)
}

private fun verticalGradient(y: Float, stops: IntArray): Int {
    val position = y.coerceIn(0f, 0.9999f) * (stops.size - 1)
    val index = position.toInt()
    return blend(stops[index], stops[min(index + 1, stops.lastIndex)], position - index)
}

private fun blend(from: Int, to: Int, amount: Float): Int {
    val t = amount.coerceIn(0f, 1f)
    val inverse = 1f - t
    val red = (android.graphics.Color.red(from) * inverse + android.graphics.Color.red(to) * t).roundToInt()
    val green = (android.graphics.Color.green(from) * inverse + android.graphics.Color.green(to) * t).roundToInt()
    val blue = (android.graphics.Color.blue(from) * inverse + android.graphics.Color.blue(to) * t).roundToInt()
    return android.graphics.Color.rgb(red, green, blue)
}

private fun colorLuminance(color: Int): Float {
    return (
        android.graphics.Color.red(color) * 0.2126f +
            android.graphics.Color.green(color) * 0.7152f +
            android.graphics.Color.blue(color) * 0.0722f
        ) / 255f
}

private fun mountainMask(x: Float, y: Float, base: Float, amplitude: Float, phase: Float): Float {
    val ridge = base - abs(sin(x * 10.5f + phase)) * amplitude -
        abs(sin(x * 4.1f + phase * 0.7f)) * amplitude * 0.34f
    return if (y > ridge) ((y - ridge) / (1f - ridge).coerceAtLeast(0.01f)).coerceIn(0f, 1f) else 0f
}

private fun starAt(x: Float, y: Float, seed: Int, threshold: Float): Boolean {
    val column = (x * 83f).toInt()
    val row = (y * 53f).toInt()
    var value = column * 374761393 + row * 668265263 + seed * 1442695041
    value = (value xor (value ushr 13)) * 1274126177
    value = value xor (value ushr 16)
    val normalized = (value ushr 1).toFloat() / Int.MAX_VALUE.toFloat()
    return normalized > threshold
}
