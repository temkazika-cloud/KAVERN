package com.pocketbrain.ai

/** Ten deterministic request-understanding capabilities used to steer the agent before generation. */
internal object AgentRequestRules {
    enum class Intent { CREATE, DEBUG, EXPLAIN, COMPARE, SUMMARIZE, TRANSLATE, RESEARCH, CHAT }
    enum class Language { RUSSIAN, UKRAINIAN, ENGLISH, MIXED, UNKNOWN }
    enum class OutputFormat { CODE, TABLE, LIST, STEPS, JSON, PROSE }
    enum class Risk { LOW, MEDICAL, LEGAL, FINANCIAL, SECURITY }

    data class RequestProfile(
        val intent: Intent,
        val language: Language,
        val format: OutputFormat,
        val risk: Risk,
        val needsFreshData: Boolean,
        val needsClarification: Boolean,
        val shouldSearch: Boolean,
        val constraints: List<String>
    )

    // 1. Detect the dominant language from script and language-specific letters.
    fun detectLanguage(text: String): Language {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return Language.UNKNOWN
        val cyrillic = letters.count { it in '\u0400'..'\u04FF' }
        val latin = letters.count { it in 'a'..'z' || it in 'A'..'Z' }
        if (cyrillic == 0) return Language.ENGLISH
        if (latin > 0 && cyrillic > 0) return Language.MIXED
        val value = text.lowercase()
        val ukrainian = listOf('і', 'ї', 'є', 'ґ').count { it in value }
        val russian = listOf('ы', 'э', 'ъ').count { it in value }
        return when {
            ukrainian > russian -> Language.UKRAINIAN
            russian > ukrainian -> Language.RUSSIAN
            else -> Language.RUSSIAN
        }
    }

    // 2. Classify the user's primary goal without asking the model.
    fun classifyIntent(text: String): Intent {
        val q = text.trim().lowercase()
        return when {
            listOf("переведи", "переклади", "translate", "translation").any(q::contains) -> Intent.TRANSLATE
            listOf("исправь", "почини", "отладь", "ошибка", "не работает", "fix ", "debug").any(q::contains) -> Intent.DEBUG
            listOf("сравни", "сравнение", "compare", "разница между").any(q::contains) -> Intent.COMPARE
            listOf("суммируй", "кратко изложи", "сделай выжимку", "summarize").any(q::contains) -> Intent.SUMMARIZE
            listOf("создай", "сделай", "разработай", "напиши", "реализуй", "build ", "create ").any(q::contains) -> Intent.CREATE
            listOf("найди", "исследуй", "последние новости", "источники", "research", "актуальн").any(q::contains) -> Intent.RESEARCH
            listOf("объясни", "расскажи", "почему", "как работает", "explain").any(q::contains) -> Intent.EXPLAIN
            else -> Intent.CHAT
        }
    }

    // 3. Detect requests whose correctness depends on current information.
    fun needsFreshData(text: String): Boolean {
        val q = text.lowercase()
        return listOf("сегодня", "сейчас", "на данный момент", "последн", "актуальн", "текущ", "в этом году",
            "цена", "стоимость", "курс валют", "погода", "расписани", "доступн", "релиз", "обновлен", "новост",
            "today", "currently", "latest", "current price", "exchange rate", "weather", "release date").any(q::contains)
    }

    // 4. Flag only clearly underspecified action requests; this is guidance, not an automatic stop.
    fun needsClarification(text: String): Boolean {
        val q = text.trim().lowercase()
        if (q.length > 90) return false
        return q in setOf("сделай", "создай", "исправь", "помоги", "разработай", "build it", "fix it", "do it") ||
            q.matches(Regex("(сделай|создай|исправь|напиши|разработай)\\s+(это|что-нибудь|что то|что-то)"))
    }

    // 5. Infer the requested answer shape.
    fun detectOutputFormat(text: String): OutputFormat {
        val q = text.lowercase()
        return when {
            listOf("json", "в формате json").any(q::contains) -> OutputFormat.JSON
            listOf("таблиц", "сравнительную таблицу", "table").any(q::contains) -> OutputFormat.TABLE
            listOf("код", "скрипт", "программ", "code", "function").any(q::contains) -> OutputFormat.CODE
            listOf("по шагам", "пошагово", "инструкц", "step by step").any(q::contains) -> OutputFormat.STEPS
            listOf("список", "перечисли", "топ ", "list").any(q::contains) -> OutputFormat.LIST
            else -> OutputFormat.PROSE
        }
    }

