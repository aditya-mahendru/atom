package com.atom.app.timers

import com.atom.app.agent.ToolOutcome
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SetAlarmToolTest {
    private fun manager() = ReminderManager(ReminderStore(FakeSharedPreferences()), FakeAlarmScheduler())

    @Test
    fun `sets an alarm at the given absolute time`() = runTest {
        val manager = manager()
        val tool = SetAlarmTool(manager)

        val outcome = tool.call("""{"name": "wake up", "fire_at": "2026-12-20T07:00:00-05:00"}""") as ToolOutcome.Success

        assertTrue(outcome.result.contains("wake up"))
        val created = manager.list().single()
        assertEquals("wake up", created.name)
        assertEquals(ReminderKind.ALARM, created.kind)
        assertEquals(Instant.parse("2026-12-20T12:00:00Z").toEpochMilli(), created.fireAtEpochMillis)
    }

    @Test
    fun `a fire_at without a UTC offset is rejected`() = runTest {
        val manager = manager()
        val tool = SetAlarmTool(manager)

        val outcome = tool.call("""{"name": "wake up", "fire_at": "2026-12-20T07:00:00"}""")

        assertTrue(outcome is ToolOutcome.Failure)
        assertTrue(manager.list().isEmpty())
    }

    @Test
    fun `malformed arguments fail instead of throwing`() = runTest {
        val outcome = SetAlarmTool(manager()).call("not json")

        assertTrue(outcome is ToolOutcome.Failure)
    }
}
