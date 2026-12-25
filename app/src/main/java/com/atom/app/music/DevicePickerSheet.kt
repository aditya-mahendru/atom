package com.atom.app.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atom.app.ui.AtomColors
import com.atom.app.ui.GlassCard

private val InkColor = AtomColors.Ink
private val DimColor = AtomColors.Dim
private val LineColor = AtomColors.Line
private val GreenColor = AtomColors.Green
private val ScrimColor = AtomColors.Scrim

/**
 * "Play on" - criteria 1 and 3 of story 19: lists the account's Spotify Connect devices, marks
 * the active one, and disables (but still shows) ones Spotify marked restricted. [statusFor]
 * comes from a [DevicePickerState] so "Connecting..." only shows between a tap and the transfer
 * actually being confirmed, not just on the bare request being accepted.
 */
@Composable
fun DevicePickerSheet(
    devices: List<SpotifyDevice>,
    statusFor: (SpotifyDevice) -> DeviceRowStatus,
    onSelect: (SpotifyDevice) -> Unit,
    onVolumeChange: (SpotifyDevice, Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().background(ScrimColor).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
        GlassCard(
            Modifier.widthIn(max = 420.dp)
                .padding(24.dp)
                .clickable(onClick = {}, enabled = false), // absorbs taps so they don't fall through to the scrim's dismiss
            // Dark tint at high alpha (not the default light ink one) so this reads as solid
            // against a full screen of content behind it, not just the orb - and stays readable
            // under this sheet's own light-ink text, unlike a light tint pushed to a high alpha
            // would (CRITICAL review finding on MR !41, story #33).
            tintColor = AtomColors.Panel,
            fillAlpha = 0.92f,
        ) {
            Column(Modifier.padding(18.dp)) {
                Text("Play on", color = InkColor, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                if (devices.isEmpty()) {
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = GreenColor, modifier = Modifier.padding(2.dp))
                        Text("Looking for devices...", color = DimColor, fontSize = 15.sp)
                    }
                }
                devices.forEach { device ->
                    val status = statusFor(device)
                    val subtitle = when {
                        device.isRestricted -> "Can't be controlled from here"
                        status == DeviceRowStatus.CONNECTING -> "Connecting..."
                        status == DeviceRowStatus.PLAYING_HERE -> "Playing here"
                        else -> device.type
                    }
                    val rowColor = if (status == DeviceRowStatus.PLAYING_HERE) GreenColor else InkColor
                    GlassCard(Modifier.fillMaxWidth().padding(top = 10.dp), elevation = 4.dp, fillAlpha = 0.12f) {
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = !device.isRestricted && status != DeviceRowStatus.PLAYING_HERE) { onSelect(device) }
                                .padding(vertical = 10.dp, horizontal = 12.dp),
                        ) {
                            Text(device.name, color = if (device.isRestricted) DimColor else rowColor, fontSize = 16.sp)
                            Text(subtitle, color = DimColor, fontSize = 13.sp)
                            if (status == DeviceRowStatus.PLAYING_HERE && device.volumePercent != null) {
                                // Same reasoning as the seek slider on MusicScreen: only send the request
                                // once, when the drag ends, not on every intermediate frame.
                                var draggingFraction by remember(device.id) { mutableStateOf<Float?>(null) }
                                Slider(
                                    value = draggingFraction ?: device.volumePercent / 100f,
                                    onValueChange = { draggingFraction = it },
                                    onValueChangeFinished = {
                                        draggingFraction?.let { onVolumeChange(device, (it * 100).toInt()) }
                                        draggingFraction = null
                                    },
                                    modifier = Modifier.padding(top = 4.dp).fillMaxWidth(),
                                    colors = SliderDefaults.colors(thumbColor = InkColor, activeTrackColor = GreenColor, inactiveTrackColor = LineColor),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
