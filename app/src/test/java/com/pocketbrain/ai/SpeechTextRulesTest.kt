package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextRulesTest {
    @Test
    fun removesWebSourcesAndUrlsFromSpokenText() {
        val result = SpeechTextRules.prepare(
            "Ответ здесь.\n\nИСТОЧНИКИ ИЗ ВЕБ-ПОИСКА:\nhttps://example.com"
        )
        assertEquals("Ответ здесь.", result)
    }

    @Test
    fun removesMarkdownAndCollapsesWhitespace() {
        assertEquals("Привет мир", SpeechTextRules.prepare("**Привет**\n\nмир"))
    }

    @Test
    fun limitsLongAnswersWithoutExceedingLimit() {
        val result = SpeechTextRules.prepare("слово ".repeat(1000), 120)
        assertTrue(result.length <= 120)
        assertTrue(result.endsWith("..."))
    }

    @Test
    fun emptyTextStaysEmpty() {
        assertEquals("", SpeechTextRules.prepare("  \n "))
    }
}
