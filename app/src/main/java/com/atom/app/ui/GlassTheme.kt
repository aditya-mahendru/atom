package com.atom.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atom.app.R

/**
 * Story #33's shared palette - one copy of the colors every screen used to redefine for itself
 * (design/atom-display-prototype.html's own values). [Orange] is the clock/listening accent,
 * [Green] the music one; everything else is neutral and screen-independent.
 */
object AtomColors {
    val Background = Color(0xFF0B0706)
    val Ink = Color(0xFFF7EBE0)
    val Dim = Color(0xFFB09C8D)
    val Line = Color(0xFF3A2A22)
    val Orange = Color(0xFFFF9838)
    val Green = Color(0xFF3DDC78)
    val Panel = Color(0xFF1A110D)
    val Scrim = Color(0xCC000000)
}

private val DefaultGlassShape = RoundedCornerShape(24.dp)

/**
 * A translucent "glass" panel: a faint tinted fill plus a top-left-to-bottom-right highlight
 * border, so content behind it (the particle orb, on the clock/music screens) shows through
 * dimly instead of the card reading as a flat, opaque block. Deliberately not a real backdrop
 * blur - Compose has no cheap way to blur the GL orb layer specifically, and a shadow/border/
 * low-alpha fill reads as "glass" well enough without it.
 *
 * [tintColor] and [fillAlpha] default to a light ink touch for cards sitting directly over the
 * orb (clock/music screens), where the whole point is letting it show through and their own text
 * is drawn in that same light ink color so a light, barely-there tint keeps contrast.
 * [DevicePickerSheet] passes a dark [tintColor] (`AtomColors.Panel`) at a much higher [fillAlpha]
 * for its outer sheet instead - it sits over a full screen of content (the music screen), not
 * just the orb, and needs to read as solid for its light-ink text to stay legible; a light tint
 * at high alpha would wash toward that same text color and tank contrast (CRITICAL review finding
 * on MR !41, story #33 - raising fillAlpha alone with the light ink tint did exactly that).
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = DefaultGlassShape,
    elevation: Dp = 8.dp,
    tintColor: Color = AtomColors.Ink,
    fillAlpha: Float = 0.05f,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            // Low alpha (vs. a typical opaque shadow) so it reads as a soft depth cue rather than
            // visibly darkening the translucent fill drawn on top of it (OPTIONAL review finding
            // on MR !41, story #33 - at the previous 0.6f it tinted whatever showed through the
            // card, e.g. putting a dark patch over the orb).
            .shadow(elevation, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
            .background(tintColor.copy(alpha = fillAlpha), shape)
            .border(
                1.dp,
                Brush.linearGradient(listOf(AtomColors.Ink.copy(alpha = 0.22f), AtomColors.Ink.copy(alpha = 0.03f))),
                shape,
            ),
    ) {
        content()
    }
}

// Space Grotesk (Open Font License, github.com/google/fonts/tree/main/ofl/spacegrotesk) - a
// single variable-weight file; each FontWeight below just asks the variable font for a different
// point on its own weight axis rather than needing one static .ttf per weight.
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val AtomFontFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Light, variationSettings = FontVariation.Settings(FontVariation.weight(300))),
    Font(R.font.space_grotesk, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.space_grotesk, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.space_grotesk, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.space_grotesk, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

// Poiret One (Open Font License, github.com/google/fonts/tree/main/ofl/poiretone) - a thin,
// geometric, circular-bowled Art Deco display face, the closest open match for the tall condensed
// look of Microsoft's (non-free) Niagara that Aditya pointed to. One weight only, single use: the
// big clock digits (ClockScreen's TimeAndDate/MiniClock) - too thin and too unusual for body text
// at normal sizes, which stays on [AtomFontFamily].
val AtomDisplayFontFamily = FontFamily(Font(R.font.poiret_one))

/**
 * Wraps Material3's defaults with [AtomColors] so framework widgets (Slider, IconButton, ...) pick
 * up the same palette as the hand-drawn parts of the UI, and puts [AtomFontFamily] on
 * [LocalTextStyle] so every existing `Text(..., fontSize = ..., color = ...)` call across the
 * screens - none of which sets `fontFamily` itself - picks it up too, without having to touch
 * each one individually.
 */
@Composable
fun AtomTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            background = AtomColors.Background,
            surface = AtomColors.Panel,
            primary = AtomColors.Orange,
            onBackground = AtomColors.Ink,
            onSurface = AtomColors.Ink,
        ),
    ) {
        CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.merge(TextStyle(fontFamily = AtomFontFamily))) {
            content()
        }
    }
}
