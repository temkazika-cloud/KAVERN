package com.pocketbrain.ai

import org.junit.Assert.*
import org.junit.Test

class AgentExecutionRulesTest {
    @Test fun classifiesTransientAndHardFailures() {
        assertEquals(AgentExecutionRules.Failure.TRANSIENT, AgentExecutionRules.classifyFailure("request timeout"))
        assertEquals(AgentExecutionRules.Failure.PERMISSION, AgentExecutionRules.classifyFailure("permission denied"))
        assertEquals(AgentExecutionRules.Failure.INVALID_INPUT, AgentExecutionRules.classifyFailure("parse error"))
        assertEquals(AgentExecutionRules.Failure.UNKNOWN, AgentExecutionRules.classifyFailure("unexpected failure"))
    }

    @Test fun failureClassificationIsCaseInsensitive() {
        assertEquals(AgentExecutionRules.Failure.TRANSIENT, AgentExecutionRules.classifyFailure("REQUEST TIMEOUT"))
        assertEquals(AgentExecutionRules.Failure.PERMISSION, AgentExecutionRules.classifyFailure("PERMISSION DENIED"))
    }

    @Test fun boundedRetryPolicyStopsAndReplans() {
        assertEquals(AgentExecutionRules.Retry.RETRY, AgentExecutionRules.decision(AgentExecutionRules.Failure.TRANSIENT, 1, false).retry)
        assertEquals(AgentExecutionRules.Retry.STOP, AgentExecutionRules.decision(AgentExecutionRules.Failure.TRANSIENT, 2, false).retry)
        assertEquals(AgentExecutionRules.Retry.REPLAN, AgentExecutionRules.decision(AgentExecutionRules.Failure.TOOL_UNAVAILABLE, 1, true).retry)
        assertEquals(AgentExecutionRules.Retry.STOP, AgentExecutionRules.decision(AgentExecutionRules.Failure.PERMISSION, 1, true).retry)
    }

    @Test fun dependenciesRequireKnownCompletedIds() {
        val ids = setOf("a", "b", "c")
        assertTrue(AgentExecutionRules.dependencyReady(ids, setOf("a"), listOf("a")))
        assertFalse(AgentExecutionRules.dependencyReady(ids, setOf("a"), listOf("b")))
        assertFalse(AgentExecutionRules.dependencyReady(ids, setOf("a"), listOf("missing")))
        assertTrue(AgentExecutionRules.dependencyReady(ids, setOf("a", "b"), listOf("a", "b")))
    }

    @Test fun inputIsBoundedAndTrimmed() {
        assertEquals("hello", AgentExecutionRules.boundedTaskInput(" hello "))
        assertNull(AgentExecutionRules.boundedTaskInput(" "))
        assertNull(AgentExecutionRules.boundedTaskInput("x".repeat(2401)))
    }
}
