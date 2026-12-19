package com.atom.app.agent

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CurrentTimeToolTest {
    @Test
    fun `returns the clock's time as ISO-8601`() = runTest {
        val clock = Clock.fixed(Instant.parse("2026-12-19T10:15:30Z"), ZoneOffset.UTC)
        val tool = CurrentTimeTool(clock)

        val outcome = tool.call("{}") as ToolOutcome.Success

        assertEquals("2026-12-19T10:15:30Z", outcome.result)
    }
}
