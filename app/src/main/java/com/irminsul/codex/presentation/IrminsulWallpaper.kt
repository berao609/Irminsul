package com.irminsul.codex.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import kotlin.math.sin

internal enum class IrminsulWallpaper(val title: String, val description: String) {
    NONE("None", "Pure AMOLED black"),
    AURORA("Aurora", "Northern lights over distant mountains"),
    SUNSET("Sunset", "Warm dusk over layered peaks"),
    OCEAN("Ocean", "Deep water and soft teal light"),
    MIDNIGHT("Midnight", "A quiet star field")
}

@Composable
internal fun IrminsulWallpaperLayer(
    wallpaper: IrminsulWallpaper,
    modifier: Modifier = Modifier
) {
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        when (wallpaper) {
            IrminsulWallpaper.NONE -> drawRect(Color.Black)
            IrminsulWallpaper.AURORA -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF020817), Color(0xFF09213A), Color(0xFF061522), Color(0xFF010609))))
                repeat(95) { i ->
                    val x = (i * 73.7f % w)
                    val y = (i * 137.3f % (h * 0.58f))
                    drawCircle(Color.White.copy(alpha = 0.22f + (i % 5) * 0.08f), radius = if (i % 9 == 0) 2.1f else 1f, center = Offset(x, y))
                }
                drawAuroraRibbon(h * 0.43f, h * 0.13f, Color(0xFF16D6A0).copy(alpha = 0.34f))
                drawAuroraRibbon(h * 0.49f, h * 0.10f, Color(0xFF24AFCB).copy(alpha = 0.26f))
                drawMountain(w, h, h * 0.61f, Color(0xFF073449), 0.13f)
                drawMountain(w, h, h * 0.72f, Color(0xFF061D30), 0.10f)
                drawMountain(w, h, h * 0.83f, Color(0xFF020D17), 0.16f)
            }
            IrminsulWallpaper.SUNSET -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF32105C), Color(0xFF9B3E75), Color(0xFFFF9B70), Color(0xFF23113C))))
                drawCircle(Color(0xFFFFE5A0), radius = w * 0.13f, center = Offset(w * 0.70f, h * 0.57f))
                drawMountain(w, h, h * 0.69f, Color(0xFF391C55), 0.08f)
                drawMountain(w, h, h * 0.80f, Color(0xFF201337), 0.15f)
                drawMountain(w, h, h * 0.91f, Color(0xFF100D21), 0.12f)
            }
            IrminsulWallpaper.OCEAN -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF042B55), Color(0xFF087D9D), Color(0xFF03415C), Color(0xFF001827))))
                repeat(26) { i ->
                    val x = (i * 61f % w)
                    drawCircle(Color(0xFFB4F5F1).copy(alpha = 0.15f), radius = 2f + (i % 4), center = Offset(x, h * (0.25f + (i % 7) * 0.08f)))
                }
                drawAuroraRibbon(h * 0.58f, h * 0.12f, Color(0xFF40E2D2).copy(alpha = 0.18f))
                drawMountain(w, h, h * 0.85f, Color(0xFF001A2A), 0.07f)
            }
            IrminsulWallpaper.MIDNIGHT -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF02040C), Color(0xFF101A35), Color(0xFF050A18))))
                repeat(125) { i ->
                    val x = (i * 43.3f % w)
                    val y = (i * 91.7f % h)
                    drawCircle(Color.White.copy(alpha = 0.25f + (i % 4) * 0.10f), radius = if (i % 13 == 0) 2f else 0.9f, center = Offset(x, y))
                }
                drawMountain(w, h, h * 0.78f, Color(0xFF080F20), 0.10f)
                drawMountain(w, h, h * 0.90f, Color(0xFF030711), 0.12f)
            }
        }
        if (wallpaper != IrminsulWallpaper.NONE) {
            drawRect(Color.Black.copy(alpha = 0.20f))
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAuroraRibbon(
    centerY: Float,
    amplitude: Float,
    color: Color
) {
    val w = size.width
    val path = Path().apply {
        moveTo(0f, centerY)
        for (step in 0..48) {
            val x = w * step / 48f
            val y = centerY + sin(step / 48f * Math.PI * 4.0).toFloat() * amplitude
            lineTo(x, y)
        }
        lineTo(w, centerY + amplitude * 2.4f)
        lineTo(0f, centerY + amplitude * 2.4f)
        close()
    }
    drawPath(path, Brush.verticalGradient(listOf(color, color.copy(alpha = 0.01f)), startY = centerY - amplitude, endY = centerY + amplitude * 2.4f))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMountain(
    width: Float,
    height: Float,
    baseY: Float,
    color: Color,
    variation: Float
) {
    val path = Path().apply {
        moveTo(0f, baseY)
        for (step in 0..12) {
            val x = width * step / 12f
            val y = baseY - (if (step % 2 == 0) 0.65f else 0.18f) * height * variation - (step % 3) * height * variation * 0.12f
            lineTo(x, y)
        }
        lineTo(width, height)
        lineTo(0f, height)
        close()
    }
    drawPath(path, color)
}

@Composable
internal fun WallpaperPickerDialog(
    selected: IrminsulWallpaper,
    onSelect: (IrminsulWallpaper) -> Unit,
    onDismiss: () -> Unit,
    onApply: () -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color(0xF018202B),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Wallpaper", style = MaterialTheme.typography.headlineSmall)
                Text("Choose an atmosphere for your workspace. Preview changes as you select.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                IrminsulWallpaper.entries.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth()
                            .border(
                                width = if (item == selected) 1.5.dp else 1.dp,
                                color = if (item == selected) Color(0xFFF5B99C) else Color.White.copy(alpha = 0.13f),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable { onSelect(item) }
                            .padding(9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(Modifier.size(width = 66.dp, height = 82.dp).background(Color.Black, RoundedCornerShape(10.dp))) {
                            IrminsulWallpaperLayer(item, Modifier.fillMaxSize())
                        }
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                            Text(item.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (item == selected) Text("✓", color = Color(0xFFF5B99C), style = MaterialTheme.typography.titleLarge)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") }
                    androidx.compose.material3.Button(onClick = onApply) { Text("Apply wallpaper") }
                }
            }
        }
    }
}
