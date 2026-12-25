package com.atom.app.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atom.app.ui.AtomColors
import com.atom.app.ui.GlassCard
import java.util.Locale

// Green (not orange) is this screen's own accent, same as the prototype's
// body[data-view=music]{--accent:var(--green)}.
private val InkColor = AtomColors.Ink
private val DimColor = AtomColors.Dim
private val LineColor = AtomColors.Line
private val GreenColor = AtomColors.Green
private val BgColor = AtomColors.Background

private fun formatMs(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}

/**
 * Title/artist/album, a progress bar, and touch controls for play/pause/next/previous/seek -
 * criteria 2 and 3's touch half. [onSeek] receives an absolute position in milliseconds; the
 * slider itself works in a 0f..1f fraction of [nowPlaying]'s duration, like a standard Compose
 * Slider, so this stays independent of how long the track actually is.
 */
@Composable
fun MusicScreen(
    nowPlaying: NowPlaying,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (positionMs: Long) -> Unit,
    activeDeviceName: String?,
    onOpenDevices: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.padding(horizontal = 32.dp)) {
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.Start) {
                Text(nowPlaying.title, color = InkColor, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
                Text(nowPlaying.artist, color = InkColor, fontSize = 20.sp, modifier = Modifier.padding(top = 8.dp))
                Text(nowPlaying.album, color = DimColor, fontSize = 18.sp, modifier = Modifier.padding(top = 2.dp))

                val actualFraction = if (nowPlaying.durationMs > 0) (nowPlaying.progressMs.toFloat() / nowPlaying.durationMs).coerceIn(0f, 1f) else 0f
                // Tracks the thumb's position locally while it's being dragged, so the slider follows the
                // finger immediately without sending a seek request for every intermediate frame - only
                // onValueChangeFinished below actually calls onSeek, once, when the drag ends.
                var draggingFraction by remember { mutableStateOf<Float?>(null) }
                val displayedFraction = draggingFraction ?: actualFraction
                Slider(
                    value = displayedFraction,
                    onValueChange = { newFraction -> draggingFraction = newFraction },
                    onValueChangeFinished = {
                        draggingFraction?.let { onSeek((it * nowPlaying.durationMs).toLong()) }
                        draggingFraction = null
                    },
                    modifier = Modifier.padding(top = 14.dp).fillMaxWidth(),
                    colors = SliderDefaults.colors(thumbColor = InkColor, activeTrackColor = GreenColor, inactiveTrackColor = LineColor),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatMs(nowPlaying.progressMs), color = DimColor, fontSize = 14.sp)
                    Text(formatMs(nowPlaying.durationMs), color = DimColor, fontSize = 14.sp)
                }

                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconButton(onClick = onPrevious, modifier = Modifier.semantics { contentDescription = "Previous track" }) {
                        SkipIcon(forward = false, color = InkColor)
                    }
                    Box(
                        Modifier.size(58.dp).background(GreenColor, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(
                            onClick = onPlayPause,
                            modifier = Modifier.semantics { contentDescription = if (nowPlaying.isPlaying) "Pause" else "Play" },
                        ) {
                            PlayPauseIcon(playing = nowPlaying.isPlaying, color = BgColor)
                        }
                    }
                    IconButton(onClick = onNext, modifier = Modifier.semantics { contentDescription = "Next track" }) {
                        SkipIcon(forward = true, color = InkColor)
                    }
                    Row(
                        Modifier.padding(start = 6.dp)
                            .clickable(onClick = onOpenDevices)
                            .semantics { contentDescription = "Change output device" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DeviceIcon(color = DimColor)
                        Text(activeDeviceName ?: "Choose a device", color = DimColor, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(16.dp)) {
        val strokeWidth = size.width * 0.1f
        drawRect(color, topLeft = Offset(size.width * 0.2f, 0f), size = androidx.compose.ui.geometry.Size(size.width * 0.6f, size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(strokeWidth))
        drawCircle(color, radius = size.width * 0.1f, center = Offset(size.width / 2, size.height * 0.68f))
    }
}

@Composable
private fun PlayPauseIcon(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        if (playing) {
            val barWidth = size.width * 0.28f
            drawRect(color, topLeft = Offset(size.width * 0.12f, 0f), size = androidx.compose.ui.geometry.Size(barWidth, size.height))
            drawRect(color, topLeft = Offset(size.width * 0.6f, 0f), size = androidx.compose.ui.geometry.Size(barWidth, size.height))
        } else {
            val path = Path().apply {
                moveTo(size.width * 0.12f, 0f)
                lineTo(size.width * 0.92f, size.height / 2)
                lineTo(size.width * 0.12f, size.height)
                close()
            }
            drawPath(path, color)
        }
    }
}

/** Mirrors design/atom-display-prototype.html's own prev/next SVGs: a triangle plus a trailing bar. */
@Composable
private fun SkipIcon(forward: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val barWidth = size.width * 0.12f
        val triangleWidth = size.width * 0.72f
        val path = Path()
        if (forward) {
            drawRect(color, topLeft = Offset(size.width - barWidth, 0f), size = androidx.compose.ui.geometry.Size(barWidth, size.height))
            path.moveTo(0f, 0f)
            path.lineTo(triangleWidth, size.height / 2)
            path.lineTo(0f, size.height)
        } else {
            drawRect(color, topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(barWidth, size.height))
            path.moveTo(size.width, 0f)
            path.lineTo(size.width - triangleWidth, size.height / 2)
            path.lineTo(size.width, size.height)
        }
        path.close()
        drawPath(path, color)
    }
}

/** A quiet, centered spinner shown while [MusicScreen] is waiting on the first poll after the
 * display switches over - avoids a blank/flashing screen for the one frame before data arrives. */
@Composable
fun MusicScreenLoading(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = GreenColor)
    }
}
