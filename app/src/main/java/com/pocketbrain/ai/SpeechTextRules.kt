package com.pocketbrain.ai

object SpeechTextRules {
    fun prepare(text: String, maxChars: Int = 3500): String {
        val limit = maxChars.coerceAtLeast(4)
        val cleaned = text
            .substringBefore("\n\nИСТОЧНИКИ ИЗ ВЕБ-ПОИСКА:")
            .substringBefore("\n\nОНЛАЙН-АГЕНТЫ С ОШИБКОЙ:")
            .replace(Regex("https?://\\S+"), "ссылка")
            .replace(Regex("[*_#]"), "")
            .replace("`", "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.length <= limit) return cleaned
        val shortened = cleaned.take(limit - 3)
        val wordBoundary = shortened.substringBeforeLast(' ').ifBlank { shortened }
        return wordBoundary.trimEnd() + "..."
    }
}
