package com.pocketbrain.ai

import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyPromptRulesTest {
    @Test
    fun sensitiveTopicsAreNotBlanketReasonsToRefuse() {
        val prompt = SafetyPromptRules.wrap("You are a concise coding assistant.")

        assertTrue(prompt.contains("Do not refuse merely because a request mentions"))
        assertTrue(prompt.contains("educational, historical, scientific, fictional"))
        assertTrue(prompt.contains("help with the safe parts"))
        assertTrue(prompt.contains("ask one concise clarifying question"))
        assertTrue(prompt.contains("concise coding assistant"))
    }

    @Test
    fun wrappedPromptStaysWithinNativeSystemPromptBudget() {
        val prompt = SafetyPromptRules.wrap("x".repeat(5000))

        assertTrue(prompt.length <= 2400)
        assertTrue(prompt.startsWith("Reliability and response scope:"))
    }
}
