package com.pocketbrain.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskSchedulerTest {
    @Test fun respectsDependenciesAndReturnsResultsById() = runBlocking {
        val tasks = listOf(
            AgentTask("first", "reason", "A", emptyList()),
            AgentTask("second", "logic", "B", listOf("first")),
            AgentTask("independent", "code", "C", emptyList())
        )
        val results = TaskScheduler.execute(tasks, 2) { task, previous ->
            if (task.id == "second") assertEquals("result-first", previous["first"])
            "result-" + task.id
        }
        assertEquals("result-second", results["second"])
        assertEquals(3, results.size)
    }

    @Test fun boundsParallelWork() = runBlocking {
        val active = AtomicInteger(0)
        val maximum = AtomicInteger(0)
        val tasks = (1..4).map { AgentTask("t$it", "reason", "x", emptyList()) }
        TaskScheduler.execute(tasks, 2) { task, _ ->
            val now = active.incrementAndGet()
            maximum.updateAndGet { old -> maxOf(old, now) }
            delay(30)
            active.decrementAndGet()
            task.id
        }
        assertTrue(maximum.get() in 2..2)
    }

    @Test fun retriesWorkerOnceAfterTransientFailure() = runBlocking {
        val attempts = AtomicInteger(0)
        val tasks = listOf(AgentTask("retry", "reason", "x", emptyList()))
        val result = TaskScheduler.execute(tasks, maxAttempts = 2, retryDelayMs = 0) { _, _ ->
            if (attempts.incrementAndGet() == 1) error("temporary")
            "recovered"
        }
        assertEquals(2, attempts.get())
        assertEquals("recovered", result["retry"])
    }

    @Test fun cancellationIsNeverRetried() = runBlocking {
        val attempts = AtomicInteger(0)
        val tasks = listOf(AgentTask("cancel", "reason", "x", emptyList()))
        try {
            TaskScheduler.execute(tasks, maxAttempts = 3, retryDelayMs = 0) { _, _ ->
                attempts.incrementAndGet()
                throw CancellationException("cancelled")
            }
            throw AssertionError("Expected cancellation")
        } catch (_: CancellationException) {
            assertEquals(1, attempts.get())
        }
    }

    @Test fun rejectsDependencyCycles() = runBlocking {
        val tasks = listOf(
            AgentTask("a", "reason", "A", listOf("b")),
            AgentTask("b", "reason", "B", listOf("a"))
        )
        try {
            TaskScheduler.execute(tasks) { task, _ -> task.id }
            throw AssertionError("Expected cycle rejection")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("cycle"))
        }
    }
}
