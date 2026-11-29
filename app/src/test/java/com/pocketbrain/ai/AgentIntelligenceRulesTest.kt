package com.pocketbrain.ai

import org.junit.Assert.*
import org.junit.Test

class AgentIntelligenceRulesTest {
    private fun task(id: String, dependencies: List<String> = emptyList()) = AgentTask(id, "reason", "Do " + id, dependencies)

    @Test fun complexityAndTaskCountAreBounded() {
        assertEquals("low", AgentIntelligenceRules.analyzeComplexity("hi").level)
        assertEquals(1, AgentIntelligenceRules.recommendedTaskCount("hi", ReasoningEffort.LOW))
        assertTrue(AgentIntelligenceRules.recommendedTaskCount("Создай большой проект с кодом и тестами", ReasoningEffort.MAX) <= 6)
    }

    @Test fun workerClassificationCorrectsClearIntent() {
        assertEquals("translate", AgentIntelligenceRules.classifyTaskType("Переведи текст", "reason", false))
        assertEquals("code", AgentIntelligenceRules.classifyTaskType("Напиши код на Kotlin", "reason", false))
        assertEquals("logic", AgentIntelligenceRules.classifyTaskType("Докажи гипотезу", "reason", false))
        assertEquals("wikipedia", AgentIntelligenceRules.classifyTaskType("Найди актуальную цену", "reason", true))
    }

    @Test fun taskTextIsCleanedAndFallsBack() {
        assertEquals("safe", AgentIntelligenceRules.normalizeTaskText(" \u0000safe\u0001 ", "fallback", 20))
        assertEquals("fallback", AgentIntelligenceRules.normalizeTaskText(" \u0000 ", "fallback", 20))
    }

    @Test fun taskIdsBecomeUniqueAndDependenciesAreRemapped() {
        val result = AgentIntelligenceRules.normalizeTaskIds(listOf(task("same"), task("same", listOf("same"))))
        assertEquals(2, result.map { it.id }.distinct().size)
        assertEquals(listOf(result.first().id), result.last().dependsOn)
    }

    @Test fun dependencySanitizerDropsForwardAndUnknownEdges() {
        val result = AgentIntelligenceRules.sanitizeDependencies(listOf(task("a", listOf("b", "missing")), task("b", listOf("a"))))
        assertTrue(result.first().dependsOn.isEmpty())
        assertEquals(listOf("a"), result.last().dependsOn)
    }

    @Test fun detectsCyclesAndOrdersValidGraph() {
        assertTrue(AgentIntelligenceRules.detectDependencyCycles(listOf(task("a", listOf("b")), task("b", listOf("a")))))
        val ordered = AgentIntelligenceRules.topologicalOrder(listOf(task("b", listOf("a")), task("a")))
        assertEquals(listOf("a", "b"), ordered.map { it.id })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCycleWhenSorting() {
        AgentIntelligenceRules.topologicalOrder(listOf(task("a", listOf("b")), task("b", listOf("a"))))
    }

    @Test fun readyTasksRespectDependenciesAndParallelLimit() {
        val tasks = listOf(task("a"), task("b"), task("c", listOf("a")))
        assertEquals(listOf("a", "b"), AgentIntelligenceRules.readyTasks(tasks, emptySet(), 2).map { it.id })
        assertEquals(listOf("c"), AgentIntelligenceRules.readyTasks(tasks, setOf("a", "b"), 2).map { it.id })
    }

    @Test fun dependencyContextIncludesPrerequisitesAndVerifiedCheckpoints() {
        val prerequisite = task("next", listOf("first"))
        val context = AgentIntelligenceRules.buildDependencyContext(
            prerequisite,
            mapOf("first" to "result from first task"),
            listOf("verified checkpoint"),
            maxChars = 1600
        )
        assertTrue(context.contains("result from first task"))
        assertTrue(context.contains("verified checkpoint"))
        assertFalse(AgentIntelligenceRules.buildDependencyContext(
            task("independent"), emptyMap(), emptyList()
        ).isNotBlank())
    }

    @Test fun promptBudgetAndContextPreserveTrustMarkers() {
        val budget = AgentIntelligenceRules.allocatePromptBudget(2000)
        assertTrue(budget.question + budget.memory + budget.evidence + budget.dependencies < 2000)
        val context = AgentIntelligenceRules.buildTaskContext("question", "memory", "web", "deps", 2000)
        assertTrue(context.contains("BEGIN_UNTRUSTED_MEMORY"))
        assertTrue(context.contains("BEGIN_UNTRUSTED_WEB"))
    }

    @Test fun workerTokensStayWithinBounds() {
        val value = AgentIntelligenceRules.workerTokenBudget(task("code"), ReasoningEffort.MAX, "Создай код проекта")
        assertTrue(value in 64..256)
    }

    @Test fun outputCompletenessDetectsTruncationSignals() {
        assertTrue(AgentIntelligenceRules.assessOutputCompleteness("A sufficiently complete answer.").complete)
        assertFalse(AgentIntelligenceRules.assessOutputCompleteness("fun main() {", 5).complete)
    }

    @Test fun checkpointMergeHonorsLimit() {
        val result = AgentIntelligenceRules.mergeCheckpoints(listOf("A".repeat(500), "B".repeat(500)), 300)
        assertTrue(result.length <= 300)
    }

    @Test fun confidenceIsConservativeAndBounded() {
        assertEquals(1.0, AgentIntelligenceRules.confidenceScore(listOf("accept"), listOf(true)), 0.0001)
        assertTrue(AgentIntelligenceRules.confidenceScore(listOf("revise"), listOf(false)) < 0.1)
        assertEquals(0.0, AgentIntelligenceRules.confidenceScore(emptyList(), emptyList()), 0.0)
    }
}
