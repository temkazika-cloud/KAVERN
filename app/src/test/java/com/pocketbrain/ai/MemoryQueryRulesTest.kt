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
    fun ignoresShortTokensAndCapsQuerySize() {
        assertEquals(listOf("android", "memory"), MemoryQueryRules.tokens("a an the Android memory"))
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
}
