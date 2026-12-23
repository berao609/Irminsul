package com.irminsul.codex.presentation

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal enum class IrminsulWallpaper(val title: String, val description: String) {
    NONE("None", "Pure AMOLED black"),
    AURORA("Aurora", "Northern lights over distant mountains"),
    SUNSET("Sunset", "Warm dusk over layered peaks"),
    OCEAN("Ocean", "Deep water and soft teal light"),
    MIDNIGHT("Midnight", "A quiet star field")
}

internal const val DEFAULT_IRMINSUL_WALLPAPER_NAME = "NONE"

@Composable
internal fun IrminsulWallpaperLayer(
    wallpaper: IrminsulWallpaper,
    modifier: Modifier = Modifier,
    animate: Boolean = true
) {
    IrminsulAsciiWallpaperLayer(
        wallpaper = wallpaper,
        modifier = modifier.fillMaxSize(),
        animate = animate
    )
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
                Text(
                    "Choose an atmosphere for your workspace. Preview changes as you select.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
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
                        Box(
                            Modifier.size(width = 66.dp, height = 82.dp)
                                .background(Color.Black, RoundedCornerShape(10.dp))
                        ) {
                            IrminsulWallpaperLayer(item, Modifier.fillMaxSize(), animate = false)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                item.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (item == selected) {
                            Text("✓", color = Color(0xFFF5B99C), style = MaterialTheme.typography.titleLarge)
                        }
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
