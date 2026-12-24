package com.atom.app.orb

import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Test

class OrbCanvasTest {
    @Test
    fun `landscape slot is centered and capped by the shorter screen dimension`() {
        // Wide screen (1920x1080): height*0.54 (583.2) is the binding constraint, not width*0.60 (1152).
        val slot = slotRectFor(widthPx = 1920, heightPx = 1080, isLandscape = true)
        assertEquals(960f, slot.centerX, 0.01f)
        assertEquals(1080f - 1080f * 0.44f, slot.centerY, 0.01f)
        assertEquals(1080f * 0.54f * 0.40f, slot.radius, 0.01f)
    }

    @Test
    fun `portrait slot uses a width fraction and a different vertical position`() {
        val slot = slotRectFor(widthPx = 1080, heightPx = 1920, isLandscape = false)
        assertEquals(540f, slot.centerX, 0.01f)
        assertEquals(1920f - 1920f * 0.42f, slot.centerY, 0.01f)
        assertEquals(1080f * 0.74f * 0.40f, slot.radius, 0.01f)
    }

    @Test
    fun `landscape music slot sits off-center to one side, smaller than the clock slot`() {
        val slot = slotRectFor(widthPx = 1920, heightPx = 1080, isLandscape = true, isMusicView = true)
        assertEquals(1920f * 0.25f, slot.centerX, 0.01f)
        assertEquals(1080f - 1080f * 0.47f, slot.centerY, 0.01f)
        assertEquals(min(1080f * 0.56f, 1920f * 0.34f) * 0.40f, slot.radius, 0.01f)
    }

    @Test
    fun `portrait music slot is centered but higher and narrower than the clock slot`() {
        val slot = slotRectFor(widthPx = 1080, heightPx = 1920, isLandscape = false, isMusicView = true)
        assertEquals(540f, slot.centerX, 0.01f)
        assertEquals(1920f - 1920f * 0.31f, slot.centerY, 0.01f)
        assertEquals(1080f * 0.64f * 0.40f, slot.radius, 0.01f)
    }
}
