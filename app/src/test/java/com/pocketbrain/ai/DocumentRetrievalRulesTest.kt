package com.pocketbrain.ai

import org.junit.Assert.*
import org.junit.Test

class DocumentRetrievalRulesTest {
    @Test fun findsRelevantPassageNearEndOfLargeDocument() {
        val document = "General introduction. ".repeat(180) +
            "\n\nThe battery thermal throttling section explains that sustained GPU workloads increase heat and reduce performance.\n\n" +
            "Unrelated appendix. ".repeat(120)

        val result = DocumentRetrievalRules.retrieve(document, "battery thermal throttling")

        assertTrue(result.contains("battery thermal throttling"))
        assertTrue(result.contains("Релевантные фрагменты"))
        assertFalse(result.contains("Запрос не указан"))
    }

    @Test fun ranksPassagesByQueryCoverageAndKeepsSourceOrder() {
        val document = "Battery basics and charging. " + "filler ".repeat(180) +
            "\n\nA GPU can throttle under sustained heat. " + "filler ".repeat(100) +
            "\n\nBattery thermal throttling depends on temperature and load."
        val result = DocumentRetrievalRules.retrieve(document, "battery thermal throttling", maxPassages = 2)

        assertTrue(result.indexOf("Battery basics") < 0)
        assertTrue(result.contains("Battery thermal throttling"))
        assertTrue(result.contains("GPU can throttle"))
    }

    @Test fun queryMatchingIsCaseInsensitive() {
        val document = "Battery thermal throttling reduces sustained GPU performance."
        val result = DocumentRetrievalRules.retrieve(document, "BATTERY THERMAL THROTTLING")
        assertTrue(result.contains("Battery thermal throttling"))
    }

    @Test fun outputAndPassageCountAreBounded() {
        val document = (1..40).joinToString("\n\n") { "Battery thermal throttling passage number $it. " + "detail ".repeat(90) }
        val result = DocumentRetrievalRules.retrieve(document, "battery thermal throttling", maxChars = 900, maxPassages = 2)

        assertTrue(result.length <= 900)
        assertTrue(Regex("\\[Фрагмент ").findAll(result).count() <= 2)
    }

    @Test fun missingQueryTermsFallsBackToBeginningWithHonestNotice() {
        val document = "Opening section.\n\nLater section with other content."
        val result = DocumentRetrievalRules.retrieve(document, "quantum spaceship")

        assertTrue(result.startsWith("Прямых совпадений по запросу не найдено"))
        assertTrue(result.contains("Opening section"))
    }

    @Test fun blankQueryPreservesBeginningExcerptBehavior() {
        val document = "start " + "x".repeat(7_000)
        val result = DocumentRetrievalRules.retrieve(document, "")

        assertTrue(result.startsWith("Запрос не указан"))
        assertTrue(result.length <= 6_000 + 70)
        assertTrue(result.contains("start"))
    }

    @Test fun handlesLongUnbrokenTextWithoutExceedingLimit() {
        val document = "x".repeat(25_000)
        val result = DocumentRetrievalRules.retrieve(document, "missing term", maxChars = 500)

        assertTrue(result.length <= 500)
        assertTrue(result.startsWith("Прямых совпадений"))
    }
}
