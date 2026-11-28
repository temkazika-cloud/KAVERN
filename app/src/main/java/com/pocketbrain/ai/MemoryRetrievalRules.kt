package com.pocketbrain.ai

import java.util.Locale

/**
 * Ranks memory candidates by query relevance before recency.
 * A recent but unrelated memory must not outrank an older, directly relevant one.
 */
internal object MemoryRetrievalRules {
    data class Candidate(
        val question: String,
        val answer: String,
        val source: String,
        val createdAt: Long
    )

    private val stopWords = setOf(
        "что", "как", "это", "для", "или", "при", "над", "под",
        "the", "and", "for", "with", "from", "that", "this"
    )

    private fun tokens(text: String): Set<String> =
        Regex("[\\p{L}\\p{N}]{3,}").findAll(text.lowercase(Locale.ROOT))
            .map { it.value }.filterNot { it in stopWords }.toSet()

    fun score(query: String, candidate: Candidate): Int {
        val wanted = tokens(query)
        if (wanted.isEmpty()) return 0

        val question = tokens(candidate.question)
        val answer = tokens(candidate.answer)
        val overlap = wanted.sumOf { term ->
            (if (term in question) 4 else 0) + (if (term in answer) 1 else 0)
        }
        val coverage = wanted.count { it in question || it in answer }
        val phraseBonus = if (query.trim().length >= 5 &&
            candidate.question.contains(query.trim(), ignoreCase = true)) 6 else 0
        return overlap + coverage * 2 + phraseBonus
    }

    fun rank(query: String, candidates: List<Candidate>, limit: Int): List<Candidate> {
        require(limit >= 1)
        if (tokens(query).isEmpty()) return emptyList()

        val unique = linkedMapOf<String, Candidate>()
        candidates.forEach { candidate ->
            val key = (candidate.question.trim() + "\u0000" + candidate.answer.trim())
                .lowercase(Locale.ROOT)
            val existing = unique[key]
            if (existing == null || candidate.createdAt > existing.createdAt) {
                unique[key] = candidate
            }
        }

        return unique.values.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Candidate>> { score(query, it.value) }
                    .thenByDescending { it.value.createdAt }
                    .thenBy { it.index }
            )
            .take(limit)
            .map { it.value }
    }
}
