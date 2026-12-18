package com.atom.app.audio

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Where captured audio frames go so other components (the wake word detector, story 3) can collect them. */
interface AudioFrameBus {
    val frames: SharedFlow<ShortArray>
    suspend fun publish(frame: ShortArray)
}

class AudioFrameBusImpl(extraBufferCapacity: Int = 64) : AudioFrameBus {
    private val _frames = MutableSharedFlow<ShortArray>(extraBufferCapacity = extraBufferCapacity)
    override val frames: SharedFlow<ShortArray> = _frames.asSharedFlow()

    override suspend fun publish(frame: ShortArray) {
        _frames.emit(frame)
    }
}

/** The app-wide instance other components collect from. Tests should construct their own [AudioFrameBusImpl]. */
object AtomAudioBus : AudioFrameBus by AudioFrameBusImpl()
