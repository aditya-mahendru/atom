package com.atom.app.timers

import com.atom.app.agent.ToolOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class CancelReminderToolTest {
    private fun manager() = ReminderManager(ReminderStore(FakeSharedPreferences()), FakeAlarmScheduler())

    @Test
    fun `cancels an existing reminder by name`() = runTest {
        val manager = manager()
        manager.create("pasta", ReminderKind.TIMER, 1000L)

        val outcome = CancelReminderTool(manager).call("""{"name": "pasta"}""") as ToolOutcome.Success

        assertTrue(outcome.result.contains("pasta"))
        assertTrue(manager.list().isEmpty())
    }

    @Test
    fun `a name that doesn't exist fails, not succeeds silently`() = runTest {
        val outcome = CancelReminderTool(manager()).call("""{"name": "no such timer"}""")

        assertTrue(outcome is ToolOutcome.Failure)
    }

    @Test
    fun `malformed arguments fail instead of throwing`() = runTest {
        val outcome = CancelReminderTool(manager()).call("not json")

        assertTrue(outcome is ToolOutcome.Failure)
    }
}
