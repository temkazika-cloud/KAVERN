package com.pocketbrain.ai

object PromptBudgetRules {
    private const val TRUNCATION_MARKER = "\n\n[Часть старого контекста сокращена]\n\n"

    fun fit(prompt: String, maxChars: Int): String {
        require(maxChars > TRUNCATION_MARKER.length) { "Лимит prompt слишком мал." }
        if (prompt.length <= maxChars) return prompt

        val contentBudget = maxChars - TRUNCATION_MARKER.length
        val tailBudget = minOf(1800, contentBudget / 2)
        val headBudget = contentBudget - tailBudget
        return prompt.take(headBudget) + TRUNCATION_MARKER + prompt.takeLast(tailBudget)
    }
}
