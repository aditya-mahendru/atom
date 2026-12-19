package com.atom.app.timers

import com.atom.app.agent.ToolOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class StopRingingToolTest {
    @Test
    fun `fails without calling stopRinging when nothing is ringing`() = runTest {
        // RingingService.ringingReminderId can only ever be null here: nothing in a plain unit
        // test can make the real Service set it (the setter is private to that class), which is
        // itself the one case this tool needs to get right without accidentally calling stop.
        var called = false
        val tool = StopRingingTool(stopRinging = { called = true })

        val outcome = tool.call("{}")

        assertTrue(outcome is ToolOutcome.Failure)
        assertTrue(!called)
    }
}
