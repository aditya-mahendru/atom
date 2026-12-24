package com.atom.app.orb

import com.atom.app.audio.TalkState
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/**
 * Target shape the orb eases toward on every rendered frame - [update] mutates this. Framework/GL
 * independent (no Android or GL types), so the easing math itself is unit-tested without an EGL
 * context, the same split as [com.atom.app.display.ClockState].
 *
 * Ported from design/atom-display-prototype.html's own `c` object, `ease()` and the non-GL part
 * of its `frame()` loop. Two things are intentionally not ported 1:1, since nothing in this app
 * has a real signal for them yet: the per-beat sway (`ox`/`oy` in the original - needs a real
 * track tempo, story #18's scope, not this one) is dropped, and the three frequency `bands` use a
 * fixed synthetic animation (driven by elapsed time) instead of the original's simulated-tempo
 * one, for the same reason - there's no criterion requiring real frequency-reactive visuals, only
 * that the orb visibly "moves" while music plays, which the swirl/speed/band changes already do.
 *
 * [TalkState.LISTENING] and [TalkState.SPEAKING] both drive [level] from the real microphone
 * (not simulated): while listening that's the user's own voice; while speaking, the mic is still
 * physically capturing (see [com.atom.app.audio.CaptureService]) and acoustically picks up Atom's
 * own voice from the speaker, so it reacts too, just via a different path. [TalkState.THINKING]
 * uses a gentle synthetic pulse instead, since nobody is making deliberate sound for the mic to
 * usefully follow then, and real idle-room level would read as static or jittery depending on
 * ambient noise, neither of which looks like "thinking".
 */
class OrbState {
    companion object {
        /**
         * Wrap period (seconds) for [time]/[phase]. Both feed straight into this class's own
         * sin()/mod() terms and OrbRenderer's uTime/uPhase shader uniforms - always through
         * periodic functions there too - so wrapping is visually harmless. It keeps both Floats
         * far below where Float32 precision breaks down (an idle run previously froze phase
         * around 131072 and time around 524288, after getting visibly steppy well before that),
         * while staying far larger than any sin/mod period in play, so a wrap is an imperceptible
         * once-a-day event, not a visible glitch.
         */
        internal const val TIME_WRAP_SECONDS = 86_400f // 1 day
    }

    var form: Float = 0f; private set
    var green: Float = 0f; private set
    var swirl: Float = 0.35f; private set
    var speed: Float = 0.35f; private set
    var level: Float = 0f; private set
    var mute: Float = 0f; private set
    var band0: Float = 0f; private set
    var band1: Float = 0f; private set
    var band2: Float = 0f; private set
    var x: Float = Float.NaN; private set
    var y: Float = 0f; private set
    var r: Float = 0f; private set
    var phase: Float = 2f; private set
    var time: Float = 0f; private set

    /**
     * [slotCenterX]/[slotCenterY]/[slotRadius] are in the same Y-up pixel space the renderer
     * draws in - where the orb should currently be (the "#slot" box in the prototype).
     * [micLevel] is 0..1, already RMS-normalized ([com.atom.app.audio.AtomMicLevel]).
     */
    fun update(
        dt: Float,
        talk: TalkState,
        musicPlaying: Boolean,
        muted: Boolean,
        micLevel: Float,
        slotCenterX: Float,
        slotCenterY: Float,
        slotRadius: Float,
    ) {
        val talking = talk != TalkState.OFF
        time = (time + dt).mod(TIME_WRAP_SECONDS)

        val on = if (musicPlaying) (if (talking) 0.18f else 1f) else 0f
        val bp = (time * 0.3f).mod(1f)
        band0 = ease(band0, exp(-bp * 4.5f) * on, 20f, dt)
        band1 = ease(band1, exp(-((time * 0.3f + 0.5f).mod(1f)) * 5f) * 0.8f * on, 14f, dt)
        band2 = ease(band2, (0.35f + 0.65f * abs(sin(time * 1.5f) * sin(time * 0.5f))) * 0.7f * on, 14f, dt)

        val levelTarget = when (talk) {
            TalkState.OFF -> 0f
            TalkState.THINKING -> 0.25f + 0.15f * sin(time * 3f)
            TalkState.LISTENING, TalkState.SPEAKING -> micLevel
        }
        level = ease(level, levelTarget, 12f, dt)

        val formTarget = if (musicPlaying || talking) 1f else 0f
        val formDelta = formTarget - form
        form += sign(formDelta) * min(abs(formDelta), dt * 0.75f)

        green = ease(green, if (musicPlaying && !talking) 1f else 0f, 2.6f, dt)
        mute = ease(mute, if (muted) 1f else 0f, 4f, dt)

        val swirlTarget = when (talk) {
            TalkState.THINKING -> 2.6f
            TalkState.LISTENING -> 0.35f
            TalkState.SPEAKING -> 0.5f
            TalkState.OFF -> if (musicPlaying) 0.7f else 0.35f
        }
        swirl = ease(swirl, swirlTarget, 2.5f, dt)

        val speedTarget = when (talk) {
            TalkState.THINKING -> 2.6f
            TalkState.LISTENING -> 0.9f
            TalkState.SPEAKING -> 1.3f
            TalkState.OFF -> if (musicPlaying) 1.1f else 0.35f
        } * (if (muted) 0.4f else 1f)
        speed = ease(speed, speedTarget, 3f, dt)
        phase = (phase + dt * speed).mod(TIME_WRAP_SECONDS)

        if (x.isNaN()) {
            x = slotCenterX
            y = slotCenterY
            r = slotRadius
        }
        x = ease(x, slotCenterX, 3.5f, dt)
        y = ease(y, slotCenterY, 3.5f, dt)
        r = ease(r, slotRadius, 3.5f, dt)
    }

    private fun ease(current: Float, target: Float, rate: Float, dt: Float): Float =
        current + (target - current) * (1f - exp(-dt * rate))
}
