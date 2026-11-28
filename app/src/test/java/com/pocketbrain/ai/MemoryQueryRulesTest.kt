package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryQueryRulesTest {
    @Test
    fun extractsDistinctSearchableWordsInRussianAndEnglish() {
        assertEquals(listOf("poco", "телефон", "камера"), MemoryQueryRules.tokens("POCO, телефон! камера POCO"))
    }

    @Test
    fun ignoresCommonRussianAndUkrainianWords() {
        assertEquals(listOf("память", "телефон"), MemoryQueryRules.tokens("что мне нужно для памяти телефона"))
        assertEquals(listOf("память", "телефон"), MemoryQueryRules.tokens("що мені потрібно для пам'яті телефона"))
    }

    @Test
    fun ignoresShortTokensAndCapsQuerySize() {
        assertEquals(listOf("ai", "android", "memory"), MemoryQueryRules.tokens("AI a an the Android memory"))
        assertEquals(8, MemoryQueryRules.tokens("alpha bravo charlie delta echo foxtrot golf hotel india").size)
    }

    @Test
    fun buildsQuotedFtsExpression() {
        assertEquals("\"poco\" OR \"телефон\"", MemoryQueryRules.ftsExpression(listOf("poco", "телефон")))
    }

    @Test
    fun stripsUnsafeFtsCharacters() {
        assertTrue(MemoryQueryRules.ftsExpression(listOf("poco*", "телефон")).contains("\"телефон\""))
    }

    @Test
    fun ranksExactPhraseAndQuestionMatchesAboveLooseAnswerMatches() {
        val entries = listOf(
            MemoryQueryRules.Entry("У меня Poco F6", "Телефон быстрый", "conversation", 100),
            MemoryQueryRules.Entry("Камера телефона", "Poco F6 использую каждый день", "conversation", 300),
            MemoryQueryRules.Entry("Poco F6", "Мой основной телефон", "explicit", 50)
        )
        val ranked = MemoryQueryRules.rank("Poco F6", entries, 3)
        assertEquals("Poco F6", ranked.first().question)
        assertEquals("У меня Poco F6", ranked[1].question)
    }

    @Test
    fun returnsNoResultsWhenNothingMatches() {
        val entries = listOf(MemoryQueryRules.Entry("Про погоду", "Сегодня дождь", "conversation", 10))
        assertTrue(MemoryQueryRules.rank("космический корабль", entries, 5).isEmpty())
    }
}
