package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodingTimeBudgetTest {
    @Test fun parsesMinutesHoursAndDays() {
        assertEquals(15L * 60_000L, CodingTimeBudget.parse("15", CodingTimeBudget.Unit.MINUTES)?.durationMillis)
        assertEquals(3L * 3_600_000L, CodingTimeBudget.parse("3", CodingTimeBudget.Unit.HOURS)?.durationMillis)
        assertEquals(2L * 86_400_000L, CodingTimeBudget.parse("2", CodingTimeBudget.Unit.DAYS)?.durationMillis)
    }

    @Test fun rejectsInvalidAndOutOfRangeBudgets() {
        assertNull(CodingTimeBudget.parse("0", CodingTimeBudget.Unit.MINUTES))
        assertNull(CodingTimeBudget.parse("abc", CodingTimeBudget.Unit.HOURS))
        assertNull(CodingTimeBudget.parse("8", CodingTimeBudget.Unit.DAYS))
        assertNull(CodingTimeBudget.parse("-1", CodingTimeBudget.Unit.MINUTES))
    }

    @Test fun restoresStoredBudgetInLargestExactUnit() {
        assertEquals(CodingTimeBudget.Selection(2, CodingTimeBudget.Unit.DAYS), CodingTimeBudget.fromMillis(2L * 86_400_000L))
        assertEquals(CodingTimeBudget.Selection(3, CodingTimeBudget.Unit.HOURS), CodingTimeBudget.fromMillis(3L * 3_600_000L))
        assertEquals(CodingTimeBudget.Selection(45, CodingTimeBudget.Unit.MINUTES), CodingTimeBudget.fromMillis(45L * 60_000L))
    }

    @Test fun detectsProgrammingRequestsButNotOrdinaryQuestions() {
        assertTrue(CodingTimeBudget.isCodeTask("Напиши скрипт для Godot"))
        assertTrue(CodingTimeBudget.isCodeTask("Debug this Kotlin function"))
        assertTrue(CodingTimeBudget.isCodeTask("Добавь функцию в приложение"))
        assertTrue(CodingTimeBudget.isCodeTask("Исправь баг в Godot"))
        assertFalse(CodingTimeBudget.isCodeTask("Какая погода завтра?"))
    }
}
