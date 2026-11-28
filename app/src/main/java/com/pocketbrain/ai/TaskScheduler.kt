package com.pocketbrain.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Bounded dependency-aware execution with one retry for transient worker failures. */
internal object TaskScheduler {
    suspend fun execute(
        tasks: List<AgentTask>,
        maxParallelism: Int = 2,
        maxAttempts: Int = 2,
        retryDelayMs: Long = 200,
        worker: suspend (AgentTask, Map<String, String>) -> String
    ): Map<String, String> {
        require(maxParallelism in 1..4) { "Parallelism must be between 1 and 4." }
        require(maxAttempts in 1..3) { "Attempts must be between 1 and 3." }
        require(retryDelayMs in 0..2000) { "Retry delay is out of bounds." }
        require(tasks.size <= AgentPipelineContract.MAX_TASKS) { "Too many tasks." }
        require(tasks.map { it.id }.distinct().size == tasks.size) { "Duplicate task id." }
        val ids = tasks.map { it.id }.toSet()
        require(tasks.all { task -> task.dependsOn.all { it in ids && it != task.id } }) {
            "Task contains an unknown or self dependency."
        }

        val pending = tasks.toMutableList()
        val results = linkedMapOf<String, String>()
        while (pending.isNotEmpty()) {
            val ready = pending.filter { task -> task.dependsOn.all { it in results } }
            check(ready.isNotEmpty()) { "Task dependency cycle detected." }
            val batch = ready.take(maxParallelism)
            val snapshot = results.toMap()
            val outputs = coroutineScope {
                batch.map { task ->
                    async(Dispatchers.IO) {
                        var attempt = 1
                        while (true) {
                            try {
                                return@async worker(task, snapshot)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                if (attempt >= maxAttempts) throw error
                                delay(retryDelayMs * attempt)
                                attempt++
                            }
                        }
                        @Suppress("UNREACHABLE_CODE")
                        ""
                    }
                }.awaitAll()
            }
            batch.forEachIndexed { index, task ->
                results[task.id] = outputs[index]
                pending.remove(task)
            }
        }
        return results
    }
}
