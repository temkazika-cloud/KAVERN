package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryConflictRulesTest {
    private fun entry(question: String, answer: String = "", time: Long) =
        MemoryConflictRules.Entry(question, answer, "conversation", time)

    @Test fun explicitCorrectionSupersedesOlderRelatedFact() {
        val old = entry("Пользователь живёт в Лондоне", time = 1)
        val correction = entry("Уточнение: пользователь живёт в Киеве", time = 2)
        val active = MemoryConflictRules.activeEntries(listOf(old, correction))
        assertEquals(listOf(correction), active)
    }

    @Test fun unrelatedCorrectionDoesNotHideOtherMemory() {
        val old = entry("Пользователь разрабатывает игру Godot", time = 1)
        val correction = entry("Исправление: любимый цвет синий", time = 2)
        assertTrue(MemoryConflictRules.activeEntries(listOf(old, correction)).contains(old))
    }

    @Test fun ordinaryNewerStatementDoesNotAutomaticallySupersede() {
        val old = entry("Пользователь использует Android планшет", time = 1)
        val newer = entry("Пользователь использует Android телефон", time = 2)
        assertTrue(MemoryConflictRules.activeEntries(listOf(old, newer)).contains(old))
    }

    @Test fun correctionDetectionRequiresExplicitMarker() {
        assertTrue(MemoryConflictRules.isExplicitCorrection(entry("Исправление: возраст 18", time = 2)))
        assertFalse(MemoryConflictRules.isExplicitCorrection(entry("Пользователь использует Android", time = 2)))
    }

    @Test fun assistantAnswerCorrectionLanguageDoesNotSupersedeMemory() {
        val ordinaryQuestion = entry("Пользователь использует Android планшет", "Исправление: это неверно", 2)
        assertFalse(MemoryConflictRules.isExplicitCorrection(ordinaryQuestion))
    }

    @Test fun assistantAnswerTopicsDoNotBroadenCorrectionScope() {
        val old = entry("Пользователь использует Android телефон", time = 1)
        val correction = entry("Исправление: проект Kavern", "Пользователь использует Android телефон", 2)
        assertTrue(MemoryConflictRules.activeEntries(listOf(old, correction)).contains(old))
    }

    @Test fun sameTimestampDoesNotSupersede() {
        val a = entry("Пользователь живёт в Лондоне", time = 2)
        val b = entry("Уточнение: пользователь живёт в Киеве", time = 2)
        assertEquals(2, MemoryConflictRules.activeEntries(listOf(a, b)).size)
    }
}
