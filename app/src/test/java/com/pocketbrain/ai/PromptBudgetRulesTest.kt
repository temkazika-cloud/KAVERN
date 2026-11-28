package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBudgetRulesTest {
    @Test
    fun shortPromptIsNotChanged() {
        val prompt = "Current user message: hello"
        assertEquals(prompt, PromptBudgetRules.fit(prompt, 3600))
    }

    @Test
    fun longPromptKeepsBothContextStartAndCurrentQuestionAtEnd() {
        val question = "CURRENT QUESTION MUST SURVIVE"
        val prompt = "IMPORTANT EARLY CONTEXT " + "x".repeat(5000) + question
        val fitted = PromptBudgetRules.fit(prompt, 3600)

        assertTrue(fitted.length <= 3600)
        assertTrue(fitted.startsWith("IMPORTANT EARLY CONTEXT"))
        assertTrue(fitted.endsWith(question))
        assertTrue(fitted.contains("Часть старого контекста сокращена"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsImpossibleCharacterBudget() {
        PromptBudgetRules.fit("hello", 4)
    }
}
