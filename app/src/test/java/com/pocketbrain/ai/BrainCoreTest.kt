package com.pocketbrain.ai

import org.junit.Assert.*
import org.junit.Test

class BrainCoreTest {
    @Test fun arithmeticPrecedenceAndParentheses() {
        assertEquals("14", BrainCore.tryHandle("реши 2 + 3 * 4")?.answer)
        assertEquals("20", BrainCore.tryHandle("(2 + 3) * 4")?.answer)
        assertEquals("512", BrainCore.tryHandle("2^3^2")?.answer)
        assertEquals("-4", BrainCore.tryHandle("-2^2")?.answer)
        assertEquals("3.75", BrainCore.tryHandle("1,5 + 2,25")?.answer)
    }
    @Test fun convertsCommonUnitsLocally() {
        assertEquals("5000 м", BrainCore.tryHandle("переведи 5 км в м")?.answer)
        assertEquals("36 км/ч", BrainCore.tryHandle("10 м/с в км/ч")?.answer)
        assertEquals("1000 Вт", BrainCore.tryHandle("1 кВт в вт")?.answer)
        assertEquals("32 °F", BrainCore.tryHandle("0 C to F")?.answer)
    }
    @Test fun rejectsIncompatibleUnitDimensions() {
        assertTrue(BrainCore.tryHandle("5 км в кг")!!.answer.contains("разные типы"))
    }
    @Test fun rejectsDivisionByZeroAndOrdinaryQuestions() {
        assertTrue(BrainCore.tryHandle("10 / 0")!!.answer.contains("деление на ноль"))
        assertNull(BrainCore.tryHandle("Какая погода сегодня?"))
    }
    @Test fun validatesJson() {
        assertEquals("JSON синтаксически корректен.", BrainCore.tryHandle("проверь JSON: {\"ok\":true}")?.answer)
        assertTrue(BrainCore.tryHandle("проверь JSON: {\"ok\":}")!!.answer.contains("некорректен"))
    }
    @Test fun checksCodeStructureWithoutClaimingCompilation() {
        assertTrue(BrainCore.tryHandle("проверь код:\nfun main() { println(1) }")!!.answer.contains("проверка пройдена"))
        assertTrue(BrainCore.tryHandle("проверь код:\nfun main() {")!!.answer.contains("незакрытая"))
    }
}
