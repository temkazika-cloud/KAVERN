package com.pocketbrain.ai

/** Stable, readable titles for saved chat sessions. */
internal object ChatSessionRules {
    fun titleFrom(question: String, maxLength: Int = 60): String {
        val limit = maxLength.coerceIn(8, 80)
        val firstLine = question.lineSequence().firstOrNull().orEmpty()
            .replace(Regex("\\s+"), " ")
            .trim()
        if (firstLine.isBlank()) return "Новый чат"
        if (firstLine.length <= limit) return firstLine
        return firstLine.take(limit - 1).trimEnd() + "…"
    }
}
