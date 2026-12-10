package com.irminsul.codex.presentation

import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowInsetsControllerCompat

@Composable
internal fun IrminsulSystemBars(window: Window, view: View) {
    SideEffect {
        val controller = WindowInsetsControllerCompat(window, view)
        // Dark surfaces require light status-bar and navigation-bar icons.
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }
}
