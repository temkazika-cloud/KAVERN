package com.pocketbrain.ai

/** Deterministic guards for bounded agent execution, retries and dependency readiness. */
internal object AgentExecutionRules {
    enum class Failure { TRANSIENT, INVALID_INPUT, PERMISSION, TOOL_UNAVAILABLE, UNKNOWN }
    enum class Retry { RETRY, REPLAN, STOP }

    data class ExecutionDecision(
        val retry: Retry,
        val delayMillis: Long,
        val reason: String
    )

    // Hard bounds prevent the local agent from looping indefinitely on failing tools.
    const val MAX_ATTEMPTS_PER_TASK = 2
    const val MAX_TOTAL_TASK_ATTEMPTS = 8
    const val MAX_TASK_INPUT_CHARS = 2400

    fun classifyFailure(message: String): Failure {
        val q = message.lowercase()
        return when {
            listOf("timeout", "timed out", "temporary", "temporarily", "connection reset", "429", "503").any(q::contains) -> Failure.TRANSIENT
            listOf("permission denied", "not permitted", "access denied", "403").any(q::contains) -> Failure.PERMISSION
            listOf("unavailable", "not installed", "unsupported tool", "tool missing").any(q::contains) -> Failure.TOOL_UNAVAILABLE
            listOf("invalid input", "malformed", "parse error", "syntax error", "400").any(q::contains) -> Failure.INVALID_INPUT
            else -> Failure.UNKNOWN
        }
    }

    fun decision(failure: Failure, attempt: Int, alternativeAvailable: Boolean): ExecutionDecision {
        require(attempt >= 1)
        return when {
            failure == Failure.TRANSIENT && attempt < MAX_ATTEMPTS_PER_TASK ->
                ExecutionDecision(Retry.RETRY, retryDelayMillis(attempt), "Повтор допустим только для временной ошибки с ограниченной задержкой.")
            failure == Failure.TOOL_UNAVAILABLE && alternativeAvailable ->
                ExecutionDecision(Retry.REPLAN, 0, "Инструмент недоступен; выбери альтернативный путь.")
            failure == Failure.UNKNOWN && alternativeAvailable && attempt == 1 ->
                ExecutionDecision(Retry.REPLAN, 0, "Причина неизвестна; один раз попробуй альтернативный инструмент.")
            else -> ExecutionDecision(Retry.STOP, 0, "Повтор не разрешён; сообщи о причине без выдумывания результата.")
        }
    }

    fun retryDelayMillis(attempt: Int): Long {\n        require(attempt >= 1)\n        return (250L shl (attempt - 1).coerceAtMost(3)).coerceAtMost(2_000L)\n    }\n\n    fun dependencyReady(taskIds: Set<String>, completedIds: Set<String>, dependencies: List<String>): Boolean =
        dependencies.all { it in taskIds && it in completedIds }

    fun boundedTaskInput(input: String): String? =
        input.trim().takeIf { it.isNotEmpty() && it.length <= MAX_TASK_INPUT_CHARS }
}
