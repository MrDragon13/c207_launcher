package com.c207.drive.ui.compose.interop

import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Hosts an existing VD zone view inside Compose.
 *
 * The factory must return a stable view instance owned by the caller; Compose must not
 * recreate or move SurfaceView-backed VD surfaces across recompositions.
 */
@Composable
fun VdZoneHostView(
    factory: (Context) -> View,
    modifier: Modifier = Modifier,
    onRelease: ((View) -> Unit)? = null
) {
    AndroidView(
        factory = factory,
        modifier = modifier,
        update = { /* no-op; host owns surface */ },
        onRelease = { view -> onRelease?.invoke(view) }
    )
}
