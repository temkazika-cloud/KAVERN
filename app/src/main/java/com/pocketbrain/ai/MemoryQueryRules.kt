package com.pocketbrain.ai

import java.util.Locale

/** Deterministic lexical retrieval for the on-device long-term memory. */
internal object MemoryQueryRules {
    private val stopWords = setOf(
        "a", "an", "the", "and", "or", "but", "for", "with", "from",
        "это", "как", "что", "чем", "где", "когда", "почему", "зачем", "кто",
        "мне", "меня", "мой", "моя", "мои", "моё", "твой", "твоя", "его", "ее", "её",
        "для", "при", "над", "под", "или", "если", "так", "там", "тут", "вот",
        "та", "той", "цей", "що", "як", "де", "коли", "чому", "мені", "мій", "моя",
        "мої", "для", "при", "над", "під", "або", "але", "так", "там", "тут",
        "нужно", "нужен", "нужна", "потрібно", "потрібен", "потрібна"
    )

    data class Entry(
        val question: String,
        val answer: String,
        val source: String,
        val createdAt: Long
    )

    fun tokens(query: String): List<String> = query.lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 2 && it !in stopWords }
        .distinct()
        .take(8)

    fun ftsExpression(tokens: List<String>): String = tokens
        .filter { it.matches(Regex("[\\p{L}\\p{N}_]+")) }
        .joinToString(" OR ") { "\"$it\"" }

    /** Ranks by phrase match, query-term coverage and question-field matches, then recency. */
    fun rank(query: String, entries: List<Entry>, limit: Int): List<Entry> {
        val queryTokens = tokens(query)
        if (queryTokens.isEmpty()) return emptyList()
        val normalizedQuery = normalize(query)
        return entries.mapNotNull { entry ->
            val question = normalize(entry.question)
            val answer = normalize(entry.answer)
            val questionWords = question.split(' ').filter { it.isNotBlank() }.toSet()
            val answerWords = answer.split(' ').filter { it.isNotBlank() }.toSet()
            val questionHits = queryTokens.count { it in questionWords }
            val answerHits = queryTokens.count { it in answerWords }
            val matched = (questionHits + answerHits).coerceAtMost(queryTokens.size)
            if (matched == 0) return@mapNotNull null
            val exactQuestionBonus = if (question == normalizedQuery) 150 else 0
            val phraseBonus = if (normalizedQuery.length >= 3 &&
                (" $question ".contains(" $normalizedQuery ") || " $answer ".contains(" $normalizedQuery "))) 100 else 0
            val score = exactQuestionBonus + phraseBonus + questionHits * 8 + answerHits * 2 +
                (matched * 20 / queryTokens.size)
            score to entry
        }.sortedWith(
            compareByDescending<Pair<Int, Entry>> { it.first }
                .thenByDescending { it.second.createdAt }
        ).take(limit.coerceIn(1, 50)).map { it.second }
    }

    internal fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
}
