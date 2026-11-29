package com.pocketbrain.ai

/** Bounded, deterministic intelligence helpers for the mobile agent pipeline. */
internal object AgentIntelligenceRules {
    data class Complexity(val score: Int, val level: String)
    data class PromptBudget(val question: Int, val memory: Int, val evidence: Int, val dependencies: Int)
    data class OutputAssessment(val complete: Boolean, val reasons: List<String>)

    // 1. Estimate complexity from observable request signals.
    fun analyzeComplexity(question: String): Complexity {
        val value = question.trim().lowercase()
        var score = 0
        if (listOf("создай", "разработай", "реализуй", "исправь", "отладь", "оптимизируй", "докажи", "сравни", "проанализируй").any(value::contains)) score += 2
        if (listOf("код", "программ", "проект", "архитектур", "алгоритм", "система", "база данных", "игр", "software").any(value::contains) ||
            Regex("(?i)(?<![A-Za-z0-9_])code(?![A-Za-z0-9_])").containsMatchIn(value)) score += 2
        if (value.length > 500) score += 2 else if (value.length > 180) score++
        if (value.count { it == '\n' || it == ';' } >= 3) score++
        if (listOf("проверь", "протестируй", "безопасност", "производительност", "совместимост").any(value::contains)) score++
        return Complexity(score.coerceAtMost(10), when { score >= 6 -> "high"; score >= 3 -> "medium"; else -> "low" })
    }

    // 2. Choose a bounded task count for the selected reasoning mode.
    fun recommendedTaskCount(question: String, effort: ReasoningEffort): Int {
        if (effort == ReasoningEffort.LOW) return 1
        return (1 + analyzeComplexity(question).score / 2).coerceIn(1, effort.maxTasks)
    }

    // 3. Correct clear worker-type mistakes.
    fun classifyTaskType(input: String, fallback: String, onlineSearch: Boolean): String {
        val value = input.lowercase()
        fun hasAny(vararg fragments: String): Boolean = fragments.any(value::contains)
        val hasCodeConcept = hasAny("код", "скрипт", "программ", "kotlin", "python", "java") ||
            Regex("(?i)(?<![A-Za-z0-9_])(code|script)(?![A-Za-z0-9_])").containsMatchIn(value)
        val hasCodeAction = hasAny("напиши", "создай", "сгенерируй", "исправь", "отладь", "проверь", "реализуй") ||
            Regex("(?i)(?<![A-Za-z0-9_])(write|create|generate|fix|debug)(?![A-Za-z0-9_])").containsMatchIn(value)
        return when {
            hasAny("переведи", "перевод", "translate", "translation") -> "translate"
            hasCodeConcept && hasCodeAction -> "code"
            hasAny("докажи", "обоснуй", "почему", "сравни", "противореч", "логическ", "гипотез") -> "logic"
            onlineSearch && hasAny("сегодня", "сейчас", "последн", "актуальн", "цен", "стоимость", "курс", "погод", "новост", "расписани") -> "wikipedia"
            else -> fallback
        }
    }

    // 4. Clean and bound model-proposed task text.
    fun normalizeTaskText(raw: String, fallback: String, maxChars: Int): String {
        require(maxChars in 1..4000)
        val cleaned = raw.filter { it == '\n' || it == '\r' || it == '\t' || !Character.isISOControl(it) }.trim().take(maxChars)
        return cleaned.ifBlank { fallback.trim().take(maxChars) }
    }

