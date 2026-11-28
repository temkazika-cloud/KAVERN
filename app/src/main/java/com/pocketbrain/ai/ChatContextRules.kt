package com.pocketbrain.ai

/**
 * Selects recent turns plus older turns that are lexically relevant to the current question.
 * This keeps useful details from earlier in the active chat without replaying the full transcript.
 */
internal object ChatContextRules {
    data class Entry(
        val id: Long,
        val question: String,
        val answer: String,
        val createdAt: Long
    )

    fun select(
        query: String,
        entries: List<Entry>,
        recentLimit: Int = 4,
        relevantLimit: Int = 2
    ): List<Entry> {
        if (entries.isEmpty()) return emptyList()
        val recentCount = recentLimit.coerceIn(1, 8)
        val relevantCount = relevantLimit.coerceIn(0, 4)
        val recent = entries.takeLast(recentCount)
        if (relevantCount == 0) return recent

        val queryTokens = MemoryQueryRules.tokens(query).toSet()
        if (queryTokens.isEmpty()) return recent

        val older = entries.dropLast(recent.size)
        val relevant = older.mapNotNull { entry ->
            val questionTokens = MemoryQueryRules.tokens(entry.question).toSet()
            val answerTokens = MemoryQueryRules.tokens(entry.answer).toSet()
            val questionHits = queryTokens.count { it in questionTokens }
            val answerHits = queryTokens.count { it in answerTokens }
            val matched = (questionHits + answerHits).coerceAtMost(queryTokens.size)
            if (matched == 0) return@mapNotNull null

            val phrase = MemoryQueryRules.normalize(query)
            val normalizedQuestion = MemoryQueryRules.normalize(entry.question)
            val phraseBonus = if (phrase.length >= 3 && normalizedQuestion.contains(phrase)) 24 else 0
            val coverageBonus = matched * 12 / queryTokens.size
            val score = questionHits * 8 + answerHits * 2 + coverageBonus + phraseBonus
            score to entry
        }.sortedWith(
            compareByDescending<Pair<Int, Entry>> { it.first }
                .thenByDescending { it.second.id }
        ).take(relevantCount).map { it.second }

        return (relevant + recent)
            .distinctBy { it.id }
            .sortedBy { it.id }
    }

    fun format(entries: List<Entry>, maxChars: Int = 3_400): String {
        val limit = maxChars.coerceIn(256, 3_500)
        val chunks = entries.map { entry ->
            "User: ${entry.question.take(240)}\nAssistant: ${entry.answer.take(300)}"
        }
        val selected = mutableListOf<String>()
        var used = 0
        for (chunk in chunks.asReversed()) {
            val separator = if (selected.isEmpty()) 0 else 1
            if (used + separator + chunk.length > limit) continue
            selected.add(chunk)
            used += separator + chunk.length
        }
        return selected.asReversed().joinToString("\n")
    }
}
