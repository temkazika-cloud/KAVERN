package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRetrievalRulesTest {
    private fun item(question: String, answer: String = "", time: Long = 0L) =
        MemoryRetrievalRules.Candidate(question, answer, "conversation", time)

    @Test fun relevantOlderMemoryBeatsRecentUnrelatedMemory() {
        val old = item("Пользователь разрабатывает игру на Godot", time = 10)
        val recent = item("Сегодня обсуждали погоду и чай", time = 1000)
        assertEquals(old, MemoryRetrievalRules.rank("Godot игра", listOf(recent, old), 1).single())
    }

    @Test fun questionMatchIsStrongerThanAnswerOnlyMatch() {
        val question = item("Настройки Vulkan на Android")
        val answer = item("Другая тема", "Vulkan Android настройки")
        assertTrue(MemoryRetrievalRules.score("Vulkan Android", question) >
            MemoryRetrievalRules.score("Vulkan Android", answer))
    }

    @Test fun recencyBreaksEqualRelevanceTies() {
        val older = item("Проект Kavern", time = 1)
        val newer = item("Проект Kavern", time = 2)
        assertEquals(newer, MemoryRetrievalRules.rank("Kavern", listOf(older, newer), 2).first())
    }

    @Test fun duplicateMemoriesAreReturnedOnlyOnce() {
        val duplicate = item("Kavern project", "Offline AI")
        assertEquals(1, MemoryRetrievalRules.rank("Kavern", listOf(duplicate, duplicate), 5).size)
    }

    @Test fun emptyOrStopWordOnlyQueryReturnsNothing() {
        assertTrue(MemoryRetrievalRules.rank("и что", listOf(item("Kavern")), 3).isEmpty())
    }
}
