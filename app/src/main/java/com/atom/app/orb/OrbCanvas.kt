package com.atom.app.orb

import android.opengl.GLSurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.math.min

/**
 * Hosts the GL particle orb as a background layer - see [OrbRenderer] for the rendering itself,
 * ported from design/atom-display-prototype.html's WebGL canvas. [inputsProvider] is read fresh
 * on every drawn frame (from the GL thread), not just on recomposition, since the orb animates
 * continuously regardless of whether anything else on screen changes.
 */
@Composable
fun OrbCanvas(inputsProvider: () -> OrbInputs, modifier: Modifier = Modifier, isMusicView: Boolean = false) {
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    val isLandscape = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val slotHolder = remember { SlotHolder(SlotRect(0f, 0f, 0f)) }

    LaunchedEffect(sizePx, isLandscape, isMusicView) {
        if (sizePx.width > 0 && sizePx.height > 0) {
            slotHolder.value = slotRectFor(sizePx.width, sizePx.height, isLandscape, isMusicView)
        }
    }

    Box(modifier.fillMaxSize().onSizeChanged { sizePx = it }) {
        if (sizePx.width > 0 && sizePx.height > 0) {
            val orbState = remember { OrbState() }
            val lifecycleOwner = LocalLifecycleOwner.current
            var glSurfaceView by remember { mutableStateOf<GLSurfaceView?>(null) }

            // Without this, the GL render thread (and the GPU context/power it holds) keeps
            // running at RENDERMODE_CONTINUOUSLY even while the activity is stopped - GLSurfaceView
            // relies on its own onPause()/onResume() for this, which AndroidView never calls on its
            // behalf.
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_PAUSE -> glSurfaceView?.onPause()
                        Lifecycle.Event.ON_RESUME -> glSurfaceView?.onResume()
                        else -> {}
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    GLSurfaceView(context).apply {
                        setEGLContextClientVersion(2)
                        setRenderer(OrbRenderer(orbState, inputsProvider) { slotHolder.value })
                        // RENDERMODE_CONTINUOUSLY (the default) - the orb animates on its own clock.
                        glSurfaceView = this
                    }
                },
            )
        }
    }
}

/** A plain mutable box the GL thread can read without racing Compose's own recomposition. */
private class SlotHolder(initial: SlotRect) {
    @Volatile var value: SlotRect = initial
}

/**
 * Mirrors design/atom-display-prototype.html's `#slot` box (percentage left/top, width as
 * min(vh,vw) in landscape or a vw fraction in portrait), converted from that CSS's top-left/Y-down
 * space into the Y-up pixel space the vertex shader's `uCenter`/`uRes` expect - the same flip the
 * prototype itself does via `innerHeight - rect.top...`. The 0.40 (not 0.50) radius fraction
 * matches the prototype's own `R.width*.40` - the sphere sits inset within its box, not filling it.
 * [isMusicView] mirrors the prototype's own `body[data-view=music] #slot` override - smaller and
 * off to one side so the title/artist/controls have room next to it, same layout as the clock's
 * own time/events split. [OrbState.update] eases x/y/r toward whatever this returns every frame,
 * so a caller just switching which box it passes in already gets a smooth glide between them for
 * free - no separate transition needed here.
 */
internal fun slotRectFor(widthPx: Int, heightPx: Int, isLandscape: Boolean, isMusicView: Boolean = false): SlotRect {
    val w = widthPx.toFloat()
    val h = heightPx.toFloat()
    val diameter: Float
    val centerXFraction: Float
    val centerYScreenFraction: Float
    if (isMusicView) {
        diameter = if (isLandscape) min(h * 0.56f, w * 0.34f) else w * 0.64f
        centerXFraction = if (isLandscape) 0.25f else 0.5f
        centerYScreenFraction = if (isLandscape) 0.47f else 0.31f
    } else {
        diameter = if (isLandscape) min(h * 0.54f, w * 0.60f) else w * 0.74f
        centerXFraction = 0.5f
        centerYScreenFraction = if (isLandscape) 0.44f else 0.42f
    }
    val centerXPx = w * centerXFraction
    val centerYGlPx = h - h * centerYScreenFraction
    return SlotRect(centerXPx, centerYGlPx, diameter * 0.40f)
}
