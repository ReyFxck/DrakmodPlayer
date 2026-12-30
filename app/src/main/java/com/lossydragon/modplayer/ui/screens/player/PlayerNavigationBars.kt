package com.lossydragon.modplayer.ui.screens.player

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Hide only the Android navigation bar while listening; swipe from an edge to reveal it. */
@Composable
internal fun PlayerNavigationBars(enabled: Boolean, immersive: Boolean = false) {
    val window = LocalActivity.current?.window
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(window, view, lifecycle, enabled, immersive) {
        if (!enabled || window == null || view.isInEditMode) {
            onDispose {}
        } else {
            val controller = WindowCompat.getInsetsController(window, view)
            val bars = if (immersive) {
                WindowInsetsCompat.Type.systemBars()
            } else {
                WindowInsetsCompat.Type.navigationBars()
            }
            val previousBehavior = controller.systemBarsBehavior

            fun hide() {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(bars)
            }

            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) hide()
            }
            hide()
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                controller.systemBarsBehavior = previousBehavior
                controller.show(bars)
            }
        }
    }
}
