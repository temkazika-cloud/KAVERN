package com.pocketbrain.ai

import org.junit.Assert.*
import org.junit.Test

class AgentRequestRulesTest {
    @Test fun detectsSupportedLanguages() {
        assertEquals(AgentRequestRules.Language.RUSSIAN, AgentRequestRules.detectLanguage("Привет, как дела?"))
        assertEquals(AgentRequestRules.Language.UKRAINIAN, AgentRequestRules.detectLanguage("Привіт, як справи?"))
        assertEquals(AgentRequestRules.Language.ENGLISH, AgentRequestRules.detectLanguage("Hello there"))
        assertEquals(AgentRequestRules.Language.MIXED, AgentRequestRules.detectLanguage("Привет hello"))
        assertEquals(AgentRequestRules.Language.UNKNOWN, AgentRequestRules.detectLanguage("123 !!!"))
    }

    @Test fun classifiesPrimaryIntent() {
        assertEquals(AgentRequestRules.Intent.DEBUG, AgentRequestRules.classifyIntent("Исправь ошибку в коде"))
        assertEquals(AgentRequestRules.Intent.CREATE, AgentRequestRules.classifyIntent("Создай приложение"))
        assertEquals(AgentRequestRules.Intent.COMPARE, AgentRequestRules.classifyIntent("Сравни два процессора"))
        assertEquals(AgentRequestRules.Intent.TRANSLATE, AgentRequestRules.classifyIntent("Переведи текст"))
    }

    @Test fun detectsFreshnessAndClarificationSeparately() {
        assertTrue(AgentRequestRules.needsFreshData("Какая сейчас цена?"))
        assertFalse(AgentRequestRules.needsFreshData("Объясни закон Ома"))
        assertTrue(AgentRequestRules.needsClarification("сделай"))
        assertFalse(AgentRequestRules.needsClarification("Сделай приложение с чатом и памятью"))
    }

    @Test fun infersRequestedOutputFormat() {
        assertEquals(AgentRequestRules.OutputFormat.JSON, AgentRequestRules.detectOutputFormat("Верни результат в JSON"))
        assertEquals(AgentRequestRules.OutputFormat.TABLE, AgentRequestRules.detectOutputFormat("Сделай таблицу сравнения"))
        assertEquals(AgentRequestRules.OutputFormat.CODE, AgentRequestRules.detectOutputFormat("Напиши код на Kotlin"))
        assertEquals(AgentRequestRules.OutputFormat.STEPS, AgentRequestRules.detectOutputFormat("Объясни пошагово"))
    }

    @Test fun extractsExplicitConstraints() {
        val constraints = AgentRequestRules.extractConstraints("Сделай до 10 функций, не более 200 МБ, без интернета")
        assertTrue(constraints.any { it.contains("до 10") })
        assertTrue(constraints.any { it.contains("200 МБ") })
        assertTrue(constraints.any { it.contains("без интернета") })
    }

    @Test fun flagsHighStakesDomains() {
        assertEquals(AgentRequestRules.Risk.MEDICAL, AgentRequestRules.detectRisk("Болит сердце, какие симптомы опасны?"))
        assertEquals(AgentRequestRules.Risk.LEGAL, AgentRequestRules.detectRisk("Объясни юридический договор"))
        assertEquals(AgentRequestRules.Risk.FINANCIAL, AgentRequestRules.detectRisk("Оцени инвестиционный риск"))
        assertEquals(AgentRequestRules.Risk.SECURITY, AgentRequestRules.detectRisk("Проверь уязвимость пароля"))
        assertEquals(AgentRequestRules.Risk.LOW, AgentRequestRules.detectRisk("Расскажи про космос"))
    }

    @Test fun searchRequiresExplicitPermission() {
        assertFalse(AgentRequestRules.shouldSearch("Какая сейчас цена?", false))
        assertTrue(AgentRequestRules.shouldSearch("Какая сейчас цена?", true))
        assertFalse(AgentRequestRules.shouldSearch("Расскажи про котов", true))
    }

    @Test fun managerAndFinalGuidanceRetainConstraintsAndRisk() {
        val profile = AgentRequestRules.analyze("Объясни медицинский диагноз, до 5 пунктов", true)
        assertTrue(AgentRequestRules.managerGuidance(profile).contains("MEDICAL"))
        assertTrue(AgentRequestRules.managerGuidance(profile).contains("до 5"))
        assertTrue(AgentRequestRules.finalChecklist(profile).contains("повышенного риска"))
    }

    @Test fun analysisProducesCoherentProfile() {
        val profile = AgentRequestRules.analyze("Найди последние новости и сделай таблицу до 3 пунктов", true)
        assertEquals(AgentRequestRules.Intent.RESEARCH, profile.intent)
        assertEquals(AgentRequestRules.OutputFormat.TABLE, profile.format)
        assertTrue(profile.needsFreshData)
        assertTrue(profile.shouldSearch)
    }
}
