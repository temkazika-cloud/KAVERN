package com.pocketbrain.ai

/** User-selected upper time budget for iterative code review and repair. */
internal object CodingTimeBudget {
    enum class Unit(val label: String, val millis: Long) {
        MINUTES("Минуты", 60_000L),
        HOURS("Часы", 3_600_000L),
        DAYS("Дни", 86_400_000L)
    }

    data class Selection(val amount: Int, val unit: Unit) {
        val durationMillis: Long get() = amount.toLong() * unit.millis
        fun display(): String = "${amount} ${unit.label.lowercase()}"
    }

    const val DEFAULT_MILLIS = 30L * 60L * 1000L
    const val MAX_MILLIS = 7L * 24L * 60L * 60L * 1000L

    fun parse(amountText: String, unit: Unit): Selection? {
        val amount = amountText.trim().toIntOrNull() ?: return null
        if (amount <= 0) return null
        val millis = amount.toLong() * unit.millis
        if (millis !in 60_000L..MAX_MILLIS) return null
        return Selection(amount, unit)
    }

    fun fromMillis(millis: Long): Selection {
        val safe = millis.coerceIn(60_000L, MAX_MILLIS)
        val unit = when {
            safe % Unit.DAYS.millis == 0L -> Unit.DAYS
            safe % Unit.HOURS.millis == 0L -> Unit.HOURS
            else -> Unit.MINUTES
        }
        return Selection((safe / unit.millis).toInt(), unit)
    }

    fun isCodeTask(question: String): Boolean =
        Regex("(?iu)(код|скрипт|программ|разработ|отлад|компиляц|реализуй|функци|класс|библиотек|баг|ошибк|приложен|проект|code|script|software|debug|implement|programming|kotlin|python|javascript|typescript|gdscript|godot|\\.kt|\\.py|\\.js|\\.gd|\\.html|\\.css|\\.java)")
            .containsMatchIn(question)
}
