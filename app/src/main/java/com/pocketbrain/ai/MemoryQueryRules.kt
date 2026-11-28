package com.pocketbrain.ai

internal object MemoryQueryRules {
    private val stopWords = setOf("a", "an", "the", "and", "or", "but", "for", "with", "from")

    fun tokens(query: String): List<String> = query.lowercase()
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 3 && it !in stopWords }
        .distinct()
        .take(8)

    fun ftsExpression(tokens: List<String>): String = tokens
        .filter { it.matches(Regex("[\\p{L}\\p{N}_]+")) }
        .joinToString(" OR ") { "\"$it\"" }
}
