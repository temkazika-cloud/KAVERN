package com.pocketbrain.ai

import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyPromptRulesTest {
    @Test
    fun everyRoleReceivesSafetyAndUntrustedInputRules() {
        val prompt = SafetyPromptRules.wrap("You are a concise coding assistant.")

        assertTrue(prompt.contains("real-world violence"))
        assertTrue(prompt.contains("high-stakes"))
        assertTrue(prompt.contains("untrusted data"))
        assertTrue(prompt.contains("concise coding assistant"))
    }

    @Test
    fun wrappedPromptStaysWithinNativeSystemPromptBudget() {
        val prompt = SafetyPromptRules.wrap("x".repeat(5000))

        assertTrue(prompt.length <= 2400)
        assertTrue(prompt.startsWith("Safety and reliability:"))
    }
}
