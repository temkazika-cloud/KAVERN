package com.pocketbrain.ai

import org.junit.Assert.*
import org.junit.Test

class ToolRouterTest {
    @Test fun routesArithmeticToCalculator() {
        assertEquals(ToolRouter.Tool.CALCULATOR, ToolRouter.select("посчитай 17 * 23"))
        assertEquals("391", ToolRouter.execute("посчитай 17 * 23")?.output)
    }

    @Test fun routesConversionJsonAndCodeValidation() {
        assertEquals(ToolRouter.Tool.UNIT_CONVERTER, ToolRouter.select("5 км в м"))
        assertEquals("5000 м", ToolRouter.execute("5 км в м")?.output)
        assertEquals(ToolRouter.Tool.JSON_VALIDATOR, ToolRouter.select("проверь JSON: {\"ok\":true}"))
        assertEquals(ToolRouter.Tool.CODE_STRUCTURE, ToolRouter.select("проверь код:\nfun main() { println(1) }"))
    }

    @Test fun parsesOnlyAllowlistedModelToolChoices() {
        assertEquals(ToolRouter.Tool.JSON_VALIDATOR, ToolRouter.parseModelChoice("{\"tool\":\"JSON_VALIDATOR\"}"))
        assertEquals(ToolRouter.Tool.NONE, ToolRouter.parseModelChoice("{\"tool\":\"SHELL\"}"))
        assertEquals(ToolRouter.Tool.NONE, ToolRouter.parseModelChoice("not json"))
    }

    @Test fun modelSelectedToolsMustPassLocalValidation() {
        val json = ToolRouter.execute("{\"ready\":true}", ToolRouter.Tool.JSON_VALIDATOR)
        assertEquals(ToolRouter.Tool.JSON_VALIDATOR, json?.tool)
        assertTrue(json!!.output.contains("корректен"))
        assertNull(ToolRouter.execute("обычный текст", ToolRouter.Tool.CALCULATOR))
        assertNull(ToolRouter.execute("5 км в м", ToolRouter.Tool.JSON_VALIDATOR))
    }

    @Test fun routesLocalTextUtilities() {
        assertEquals(ToolRouter.Tool.TEXT_UTILS, ToolRouter.select("sha256: abc"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ToolRouter.execute("sha256: abc")?.output)
        assertEquals("aGVsbG8=", ToolRouter.execute("base64 encode: hello")?.output)
        assertEquals("hello", ToolRouter.execute("base64 decode: aGVsbG8=")?.output)
        assertTrue(ToolRouter.execute("статистика текста: один два")!!.output.contains("слов: 2"))
        assertNull(ToolRouter.execute("sha256: abc", ToolRouter.Tool.CALCULATOR))
        assertEquals(ToolRouter.Tool.TEXT_UTILS, ToolRouter.parseModelChoice("{\"tool\":\"TEXT_UTILS\"}"))
    }

    @Test fun rejectsInvalidBase64AndBoundsTextToolOutput() {
        assertTrue(ToolRouter.execute("base64 decode: !!!")!!.output.contains("Некорректные"))
        assertTrue(ToolRouter.execute("base64 encode: " + "a".repeat(3000))!!.output.length <= 2000)
    }

    @Test fun routesDocumentCommandsOnlyToDocumentTool() {
        val text = "# Notes\nAlpha\nBeta target"
        assertEquals(ToolRouter.Tool.FILE_DOCUMENT, ToolRouter.select("найди в документе: beta"))
        val result = ToolRouter.execute("найди в документе: beta", documentName = "notes.txt", documentText = text)
        assertEquals(ToolRouter.Tool.FILE_DOCUMENT, result?.tool)
        assertTrue(result!!.output.contains("3: Beta target"))
        assertNull(ToolRouter.execute("найди в документе: beta", ToolRouter.Tool.TEXT_UTILS, "notes.txt", text))
        assertTrue(ToolRouter.execute("найди в документе: beta")!!.output.contains("Сначала выбери"))
    }

    @Test fun leavesOrdinaryQuestionsForModel() {
        assertNull(ToolRouter.execute("Почему небо голубое?"))
        assertEquals(ToolRouter.Tool.NONE, ToolRouter.select("обычный разговор"))
    }

    @Test fun validatorReportsMalformedInputsWithoutExecutingThem() {
        val json = ToolRouter.execute("проверь JSON: {broken")
        assertEquals(ToolRouter.Tool.JSON_VALIDATOR, json?.tool)
        assertTrue(json!!.output.contains("некорректен"))
        val code = ToolRouter.execute("проверь код: fun main() {")
        assertEquals(ToolRouter.Tool.CODE_STRUCTURE, code?.tool)
        assertTrue(code!!.output.contains("незакрыт"))
    }

    @Test fun rejectsOversizedInput() {
        assertNull(ToolRouter.execute("x".repeat(SecurityKernel.MAX_USER_INPUT_CHARS + 1)))
        assertEquals(ToolRouter.Tool.NONE, ToolRouter.select("x".repeat(SecurityKernel.MAX_USER_INPUT_CHARS + 1)))
    }

    @Test fun toolOutputIsBounded() {
        assertTrue(ToolRouter.execute("проверь JSON: {\"ok\":true}")!!.output.length <= 2000)
    }
}
