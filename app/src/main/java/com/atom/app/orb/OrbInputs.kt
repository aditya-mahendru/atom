package com.atom.app.orb

import com.atom.app.audio.TalkState

/** What [OrbState.update] needs each frame, gathered from wherever each signal actually lives. */
data class OrbInputs(
    val talk: TalkState,
    val musicPlaying: Boolean,
    val muted: Boolean,
    val micLevel: Float,
)

/** Where the orb should currently be, in the Y-up pixel space the vertex shader expects. */
data class SlotRect(val centerX: Float, val centerY: Float, val radius: Float)
