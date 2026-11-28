package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryCandidateExtractorTest {

    @Test fun parserDeduplicatesAndCapsCandidates() {
        val parsed = MemoryCandidateExtractor.parse(
            """[
                {"fact":"Пользователь разрабатывает проект Kavern","category":"project","confidence":0.95},
                {"fact":"Пользователь разрабатывает проект Kavern","category":"project","confidence":0.99},
                {"fact":"Пользователь предпочитает тёмную тему","category":"preference","confidence":0.90},
                {"fact":"Пользователь использует Kotlin","category":"workflow","confidence":0.88},
                {"fact":"Пользователь работает с API key","category":"workflow","confidence":0.99}
            ]"""
        )
        assertEquals(3, parsed.size)
        assertEquals(3, parsed.map { it.fact.lowercase() }.distinct().size)
        assertFalse(parsed.any { it.fact.contains("API key", ignoreCase = true) })
    }

    @Test fun parserRejectsMalformedJson() {
        assertTrue(MemoryCandidateExtractor.parse("[not valid json]").isEmpty())
    }

    @Test fun acceptsExplicitProjectFact() {
        assertTrue(
            MemoryCandidateExtractor.isSafeCandidate(
                "Пользователь разрабатывает проект Kavern на Kotlin",
                "project",
                0.94
            )
        )
    }

    @Test fun rejectsLowConfidenceFacts() {
        assertFalse(
            MemoryCandidateExtractor.isSafeCandidate(
                "Пользователь предпочитает тёмную тему интерфейса",
                "preference",
                0.55
            )
        )
    }

    @Test fun rejectsCredentialsAndSecrets() {
        assertFalse(
            MemoryCandidateExtractor.isSafeCandidate(
                "Пользователь использует API key для подключения сервиса",
                "workflow",
                0.99
            )
        )
    }

    @Test fun rejectsSensitiveHealthDetails() {
        assertFalse(
            MemoryCandidateExtractor.isSafeCandidate(
                "Пользователь имеет хроническое заболевание сердца",
                "profile",
                0.99
            )
        )
    }

    @Test fun rejectsUnknownCategories() {
        assertFalse(
            MemoryCandidateExtractor.isSafeCandidate(
                "Пользователь предпочитает тёмную тему интерфейса",
                "medical",
                0.99
            )
        )
    }

    @Test fun rejectsShortAndUnboundedFacts() {
        assertFalse(MemoryCandidateExtractor.isSafeCandidate("Kavern", "project", 0.99))
        assertFalse(
            MemoryCandidateExtractor.isSafeCandidate(
                "x".repeat(241),
                "project",
                0.99
            )
        )
    }

    @Test fun skipsMessagesWithoutPersonalContextSignal() {
        assertFalse(MemoryCandidateExtractor.shouldAnalyze("Сколько будет 25 умножить на 4?"))
    }

    @Test fun skipsMessagesContainingSensitiveDetails() {
        assertFalse(MemoryCandidateExtractor.shouldAnalyze("У меня пароль от сервиса такой-то секретный"))
    }

    @Test fun skipsMessagesWithSensitiveHealthDetails() {
        assertFalse(MemoryCandidateExtractor.shouldAnalyze("У меня астма, и я использую ингалятор каждый день"))
        assertFalse(MemoryCandidateExtractor.shouldAnalyze("У меня аллергия на определённые лекарства"))
    }

    @Test fun rejectsPreciseLocationAndContactDetails() {
        assertFalse(
            MemoryCandidateExtractor.isSafeCandidate(
                "Пользователь живёт по адресу улица Лесная 12",
                "profile",
                0.99
            )
        )
        assertFalse(
            MemoryCandidateExtractor.isSafeCandidate(
                "Телефон пользователя +380 991234567",
                "profile",
                0.99
            )
        )
    }

    @Test fun acceptsDurablePersonalProjectContextForAnalysis() {
        assertTrue(MemoryCandidateExtractor.shouldAnalyze("Я разрабатываю свой проект Kavern на Kotlin уже несколько месяцев"))
    }
}
