package com.pocketbrain.ai

import java.util.Locale

/** Conservative conflict handling: only explicit correction language can supersede older memory. */
internal object MemoryConflictRules {
    data class Entry(
        val question: String,
        val answer: String,
        val source: String,
        val createdAt: Long
    ) {
        val text: String get() = "$question $answer"
    }

    private val correctionMarkers = listOf(
        Regex("(?iu)\\b(?:исправление|уточнение|поправка)\\b"),
        Regex("(?iu)\\b(?:я ошибся|я ошиблась|это неверно|это неправильно|не так)\\b"),
        Regex("(?iu)\\b(?:на самом деле|правильн(?:о|ый|ая)[: ]|в действительности)\\b"),
        Regex("(?iu)\\b(?:actually|correction|i was wrong|that's incorrect|to clarify)\\b")
    )

    private val stopWords = setOf(
        "что", "как", "это", "для", "или", "при", "над", "под", "уже", "теперь",
        "не", "нет", "да", "the", "and", "for", "with", "from", "that", "this"
    )

    private fun tokens(text: String): Set<String> =
        Regex("[\\p{L}\\p{N}]{2,}").findAll(text.lowercase(Locale.ROOT))
            .map { it.value }.filterNot { it in stopWords }.toSet()

    fun isExplicitCorrection(entry: Entry): Boolean =
        correctionMarkers.any { it.containsMatchIn(entry.question) }

    /** Returns only active entries; it never edits or deletes stored memory. */
    fun activeEntries(entries: List<Entry>): List<Entry> {
        val ordered = entries.sortedByDescending { it.createdAt }
        val corrections = ordered.filter(::isExplicitCorrection)
        val superseded = mutableSetOf<Entry>()

        for (correction in corrections) {
            val correctionTerms = tokens(correction.question)
            if (correctionTerms.isEmpty()) continue
            for (older in ordered) {
                if (older.createdAt >= correction.createdAt || older == correction) continue
                val shared = correctionTerms.intersect(tokens(older.question))
                // Require at least two shared topic terms, or one distinctive long term.
                val strongTopicMatch = shared.size >= 2 || shared.any { it.length >= 8 }
                if (strongTopicMatch) superseded.add(older)
            }
        }
        return ordered.filterNot { it in superseded }
    }
}
