package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatSessionRulesTest {
    @Test
    fun usesOnlyTheFirstLineAsTitle() {
        assertEquals("Проверь этот код", ChatSessionRules.titleFrom("Проверь этот код\nИ ещё одну вещь"))
    }

    @Test
    fun normalizesWhitespace() {
        assertEquals("Проверь этот код", ChatSessionRules.titleFrom("  Проверь   этот   код  "))
    }

    @Test
    fun blankQuestionUsesDefaultTitle() {
        assertEquals("Новый чат", ChatSessionRules.titleFrom(" \n "))
    }

    @Test
    fun longTitleIsBoundedAndEndsWithEllipsis() {
        val title = ChatSessionRules.titleFrom("A".repeat(100), 20)
        assertEquals(20, title.length)
        assertEquals("…", title.takeLast(1))
    }
}
