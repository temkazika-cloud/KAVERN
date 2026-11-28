package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatContextRulesTest {
    private fun entry(id: Long, question: String, answer: String = "Ответ $id") =
        ChatContextRules.Entry(id, question, answer, id * 1_000L)

    @Test
    fun keepsRecentTurnsAndRecoversAnOlderRelevantTurn() {
        val entries = listOf(
            entry(1, "Что умеет Poco F6?", "У него 8 ГБ оперативной памяти."),
            entry(2, "Какая погода завтра?", "Ожидается дождь."),
            entry(3, "Как открыть настройки?", "Нажми на шестерёнку."),
            entry(4, "Что ещё можно сделать?"),
            entry(5, "Спасибо", "Пожалуйста.")
        )

        val selected = ChatContextRules.select("Poco F6 память", entries, recentLimit = 2, relevantLimit = 1)

        assertEquals(listOf(1L, 4L, 5L), selected.map { it.id })
    }

    @Test
    fun fallsBackToRecentTurnsWhenNothingIsRelevant() {
        val entries = (1L..5L).map { entry(it, "Обычный разговор номер $it") }

        val selected = ChatContextRules.select("космический двигатель", entries, recentLimit = 3)

        assertEquals(listOf(3L, 4L, 5L), selected.map { it.id })
    }

    @Test
    fun doesNotDuplicateARelevantTurnAlreadyInRecentWindow() {
        val entries = listOf(
            entry(1, "Poco F6 память"),
            entry(2, "Другая тема"),
            entry(3, "Ещё одна тема"),
            entry(4, "Последняя тема")
        )

        val selected = ChatContextRules.select("Poco F6 память", entries, recentLimit = 3, relevantLimit = 2)

        assertEquals(listOf(1L, 2L, 3L, 4L), selected.map { it.id })
    }

    @Test
    fun formattedContextStaysWithinItsCharacterBudget() {
        val entries = (1L..8L).map {
            entry(it, "Вопрос $it " + "q".repeat(500), "Ответ $it " + "a".repeat(700))
        }

        val context = ChatContextRules.format(entries, maxChars = 1_200)

        assertTrue(context.length <= 1_200)
        assertTrue(context.contains("Вопрос 8"))
        assertTrue(context.contains("Ответ 8"))
    }
}
