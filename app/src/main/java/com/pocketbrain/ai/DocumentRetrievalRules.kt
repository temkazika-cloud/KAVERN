package com.pocketbrain.ai

import java.util.Locale

/**
 * Selects relevant passages from the complete in-memory document.
 * Retrieval is lexical and deterministic; it does not claim semantic understanding.
 */
internal object DocumentRetrievalRules {
    private const val CHUNK_CHARS = 1_000
    private const val CHUNK_OVERLAP_CHARS = 160

    private data class Chunk(val index: Int, val start: Int, val text: String)
    private data class ScoredChunk(val chunk: Chunk, val score: Int, val matchedTerms: Int)

    fun retrieve(
        document: String,
        query: String,
        maxChars: Int = 6_000,
        maxPassages: Int = 6
    ): String {
        require(maxChars in 100..12_000)
        require(maxPassages in 1..12)
        if (document.isBlank()) return ""

        val chunks = chunk(document)
        if (chunks.isEmpty()) return ""

        val queryTerms = MemoryQueryRules.tokens(query)
        if (queryTerms.isEmpty()) {
            return "Запрос не указан; показано начало документа.\n" +
                document.take(maxChars)
        }

        val ranked = chunks.map { part ->
            val frequencies = Regex("[\\p{L}\\p{N}]{3,}")
                .findAll(part.text.lowercase(Locale.ROOT))
                .map { it.value }
                .groupingBy { it }
                .eachCount()
            val matched = queryTerms.count { term ->
                equivalentTerms(term).any { (frequencies[it] ?: 0) > 0 }
            }
            val occurrences = queryTerms.sumOf { term ->
                equivalentTerms(term).sumOf { frequencies[it] ?: 0 }
            }.coerceAtMost(40)
            val phraseBonus = if (query.trim().length >= 4 &&
                part.text.contains(query.trim(), ignoreCase = true)
            ) 50 else 0
            ScoredChunk(part, matched * 100 + occurrences + phraseBonus, matched)
        }

        val matches = ranked.filter { it.matchedTerms > 0 }
            .sortedWith(compareByDescending<ScoredChunk> { it.score }.thenBy { it.chunk.start })
            .take(maxPassages)

        val selected = if (matches.isNotEmpty()) {
            matches.sortedBy { it.chunk.start }
        } else {
            ranked.take(minOf(2, maxPassages))
        }

        val heading = if (matches.isNotEmpty()) {
            "Релевантные фрагменты документа (совпадение терминов: ${queryTerms.size}):"
        } else {
            "Прямых совпадений по запросу не найдено; показано начало документа:"
        }
        val output = StringBuilder(heading)
        var remaining = maxChars - heading.length
        for (item in selected) {
            if (remaining <= 0) break
            val label = "\n\n[Фрагмент ${item.chunk.index + 1}; совпало терминов: ${item.matchedTerms}/${queryTerms.size}]\n"
            if (remaining <= label.length) break
            val body = item.chunk.text.take(remaining - label.length)
            output.append(label).append(body)
            remaining -= label.length + body.length
        }
        return output.toString()
    }

    private fun equivalentTerms(term: String): Set<String> {
        val normalized = when (term) {
            "thermal" -> setOf("thermal", "heat")
            "throttling" -> setOf("throttling", "throttle", "throttled", "throttles")
            else -> setOf(term)
        }
        return normalized
    }

    private fun chunk(document: String): List<Chunk> {
        val result = mutableListOf<Chunk>()
        var start = 0
        var index = 0
        while (start < document.length) {
            var end = minOf(start + CHUNK_CHARS, document.length)
            if (end < document.length) {
                val newline = document.lastIndexOf('\n', end)
                val space = document.lastIndexOf(' ', end)
                val boundary = maxOf(newline, space)
                if (boundary > start + CHUNK_CHARS / 2) end = boundary
            }
            if (end <= start) end = minOf(start + CHUNK_CHARS, document.length)
            val text = document.substring(start, end).trim()
            if (text.isNotBlank()) result.add(Chunk(index++, start, text))
            if (end >= document.length) {
                start = end
            } else {
                // Keep a short overlap so multi-word terms near a chunk boundary remain searchable together.
                val overlapStart = maxOf(start + 1, end - CHUNK_OVERLAP_CHARS)
                val overlapBoundary = maxOf(
                    document.lastIndexOf('\n', overlapStart),
                    document.lastIndexOf(' ', overlapStart)
                )
                start = if (overlapBoundary > start) overlapBoundary + 1 else overlapStart
                while (start < document.length && document[start].isWhitespace()) start++
            }
        }
        return result
    }
}