    // 6. Preserve explicit numeric and bounded constraints for the planner.
    fun extractConstraints(text: String, maxItems: Int = 12): List<String> {
        require(maxItems in 1..24)
        val patterns = listOf(
            Regex("(?i)(до\\s+\\d+[\\wА-Яа-яЁё%./-]*|не более\\s+\\d+[\\wА-Яа-яЁё%./-]*|минимум\\s+\\d+[\\wА-Яа-яЁё%./-]*|максимум\\s+\\d+[\\wА-Яа-яЁё%./-]*)"),
            Regex("(?i)(\\d{1,6}\\s*(?:строк|функций|функции|файлов|тестов|секунд|минут|часов|дней|МБ|ГБ|ГГц|%|UAH|грн))"),
            Regex("(?i)(без\\s+(?:интернета|сети|root|платных сервисов)|offline|offline-only|без сторонних библиотек)")
        )
        val found = linkedSetOf<String>()
        patterns.forEach { pattern -> pattern.findAll(text).forEach { found.add(it.value.trim()) } }
        return found.take(maxItems)
    }

    // 7. Detect high-stakes domains so the planner adds stronger verification and caveats.
    fun detectRisk(text: String): Risk {
        val q = text.lowercase()
        return when {
            listOf("самоубий", "суицид", "лекарств", "дозиров", "симптом", "диагноз", "сердц", "медицин", "здоров").any(q::contains) -> Risk.MEDICAL
            listOf("адвокат", "суд", "закон", "юридическ", "договор", "штраф").any(q::contains) -> Risk.LEGAL
            listOf("инвестиц", "кредит", "налог", "акци", "криптовалют", "деньг", "финанс").any(q::contains) -> Risk.FINANCIAL
            listOf("пароль", "взлом", "эксплойт", "уязвим", "вредонос", "шифрован", "безопасност").any(q::contains) -> Risk.SECURITY
            else -> Risk.LOW
        }
    }

    // 8. Recommend online research only when both intent and user permission support it.
    fun shouldSearch(text: String, onlineSearchEnabled: Boolean): Boolean =
        onlineSearchEnabled && (needsFreshData(text) || classifyIntent(text) == Intent.RESEARCH)

    // 9. Produce concise planner instructions from the structured request profile.
    fun managerGuidance(profile: RequestProfile): String = buildString {
        append("Цель: ").append(profile.intent.name)
        append("; язык ответа: ").append(profile.language.name)
        append("; формат: ").append(profile.format.name)
        append("; риск: ").append(profile.risk.name).append(".\n")
        if (profile.needsFreshData) append("Данные могут устаревать: используй поиск, если он разрешён, и указывай дату/время источников.\n")
        if (profile.needsClarification) append("Запрос слишком общий: задай один самый важный уточняющий вопрос вместо выдумывания требований.\n")
        if (profile.constraints.isNotEmpty()) append("Обязательные ограничения пользователя: ").append(profile.constraints.joinToString("; ")).append(".\n")
        when (profile.risk) {
            Risk.MEDICAL -> append("Медицинская тема: не ставь диагноз, отделяй общую информацию от медицинского совета, отмечай срочные симптомы.\n")
            Risk.LEGAL -> append("Юридическая тема: учитывай страну/юрисдикцию; не выдавай общий ответ за юридическое заключение.\n")
            Risk.FINANCIAL -> append("Финансовая тема: показывай допущения и риски; не обещай доходность.\n")
            Risk.SECURITY -> append("Безопасность: не помогай причинять вред или обходить защиту; предлагай защитный вариант.\n")
            Risk.LOW -> Unit
        }
    }

    // 10. Build a final-answer checklist that prevents common instruction misses.
    fun finalChecklist(profile: RequestProfile): String = buildString {
        append("Перед финальным ответом проверь: ответ решает именно задачу пользователя; ")
        append("сохранены ограничения и запрошенный формат; ")
        append("язык ответа соответствует запросу; ")
        append("не выдуманы факты, выполненные действия и источники.")
        if (profile.needsFreshData) append(" Для изменчивых фактов указаны дата и подтверждающие источники.")
        if (profile.risk != Risk.LOW) append(" Учтены ограничения для темы повышенного риска.")
        if (profile.needsClarification) append(" Если данных недостаточно, задай один конкретный вопрос.")
    }

    fun analyze(text: String, onlineSearchEnabled: Boolean): RequestProfile {
        val fresh = needsFreshData(text)
        val clarification = needsClarification(text)
        return RequestProfile(
            intent = classifyIntent(text),
            language = detectLanguage(text),
            format = detectOutputFormat(text),
            risk = detectRisk(text),
            needsFreshData = fresh,
            needsClarification = clarification,
            shouldSearch = shouldSearch(text, onlineSearchEnabled),
            constraints = extractConstraints(text)
        )
    }
}
