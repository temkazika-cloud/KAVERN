package com.pocketbrain.ai

internal data class ProjectInterviewField(
    val key: String,
    val label: String,
    val options: List<String>,
    val multiple: Boolean = false
)

/**
 * Local, dependency-free project intake. The UI is rendered by MainActivity.
 */
internal object ProjectIntakeRules {
    val interviewFields = listOf(
        ProjectInterviewField("platform", "Платформа", listOf("Android", "ПК (Windows/Linux)", "Android + ПК", "Браузер", "Выбери сам")),
        ProjectInterviewField("engine", "Движок / язык", listOf("Godot / GDScript", "Unity / C#", "Unreal / C++", "Python / Pygame", "Без движка", "Выбери сам")),
        ProjectInterviewField("dimension", "Формат", listOf("2D", "3D", "2.5D", "Выбери сам")),
        ProjectInterviewField("camera", "Камера", listOf("Сверху", "От первого лица", "От третьего лица", "Сбоку", "Изометрия", "Выбери сам")),
        ProjectInterviewField("gameplay", "Геймплей", listOf("Выживание", "Песочница", "Сюжетная кампания", "Открытый мир", "Шутер", "RPG", "Смешанный", "Выбери сам")),
        ProjectInterviewField("systems", "Механики", listOf("Крафт", "Строительство", "Инвентарь", "Голод и жажда", "Здоровье и лечение", "Оружие", "Транспорт и ремонт", "День и ночь", "Погода", "Разрушаемые объекты", "Сохранения", "Боссы", "Мультиплеер", "Выбери сам"), true),
        ProjectInterviewField("style", "Графика", listOf("Пиксельная", "Low-poly", "Реалистичная", "Стилизованная", "Выбери сам")),
        ProjectInterviewField("controls", "Управление", listOf("Сенсорное", "Клавиатура и мышь", "Геймпад", "Смешанное", "Выбери сам"))
    )

    fun isGameInterviewRequest(question: String): Boolean {
        val value = question.lowercase()
        return Regex(
            "(созда[йт]|напиши|сдела[йт]|разработа[йт]|сгенерируй|код|create|build|make|write|develop|generate).{0,100}(игр|game)|" +
                "(игр|game).{0,100}(код|созда|напиши|сдела|разработ|create|build|make|code)",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(value)
    }

    fun questionnaire(question: String): String? {
        val value = question.lowercase()
        val gameRequest = isGameInterviewRequest(question) ||
            value.startsWith("для игры") || value.startsWith("for the game")
        if (!gameRequest) return null

        val skipInterview = listOf(
            "без вопросов", "не спрашивай", "сам реши", "выбери сам",
            "без уточнений", "делай на своё усмотрение",
            "no questions", "don't ask", "do not ask", "make assumptions"
        ).any(value::contains)
        if (skipInterview) return null

        val answered = mapOf(
            "platform" to Regex("(android|ios|windows|linux|pc|пк|телефон|планшет|андроид|компьютер|web|браузер)").containsMatchIn(value),
            "engine" to Regex("(godot|unity|unreal|pygame|pydroid|libgdx|без движка|engine|c#|gdscript)").containsMatchIn(value),
            "dimension" to Regex("(2d|3d|2.5d|двумерн|трёхмерн|трехмерн)").containsMatchIn(value),
            "camera" to Regex("(вид сверху|сверху|от первого лица|от третьего лица|изометр|сбоку|side.?scroll|top.?down|first.?person|third.?person)").containsMatchIn(value),
            "gameplay" to Regex("(survival|выжива|песочниц|сюжет|кампан|открытый мир|open world|roguelike|шутер|rpg)").containsMatchIn(value),
            "systems" to Regex("(крафт|строительств|инвентар|голод|жажд|здоровь|оружи|транспорт|прокачк|сохранени|мультиплеер|craft|inventory|multiplayer|механик)").containsMatchIn(value),
            "style" to Regex("(pixel|пиксел|low.?poly|реалистич|стилизован|график|стиль|спрайт)").containsMatchIn(value),
            "controls" to Regex("(управлен|клавиатур|сенсор|touch|joystick|геймпад|контроллер)").containsMatchIn(value)
        )
        if (answered.values.count { it } >= 6) return null

        val missing = mutableListOf<String>()
        if (!answered["platform"]!!) missing += "Платформа"
        if (!answered["engine"]!!) missing += "Движок и язык"
        if (!answered["dimension"]!!) missing += "2D или 3D"
        if (!answered["camera"]!!) missing += "Камера"
        if (!answered["gameplay"]!!) missing += "Основной геймплей"
        if (!answered["systems"]!!) missing += "Обязательные механики"
        if (!answered["style"]!!) missing += "Визуальный стиль"
        if (!answered["controls"]!!) missing += "Управление"

        val zombie = Regex("зомб|zombie|апокалипс").containsMatchIn(value)
        val intro = if (zombie) {
            "Перед разработкой игры про зомби-апокалипсис уточню параметры проекта. Пока код не генерирую."
        } else {
            "Перед разработкой игры уточню параметры проекта. Пока код не генерирую."
        }
        return buildString {
            append(intro)
            append("\n\nЗаполни интерактивную анкету ниже. Все варианты выбираются внутри приложения.")
            if (missing.isNotEmpty()) append("\nНужно уточнить: ").append(missing.joinToString(", "))
            append("\nПосле подтверждения OffForge составит план и начнёт разработку.")
        }
    }
}
