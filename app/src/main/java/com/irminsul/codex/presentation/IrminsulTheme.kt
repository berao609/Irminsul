package com.irminsul.codex.presentation

import android.view.View
import android.view.Window
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal fun IrminsulTheme(
    window: Window,
    view: View,
    content: @Composable () -> Unit
) {
    IrminsulSystemBars(window = window, view = view)
    MaterialTheme(
        colorScheme = IrminsulDarkColors,
        typography = IrminsulTypography,
        shapes = IrminsulShapes
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = androidx.compose.ui.graphics.Color.Transparent
        ) {
            content()
        }
    }
}
