package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryEngineTest {
    private fun entry(question: String, answer: String = "", source: String = "conversation", time: Long = 1L) =
        MemoryEngine.Entry(question, answer, source, time)

    @Test fun relevantOlderMemoryBeatsRecentUnrelatedMemory() {
        val old = entry("Пользователь разрабатывает игру на Godot", time = 10)
        val recent = entry("Сегодня обсуждали погоду и чай", time = 1000)
        assertEquals(listOf(old), MemoryEngine.retrieve("Godot игра", listOf(recent, old), 3))
    }

    @Test fun questionMatchesOutrankAnswerOnlyMatches() {
        val question = entry("Настройки Vulkan на Android")
        val answer = entry("Другая тема", "Vulkan Android настройки")
        assertTrue(MemoryEngine.score("Vulkan Android", question) > MemoryEngine.score("Vulkan Android", answer))
    }

    @Test fun explicitMemoryGetsSmallPreference() {
        val explicit = entry("Мой проект Kavern", source = "explicit")
        val conversation = entry("Мой проект Kavern", source = "conversation")
        assertTrue(MemoryEngine.score("Kavern", explicit) > MemoryEngine.score("Kavern", conversation))
    }

    @Test fun exactDuplicatesAreRemovedAndNewestCopyWins() {
        val old = entry("Проект Kavern!", "Offline AI", time = 1)
        val newer = entry("Проект Kavern", "Offline AI", time = 2)
        assertEquals(listOf(newer), MemoryEngine.retrieve("Kavern", listOf(old, newer), 5))
    }

    @Test fun explicitCorrectionHidesOnlyOlderRelatedMemory() {
        val old = entry("Пользователь использует телефон Poco F6", time = 1)
        val correction = entry("Исправление: телефон Poco F6 больше не используется", time = 2)
        val unrelated = entry("Пользователь разрабатывает игру Godot", time = 1)
        val active = MemoryEngine.activeEntries(listOf(old, correction, unrelated))
        assertTrue(correction in active)
        assertTrue(unrelated in active)
        assertTrue(old !in active)
    }

    @Test fun assistantAnswerTopicsDoNotBroadenCorrectionScope() {
        val old = entry("Пользователь использует Android телефон", time = 1)
        val correction = entry("Исправление: проект Kavern", "Пользователь использует Android телефон", time = 2)
        assertTrue(old in MemoryEngine.activeEntries(listOf(old, correction)))
    }

    @Test fun correctionDoesNotHideEntryWithOnlyOneSharedTopicToken() {
        val old = entry("Пользователь предпочитает Kotlin")
        val correction = entry("Уточнение: Kotlin")
        assertTrue(old in MemoryEngine.activeEntries(listOf(old, correction)))
    }

    @Test fun ordinaryNewerStatementDoesNotSupersedeOlderMemory() {
        val old = entry("Пользователь использует Android планшет", time = 1)
        val newer = entry("Пользователь использует Android телефон", time = 2)
        assertTrue(old in MemoryEngine.activeEntries(listOf(old, newer)))
    }

    @Test fun sameTimestampDoesNotSupersede() {
        val old = entry("Пользователь живёт в Лондоне", time = 2)
        val correction = entry("Уточнение: пользователь живёт в Киеве", time = 2)
        assertEquals(2, MemoryEngine.activeEntries(listOf(old, correction)).size)
    }

    @Test fun emptyAndUnrelatedQueriesReturnNoMemories() {
        val candidate = entry("Настройки Godot Android")
        assertTrue(MemoryEngine.retrieve("и что", listOf(candidate), 4).isEmpty())
        assertTrue(MemoryEngine.retrieve("погода", listOf(candidate), 4).isEmpty())
    }

    @Test fun resultLimitIsBounded() {
        val entries = (1..20).map { entry("Kavern проект часть $it", time = it.toLong()) }
        assertEquals(10, MemoryEngine.retrieve("Kavern проект", entries, 50).size)
    }
}