    // 5. Generate unique task IDs and remap dependency references.
    fun normalizeTaskIds(tasks: List<AgentTask>): List<AgentTask> {
        val used = linkedSetOf<String>()
        val mapping = linkedMapOf<String, String>()
        val normalized = tasks.mapIndexed { index, task ->
            val old = task.id.trim()
            var id = old.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,40}")) && it !in used } ?: ("task_" + (index + 1))
            var suffix = 1
            while (id in used) { id = "task_" + (index + 1) + "_" + suffix; suffix++ }
            used.add(id)
            if (old.isNotBlank() && old !in mapping) mapping[old] = id
            task.copy(id = id)
        }
        return normalized.map { task ->
            task.copy(dependsOn = task.dependsOn.mapNotNull { mapping[it] }.filter { it != task.id }.distinct())
        }
    }

    // 6. Remove unknown, self, duplicate and forward dependency edges.
    fun sanitizeDependencies(tasks: List<AgentTask>): List<AgentTask> {
        val seen = linkedSetOf<String>()
        return tasks.map { task ->
            val valid = task.dependsOn.filter { it in seen && it != task.id }.distinct()
            seen.add(task.id)
            task.copy(dependsOn = valid)
        }
    }

    // 7. Detect cycles using a bounded depth-first traversal.
    fun detectDependencyCycles(tasks: List<AgentTask>): Boolean {
        val graph = tasks.associate { it.id to it.dependsOn.filter { dep -> tasks.any { node -> node.id == dep } } }
        val visiting = hashSetOf<String>()
        val visited = hashSetOf<String>()
        fun visit(id: String): Boolean {
            if (id in visiting) return true
            if (id in visited) return false
            visiting.add(id)
            for (dependency in graph[id].orEmpty()) if (visit(dependency)) return true
            visiting.remove(id)
            visited.add(id)
            return false
        }
        return graph.keys.any { visit(it) }
    }

    // 8. Produce a stable topological order or reject a cyclic graph.
    fun topologicalOrder(tasks: List<AgentTask>): List<AgentTask> {
        require(tasks.size <= AgentPipelineContract.MAX_TASKS)
        require(tasks.map { it.id }.distinct().size == tasks.size)
        require(!detectDependencyCycles(tasks)) { "Task dependency cycle detected." }
        val remaining = tasks.toMutableList()
        val completed = linkedSetOf<String>()
        val ordered = mutableListOf<AgentTask>()
        while (remaining.isNotEmpty()) {
            val ready = remaining.filter { it.dependsOn.all { dependency -> dependency in completed } }
            check(ready.isNotEmpty()) { "Invalid dependency graph." }
            ready.forEach { ordered.add(it); completed.add(it.id); remaining.remove(it) }
        }
        return ordered
    }

    // 9. Select only tasks whose dependencies have completed.
    fun readyTasks(tasks: List<AgentTask>, completedIds: Set<String>, maxParallelism: Int): List<AgentTask> {
        require(maxParallelism in 1..4)
        return tasks.filter { it.id !in completedIds && it.dependsOn.all { dependency -> dependency in completedIds } }.take(maxParallelism)
    }

    // 10. Allocate a strict character budget across prompt evidence sources.
    fun allocatePromptBudget(maxChars: Int): PromptBudget {
        require(maxChars in 400..12000)
        val question = (maxChars * 0.32).toInt()
        val memory = (maxChars * 0.12).toInt()
        val evidence = (maxChars * 0.20).toInt()
        val dependencies = (maxChars * 0.20).toInt()
        return PromptBudget(question, memory, evidence, dependencies)
    }

    fun buildDependencyContext(
        task: AgentTask,
        taskResults: Map<String, String>,
        verifiedChunks: List<String>,
        maxChars: Int = 1600
    ): String {
        require(maxChars in 1..4000)
        val context = buildString {
            task.dependsOn.mapNotNull { taskResults[it] }.forEach { append(it).append("\n") }
            if (verifiedChunks.isNotEmpty()) {
                append("Уже проверенные предыдущие этапы:\n")
                append(verifiedChunks.joinToString("\n\n").take(900))
            }
        }
        return SecurityKernel.boundModelOutput(context, maxChars)
    }

    // 11. Build task context with explicit trust boundaries.
    fun buildRetrievedContext(
        memory: String,
        evidence: String,
        dependencies: String,
        maxChars: Int = 1600,
        externalContext: String = ""
    ): String {
        require(maxChars in 400..12000)
        val dependencyBudget = (maxChars * 0.22).toInt()
        val evidenceBudget = (maxChars * 0.38).toInt()
        val memoryBudget = (maxChars * 0.16).toInt()
        val blocks = listOf(
            SecurityKernel.untrustedBlock(SecurityKernel.TrustSource.DEPENDENCY, dependencies, dependencyBudget),
            if (evidence.isNotBlank()) {
                SecurityKernel.untrustedBlock(SecurityKernel.TrustSource.WEB, evidence, evidenceBudget)
            } else {
                SecurityKernel.untrustedBlock(SecurityKernel.TrustSource.AGENT, externalContext, evidenceBudget)
            },
            SecurityKernel.untrustedBlock(SecurityKernel.TrustSource.MEMORY, memory, memoryBudget)
        ).filter { it.isNotBlank() }
        return PromptBudgetRules.fit(blocks.joinToString("\n\n"), maxChars)
    }

    fun buildTaskContext(question: String, memory: String, evidence: String, dependencies: String, maxChars: Int = 3600): String {
        val budget = allocatePromptBudget(maxChars)
        val safeQuestion = SecurityKernel.validateUserInput(question).take(budget.question)
        val retrieved = buildRetrievedContext(
            memory = memory,
            evidence = evidence,
            dependencies = dependencies,
            maxChars = (maxChars - budget.question).coerceIn(400, 12000)
        )
        return PromptBudgetRules.fit(listOf(safeQuestion, retrieved).filter { it.isNotBlank() }.joinToString("\n\n"), maxChars)
    }

    // 12. Adapt worker output tokens to task complexity within mobile-safe bounds.
    fun workerTokenBudget(task: AgentTask, effort: ReasoningEffort, question: String): Int {
        val complexity = analyzeComplexity(question + "\n" + task.input).score
        val base = when (effort) {
            ReasoningEffort.LOW -> 96
            ReasoningEffort.MEDIUM -> 144
            ReasoningEffort.HIGH -> 192
            ReasoningEffort.MAX -> 240
        }
        return (base + (complexity * 8).coerceAtMost(64)).coerceIn(64, 256)
    }

    // 13. Detect common signs of empty or visibly truncated output.
    fun assessOutputCompleteness(output: String, minimumChars: Int = 24): OutputAssessment {
        require(minimumChars >= 0)
        val reasons = mutableListOf<String>()
        val value = output.trim()
        if (value.length < minimumChars) reasons.add("output_too_short")
        if (value.count { it.code == 96 } % 3 != 0) reasons.add("unclosed_code_fence")
        if (value.count { it == '{' } != value.count { it == '}' } || value.count { it == '(' } != value.count { it == ')' }) reasons.add("unbalanced_delimiters")
        if (Regex("(?i)(\\b(fun|class|object|return|if|when|val|var)\\s*)$").containsMatchIn(value)) reasons.add("dangling_code_declaration")
        if (value.endsWith("=") || value.endsWith("->") || value.endsWith(":")) reasons.add("dangling_operator")
        return OutputAssessment(reasons.isEmpty(), reasons)
    }

    // 14. Merge verified checkpoints without exceeding the context cap.
    fun mergeCheckpoints(checkpoints: List<String>, maxChars: Int): String {
        require(maxChars in 200..24000)
        val content = checkpoints.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
        return if (content.isEmpty()) "" else PromptBudgetRules.fit(content, maxChars)
    }

    // 15. Calculate conservative audit confidence from reviewer verdicts and completeness.
    fun confidenceScore(verdicts: List<String>, outputsComplete: List<Boolean>): Double {
        if (verdicts.isEmpty()) return 0.0
        val verdictScore = verdicts.map { when (it.lowercase()) { "accept" -> 1.0; "uncertain" -> 0.45; else -> 0.0 } }.average()
        val outputScore = if (outputsComplete.isEmpty()) 0.5 else outputsComplete.count { it }.toDouble() / outputsComplete.size
        return (verdictScore * 0.7 + outputScore * 0.3).coerceIn(0.0, 1.0)
    }
}
