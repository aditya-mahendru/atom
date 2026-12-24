package com.atom.app.music

import com.atom.app.agent.ToolOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicToolsTest {
    @Test
    fun `play calls through and reports success`() = runTest {
        val controller = FakeMusicController(MusicResult.Success)

        val outcome = PlayMusicTool(controller).call("{}")

        assertEquals(1, controller.playCalls)
        assertTrue(outcome is ToolOutcome.Success)
    }

    @Test
    fun `pause calls through and reports success`() = runTest {
        val controller = FakeMusicController(MusicResult.Success)

        val outcome = PauseMusicTool(controller).call("{}")

        assertEquals(1, controller.pauseCalls)
        assertTrue(outcome is ToolOutcome.Success)
    }

    @Test
    fun `next calls through and reports success`() = runTest {
        val controller = FakeMusicController(MusicResult.Success)

        val outcome = NextTrackTool(controller).call("{}")

        assertEquals(1, controller.nextCalls)
        assertTrue(outcome is ToolOutcome.Success)
    }

    @Test
    fun `previous calls through and reports success`() = runTest {
        val controller = FakeMusicController(MusicResult.Success)

        val outcome = PreviousTrackTool(controller).call("{}")

        assertEquals(1, controller.previousCalls)
        assertTrue(outcome is ToolOutcome.Success)
    }

    @Test
    fun `seek converts seconds to milliseconds`() = runTest {
        val controller = FakeMusicController(MusicResult.Success)

        SeekMusicTool(controller).call("""{"position_seconds": 30}""")

        assertEquals(30_000L, controller.lastSeekPositionMs)
    }

    @Test
    fun `seek rejects a negative position without calling the controller`() = runTest {
        val controller = FakeMusicController(MusicResult.Success)

        val outcome = SeekMusicTool(controller).call("""{"position_seconds": -5}""")

        assertTrue(outcome is ToolOutcome.Failure)
        assertEquals(null, controller.lastSeekPositionMs)
    }

    @Test
    fun `seek rejects invalid arguments`() = runTest {
        val outcome = SeekMusicTool(FakeMusicController()).call("""{"nonsense": true}""")

        assertTrue(outcome is ToolOutcome.Failure)
    }

    @Test
    fun `no active device is reported as a failure with an explanatory message`() = runTest {
        val controller = FakeMusicController(MusicResult.NoActiveDevice)

        val outcome = PlayMusicTool(controller).call("{}")

        assertTrue((outcome as ToolOutcome.Failure).message.contains("nothing is currently playing"))
    }

    @Test
    fun `signed out is reported as a distinct failure`() = runTest {
        val controller = FakeMusicController(MusicResult.SignedOut)

        val outcome = PauseMusicTool(controller).call("{}")

        assertTrue((outcome as ToolOutcome.Failure).message.contains("signed in"))
    }

    @Test
    fun `rate limiting is reported as a distinct failure`() = runTest {
        val controller = FakeMusicController(MusicResult.RateLimited)

        val outcome = NextTrackTool(controller).call("{}")

        assertTrue((outcome as ToolOutcome.Failure).message.contains("rate-limiting"))
    }

    @Test
    fun `a network error is reported as a distinct failure`() = runTest {
        val controller = FakeMusicController(MusicResult.NetworkError)

        val outcome = PreviousTrackTool(controller).call("{}")

        assertTrue((outcome as ToolOutcome.Failure).message.contains("couldn't reach Spotify"))
    }
}
