package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReasoningEffortTest {
    @Test
    fun effortLevelsHaveClaudeStyleNamesAndIncreasingBudgets() {
        assertEquals(listOf("Low", "Medium", "High", "Max"), ReasoningEffort.values().map { it.label })
        assertEquals(listOf(32, 96, 160, 256), ReasoningEffort.values().map { it.outputTokenBudget })
    }

    @Test
    fun taskBudgetsScaleWithEffort() {
        assertEquals(listOf(1, 2, 4, 6), ReasoningEffort.values().map { it.maxTasks })
    }

    @Test
    fun lowNeverStartsMultiStageReasoning() {
        assertFalse(ReasoningEffort.shouldUseStructuredReasoning(ReasoningEffort.LOW, "Создай сложный проект с кодом"))
    }

    @Test
    fun mediumUsesMultiStageOnlyForComplexTasks() {
        assertFalse(ReasoningEffort.shouldUseStructuredReasoning(ReasoningEffort.MEDIUM, "Что такое фотосинтез?"))
        assertTrue(ReasoningEffort.shouldUseStructuredReasoning(ReasoningEffort.MEDIUM, "Создай игру и напиши весь код"))
    }

    @Test
    fun highAndMaxUseLowerComplexityThresholds() {
        assertTrue(ReasoningEffort.shouldUseStructuredReasoning(ReasoningEffort.HIGH, "Напиши код для калькулятора"))
        assertTrue(ReasoningEffort.shouldUseStructuredReasoning(ReasoningEffort.MAX, "Проверь это утверждение"))
    }

    @Test
    fun unknownStoredEffortFallsBackToMedium() {
        assertEquals(ReasoningEffort.MEDIUM, ReasoningEffort.fromStorage(null))
        assertEquals(ReasoningEffort.MEDIUM, ReasoningEffort.fromStorage("unknown"))
        assertEquals(ReasoningEffort.HIGH, ReasoningEffort.fromStorage("high"))
    }
}
