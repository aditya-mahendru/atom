package com.atom.app.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Mirrors design/atom-display-prototype.html's body[data-talk]. */
enum class TalkState { OFF, LISTENING, THINKING, SPEAKING }

/**
 * App-wide, same top-level-singleton shape as [AtomAudioBus] - lets the UI layer (the particle
 * orb, story #17) observe [CaptureService]'s listening/thinking/speaking/muted state without
 * needing a live service instance, which may not exist yet or may outlive the activity that reads
 * it, the same reasoning [AtomAudioBus] itself documents for frames.
 */
object AtomTalkState {
    private val _talk = MutableStateFlow(TalkState.OFF)
    val talk: StateFlow<TalkState> = _talk.asStateFlow()

    private val _muted = MutableStateFlow(false)
    val muted: StateFlow<Boolean> = _muted.asStateFlow()

    fun setTalk(value: TalkState) {
        _talk.value = value
    }

    fun setMuted(value: Boolean) {
        _muted.value = value
    }
}
