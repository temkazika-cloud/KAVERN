package com.pocketbrain.ai

enum class ReasoningEffort(
    val storageValue: String,
    val label: String,
    val description: String,
    val outputTokenBudget: Int,
    val nativeThinkingMode: Int,
    val maxTasks: Int,
    val systemInstruction: String
) {
    LOW(
        "low", "Low", "быстрый ответ без многоэтапного плана", 32, 0, 1,
        "Работай в быстром режиме. Дай прямой ответ. Не добавляй лишние этапы и не показывай внутренние рассуждения."
    ),
    MEDIUM(
        "medium", "Medium", "план и проверка сложных задач", 96, 1, 2,
        "Тщательно проверь смысл запроса и точность. Для сложной задачи выполняй этапы последовательно и проверяй результат."
    ),
    HIGH(
        "high", "High", "несколько этапов с промежуточной проверкой", 160, 1, 4,
        "Разбей сложную задачу на небольшие последовательные этапы. После каждой пары этапов проверь результат, исправь конкретные ошибки и продолжай."
    ),
    MAX(
        "max", "Max", "максимальный план, проверки и итоговый аудит", 256, 1, 6,
        "Используй максимальный доступный вычислительный бюджет. Разбей работу на этапы, выполняй не более двух пунктов за раз, проверяй каждый пакет, исправляй ошибки и в конце проверь весь результат целиком. Не заявляй о запуске тестов без фактического запуска."
    );

    companion object {
        fun fromStorage(value: String?): ReasoningEffort =
            values().firstOrNull { it.storageValue == value } ?: MEDIUM

        fun shouldUseStructuredReasoning(effort: ReasoningEffort, question: String): Boolean {
            if (effort == LOW) return false
            val value = question.lowercase()
            var score = 0
            if (Regex("\\b(создай|напиши|разработай|исправь|отладь|проверь|оптимизируй|реализуй|спроектируй|сравни|докажи|рассчитай|проанализируй|построй)\\b")
                    .containsMatchIn(value)) score += 1
            if (Regex("\\b(код|скрипт|программ|проект|игр|архитектур|алгоритм|база данных|система|модуль|code|script|software)\\b")
                    .containsMatchIn(value)) score += 2
            if (question.length >= 280) score += 1
            if (Regex("[\\n;•]|,").findAll(question).count() >= 4) score += 1
            if (Regex("\\b(пошагово|по пунктам|полностью|все функции|проверь весь|тесты|несколько этапов|с нуля)\\b")
                    .containsMatchIn(value)) score += 1

            val threshold = when (effort) {
                LOW -> Int.MAX_VALUE
                MEDIUM -> 3
                HIGH -> 2
                MAX -> 1
            }
            return score >= threshold
        }
    }
}
