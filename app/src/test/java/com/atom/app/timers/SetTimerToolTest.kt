package com.atom.app.timers

import com.atom.app.agent.ToolOutcome
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SetTimerToolTest {
    private fun manager() = ReminderManager(ReminderStore(FakeSharedPreferences()), FakeAlarmScheduler())

    @Test
    fun `sets a timer for duration_seconds from now`() = runTest {
        val manager = manager()
        val clock = Clock.fixed(Instant.parse("2026-12-19T10:00:00Z"), ZoneOffset.UTC)
        val tool = SetTimerTool(manager, clock)

        val outcome = tool.call("""{"name": "pasta", "duration_seconds": 600}""") as ToolOutcome.Success

        assertTrue(outcome.result.contains("pasta"))
        val created = manager.list().single()
        assertEquals("pasta", created.name)
        assertEquals(ReminderKind.TIMER, created.kind)
        assertEquals(Instant.parse("2026-12-19T10:10:00Z").toEpochMilli(), created.fireAtEpochMillis)
    }

    @Test
    fun `a non-positive duration is rejected without creating anything`() = runTest {
        val manager = manager()
        val tool = SetTimerTool(manager)

        val outcome = tool.call("""{"name": "pasta", "duration_seconds": 0}""")

        assertTrue(outcome is ToolOutcome.Failure)
        assertTrue(manager.list().isEmpty())
    }

    @Test
    fun `malformed arguments fail instead of throwing`() = runTest {
        val tool = SetTimerTool(manager())

        val outcome = tool.call("not json")

        assertTrue(outcome is ToolOutcome.Failure)
    }

    @Test
    fun `a duration that would overflow when converted to millis is rejected without creating anything`() = runTest {
        val manager = manager()
        val tool = SetTimerTool(manager)

        val outcome = tool.call("""{"name": "pasta", "duration_seconds": ${Long.MAX_VALUE}}""")

        assertTrue(outcome is ToolOutcome.Failure)
        assertTrue(manager.list().isEmpty())
    }

    @Test
    fun `a denied exact-alarm permission is reported as a failure, not a silent success`() = runTest {
        val manager = ReminderManager(ReminderStore(FakeSharedPreferences()), FakeAlarmScheduler(schedulingAllowed = false))
        val tool = SetTimerTool(manager)

        val outcome = tool.call("""{"name": "pasta", "duration_seconds": 600}""")

        assertTrue(outcome is ToolOutcome.Failure)
    }
}
