package com.pocketbrain.ai

import org.junit.Assert.*
import org.junit.Test

class DocumentToolsTest {
    private val sample = "# REPORT\nALPHA\nbeta target\nlast line"

    @Test fun searchesSelectedDocumentCaseInsensitively() {
        val result = DocumentTools.execute("найди в документе: TARGET", "notes.txt", sample)
        assertTrue(result!!.contains("3: beta target"))
        assertTrue(result.contains("notes.txt"))
    }

    @Test fun extractsBoundedLineRanges() {
        assertEquals("2: ALPHA\n3: beta target", DocumentTools.execute("покажи строки документа: 2-3", null, sample))
        assertTrue(DocumentTools.execute("покажи строки документа: 1-200", null, sample)!!.contains("до 100"))
    }

    @Test fun exposesBoundedDocumentExcerptForAgentAnalysis() {
        val large = "x".repeat(8_000)
        val result = DocumentTools.execute("прочитай документ для анализа", "large.txt", large)!!
        assertTrue(result.contains("Передано символов: 6000 из 8000"))
        assertTrue(result.contains("[Документ сокращён"))
        assertTrue(result.length <= 7_000)
    }

    @Test fun analysisCommandRetrievesRelevantPassagesFromTheWholeDocument() {
        val prefix = "General introduction with unrelated material. ".repeat(180)
        val document = prefix + "\n\nTHERMAL THROTTLING: the GPU reduces clock speed when sustained temperature rises.\n\n" +
            "Appendix with unrelated notes. ".repeat(100)

        val result = DocumentTools.execute(
            "прочитай документ для анализа: объясни thermal throttling GPU",
            "manual.txt",
            document
        )!!

        assertTrue(result.contains("Цель анализа:"))
        assertTrue(result.contains("THERMAL THROTTLING"))
        assertTrue(result.contains("Выдержки выбраны поиском по всему документу"))
        assertFalse(result.contains("Передано символов: 6000 из"))
        assertTrue(result.length <= 7_000)
    }

    @Test fun analysisCommandWithoutQueryKeepsBackwardCompatibleBeginningExcerpt() {
        val document = "start " + "x".repeat(8_000)
        val result = DocumentTools.execute("прочитай документ для анализа", "large.txt", document)!!

        assertTrue(result.contains("Передано символов: 6000 из 8006"))
        assertTrue(result.contains("[Документ сокращён"))
    }

    @Test fun listsHeadingsAndDocumentStats() {
        assertTrue(DocumentTools.execute("заголовки документа", null, sample)!!.contains("1: # REPORT"))
        assertTrue(DocumentTools.execute("статистика документа", "notes.txt", sample)!!.contains("Файл: notes.txt"))
    }

    @Test fun formatsOnlyStrictJsonDocuments() {
        val formatted = DocumentTools.execute("форматируй json документа", "data.json", """{"ok":true,"n":2}""")
        assertTrue(formatted!!.contains("\n  \"ok\": true"))
        assertEquals(
            "После JSON найдены лишние данные.",
            DocumentTools.execute("форматируй json документа", "bad.json", """{"ok":true} trailing""")
        )
        assertEquals(
            "Документ не содержит корректный JSON.",
            DocumentTools.execute("форматируй json документа", "malformed.json", """{"ok": }""")
        )
    }

    @Test fun requiresLoadedDocumentAndBoundsItsSize() {
        assertTrue(DocumentTools.execute("найди в документе: x", null, null)!!.contains("Сначала выбери"))
        assertEquals(200_000, DocumentTools.MAX_DOCUMENT_CHARS)
        val oversized = "x".repeat(DocumentTools.MAX_DOCUMENT_CHARS + 1)
        assertTrue(DocumentTools.execute("статистика документа", "large.txt", oversized)!!.contains("превышает лимит"))
    }
}
