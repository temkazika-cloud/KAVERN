package com.pocketbrain.ai

import java.util.Locale

/**
 * Deterministic on-device memory retrieval.
 *
 * Memories are treated as evidence, not instructions. Only explicit, topic-matched
 * corrections can hide older entries; records are never deleted by this engine.
 */
internal object MemoryEngine {
    data class Entry(
        val question: String,
        val answer: String,
        val source: String,
        val createdAt: Long
    ) {
        val text: String get() = "$question $answer"
    }

    private val stopWords = setOf(
        "что", "как", "это", "для", "или", "при", "над", "под", "уже", "теперь",
        "мне", "меня", "мой", "моя", "мое", "мои", "его", "ее", "они", "она",
        "the", "and", "for", "with", "from", "that", "this", "have", "has",
        "що", "як", "це", "для", "або", "при", "над", "під", "мені", "мій",
        "моя", "моє", "вони", "вона", "його", "її"
    )

    private val correctionMarkers = listOf(
        Regex("(?iu)\\b(?:исправление|уточнение|поправка)\\b"),
        Regex("(?iu)\\b(?:я ошибся|я ошиблась|предыдущее неверно|предыдущая информация неверна)\\b"),
        Regex("(?iu)\\b(?:я имел в виду|я имела в виду|правильный вариант|правильный ответ)\\b"),
        Regex("(?iu)\\b(?:correction|to clarify|i was wrong|previously stated incorrectly)\\b"),
        Regex("(?iu)\\b(?:уточнення|виправлення|поправка|я помилився|я помилилася|я мав на увазі|я мала на увазі)\\b")
    )

    private fun tokens(value: String): Set<String> =
        Regex("[\\p{L}\\p{N}]{2,}").findAll(value.lowercase(Locale.ROOT))
            .map { it.value }
            .filterNot { it in stopWords }
            .toSet()

    private fun canonical(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun isCorrection(entry: Entry): Boolean =
        correctionMarkers.any { it.containsMatchIn(entry.question) }

    /**
     * Conservative conflict handling. A correction must be explicit, newer,
     * and share at least two meaningful topic tokens with the older entry.
     */
    fun activeEntries(entries: List<Entry>): List<Entry> {
        val ordered = entries.sortedWith(
            compareByDescending<Entry> { it.createdAt }
                .thenByDescending { canonical(it.question).length }
        )
        val corrections = ordered.filter(::isCorrection)
        val superseded = mutableSetOf<Entry>()

        for (correction in corrections) {
            val correctionTerms = tokens(correction.question)
            if (correctionTerms.size < 2) continue
            for (older in ordered) {
                if (older.createdAt >= correction.createdAt || older == correction) continue
                val olderTerms = tokens(older.question)
                val sharedTopics = correctionTerms.intersect(olderTerms)
                val smallerTopicSet = minOf(correctionTerms.size, olderTerms.size)
                val topicCoverage = if (smallerTopicSet == 0) 0.0
                    else sharedTopics.size.toDouble() / smallerTopicSet.toDouble()
                if (sharedTopics.size >= 2 && topicCoverage >= 0.5) superseded.add(older)
            }
        }
        return ordered.filterNot { it in superseded }
    }

    fun score(query: String, entry: Entry): Int {
        val wanted = tokens(query)
        if (wanted.isEmpty()) return 0
        val question = tokens(entry.question)
        val answer = tokens(entry.answer)
        val matchedQuestion = wanted.count { it in question }
        val matchedAnswer = wanted.count { it in answer }
        val coverage = wanted.count { it in question || it in answer }
        if (coverage == 0) return 0

        val phrase = canonical(query)
        val questionText = canonical(entry.question)
        val phraseBonus = if (phrase.length >= 5 && questionText.contains(phrase)) 8 else 0
        val sourceBonus = if (entry.source.equals("explicit", ignoreCase = true) || entry.source.equals("user_approved", ignoreCase = true)) 3 else 0
        return matchedQuestion * 5 + matchedAnswer + coverage * 2 + phraseBonus + sourceBonus
    }

    fun retrieve(query: String, candidates: List<Entry>, limit: Int): List<Entry> {
        require(limit >= 1)
        if (tokens(query).isEmpty()) return emptyList()

        val unique = linkedMapOf<String, Entry>()
        for (entry in candidates) {
            val key = canonical(entry.question) + "\u0000" + canonical(entry.answer)
            val previous = unique[key]
            if (previous == null || entry.createdAt > previous.createdAt) unique[key] = entry
        }

        val active = activeEntries(unique.values.toList())
        return active.withIndex()
            .map { indexed -> indexed to score(query, indexed.value) }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<IndexedValue<Entry>, Int>> { it.second }
                    .thenByDescending { it.first.value.createdAt }
                    .thenBy { it.first.index }
            )
            .take(limit.coerceIn(1, 10))
            .map { it.first.value }
    }
}
