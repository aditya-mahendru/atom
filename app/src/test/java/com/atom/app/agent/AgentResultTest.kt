package com.atom.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AgentResultTest {
    @Test
    fun `logSafeSummary never includes the reply text`() {
        val result = AgentResult.Success("the living room lights are on")

        val summary = result.logSafeSummary()

        assertEquals("Success(29 chars)", summary)
        assertFalse(summary.contains("lights"))
    }

    @Test
    fun `logSafeSummary never includes a network error's raw message`() {
        val result = AgentResult.NetworkError("HTTP 401: Incorrect API key provided: sk-...abcd")

        val summary = result.logSafeSummary()

        assertEquals("NetworkError", summary)
        assertFalse(summary.contains("sk-"))
    }

    @Test
    fun `logSafeSummary for Timeout and StepLimitExceeded`() {
        assertEquals("Timeout", AgentResult.Timeout.logSafeSummary())
        assertEquals("StepLimitExceeded", AgentResult.StepLimitExceeded.logSafeSummary())
    }
}
