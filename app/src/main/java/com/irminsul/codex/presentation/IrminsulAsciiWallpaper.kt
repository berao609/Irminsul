package com.irminsul.codex.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

internal fun IrminsulWallpaper.toAsciiScene(): IrminsulAsciiSceneView.Scene? = when (this) {
    IrminsulWallpaper.NONE -> null
    IrminsulWallpaper.SUNSET -> IrminsulAsciiSceneView.Scene.SAKURA_SUNSET
    IrminsulWallpaper.OCEAN -> IrminsulAsciiSceneView.Scene.OCEAN
    IrminsulWallpaper.AURORA -> IrminsulAsciiSceneView.Scene.AURORA
    IrminsulWallpaper.MIDNIGHT -> IrminsulAsciiSceneView.Scene.MIDNIGHT
}

@Composable
internal fun IrminsulAsciiWallpaperLayer(
    wallpaper: IrminsulWallpaper,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    preview: Boolean = false
) {
    val scene = wallpaper.toAsciiScene()
    if (scene != null) {
        key(scene, preview) {
            AndroidView(
                modifier = modifier,
                factory = { context ->
                    IrminsulAsciiSceneView(context).apply {
                        configure(scene, preview || !animate)
                        if (!animate || preview) pauseAnimation()
                    }
                },
                update = { view ->
                    view.configure(scene, preview || !animate)
                    if (animate && !preview) view.resumeAnimation() else view.pauseAnimation()
                },
                onRelease = { it.pauseAnimation() }
            )
        }
    }
}
