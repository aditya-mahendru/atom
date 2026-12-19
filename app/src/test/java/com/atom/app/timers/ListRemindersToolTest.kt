package com.atom.app.timers

import com.atom.app.agent.ToolOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListRemindersToolTest {
    @Test
    fun `an empty list says so, rather than an empty string`() = runTest {
        val manager = ReminderManager(ReminderStore(FakeSharedPreferences()), FakeAlarmScheduler())

        val outcome = ListRemindersTool(manager).call("{}") as ToolOutcome.Success

        assertEquals("No timers or alarms are set.", outcome.result)
    }

    @Test
    fun `lists every reminder by name`() = runTest {
        val manager = ReminderManager(ReminderStore(FakeSharedPreferences()), FakeAlarmScheduler())
        manager.create("pasta", ReminderKind.TIMER, 1000L)
        manager.create("wake up", ReminderKind.ALARM, 2000L)

        val outcome = ListRemindersTool(manager).call("{}") as ToolOutcome.Success

        assertTrue(outcome.result.contains("pasta"))
        assertTrue(outcome.result.contains("wake up"))
    }
}
