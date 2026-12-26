package com.irminsul.codex.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

internal enum class IrminsulWallpaper(val title: String, val description: String) {
    NONE("None", "Pure AMOLED black"),
    AURORA("Aurora", "Flowing northern lights above a starry mountain range"),
    SUNSET("Sunset", "A warm sunset with gently falling sakura"),
    OCEAN("Ocean", "Quiet sea life drifting through deep teal water"),
    MIDNIGHT("Midnight", "The Milky Way beneath softly twinkling stars")
}

internal const val DEFAULT_IRMINSUL_WALLPAPER_NAME = "NONE"

@Composable
internal fun IrminsulWallpaperLayer(
    wallpaper: IrminsulWallpaper,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    preview: Boolean = false
) {
    IrminsulAsciiWallpaperLayer(
        wallpaper = wallpaper,
        modifier = modifier.fillMaxSize(),
        animate = animate,
        preview = preview
    )
}

@Composable
internal fun WallpaperPickerDialog(
    selected: IrminsulWallpaper,
    onSelect: (IrminsulWallpaper) -> Unit,
    onDismiss: () -> Unit,
    onApply: () -> Unit
) {
    val scrollState = rememberScrollState()
    val accent = Color(0xFF7DE0B2)
    val secondaryText = Color(0xFFB8C9BF)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF101713),
            modifier = Modifier.fillMaxWidth()
                .border(1.dp, Color(0xFF34483C), RoundedCornerShape(28.dp))
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(max = 700.dp)
                    .verticalScroll(scrollState)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Choose wallpaper",
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Tap a design to preview it behind your workspace. Your current choice is marked.",
                    color = secondaryText,
                    style = MaterialTheme.typography.bodySmall
                )

                IrminsulWallpaper.entries.forEach { item ->
                    val isSelected = item == selected
                    val cardShape = RoundedCornerShape(18.dp)
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(cardShape)
                            .background(if (isSelected) Color(0xFF20392D) else Color(0xFF171F1A))
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) accent else Color(0xFF344239),
                                shape = cardShape
                            )
                            .clickable { onSelect(item) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            Modifier.size(width = 92.dp, height = 112.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black)
                                .border(1.dp, Color(0xFF52645A), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (item == IrminsulWallpaper.NONE) {
                                Text(
                                    "AMOLED",
                                    color = Color(0xFFD6E5DC),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            } else {
                                IrminsulWallpaperLayer(
                                    wallpaper = item,
                                    modifier = Modifier.fillMaxSize(),
                                    animate = false,
                                    preview = true
                                )
                            }
                        }
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                item.title,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                item.description,
                                color = secondaryText,
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (isSelected) {
                                Text(
                                    "CURRENTLY SELECTED",
                                    color = accent,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (isSelected) {
                            Surface(color = accent, shape = CircleShape) {
                                Text(
                                    "✓",
                                    color = Color(0xFF062516),
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = Color(0xFFD6E5DC))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onApply) {
                        Text("Apply wallpaper")
                    }
                }
            }
        }
    }
}
