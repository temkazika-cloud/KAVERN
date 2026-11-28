package com.pocketbrain.ai

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

object BrainCore {
    data class Result(val engine: String, val answer: String)

    fun tryHandle(question: String): Result? {
        val text = question.trim()
        if (text.isEmpty() || text.length > 8000) return null
        if (Regex("(?i)\\b(проверь|проверить|валидируй|validate)\\s+(этот\\s+)?json\\b").containsMatchIn(text)) {
            val payload = payload(text)
            if (payload.isBlank()) return Result("Data Engine", "Вставь JSON после команды.")
            if (payload.length > 65536) return Result("Data Engine", "JSON превышает лимит 64 КБ.")
            return try {
                when (payload.trim().firstOrNull()) {
                    '{' -> JSONObject(payload)
                    '[' -> JSONArray(payload)
                    else -> throw IllegalArgumentException("Корень должен быть объектом или массивом.")
                }
                Result("Data Engine", "JSON синтаксически корректен.")
            } catch (e: Exception) {
                Result("Data Engine", "JSON некорректен: " + (e.message ?: "ошибка разбора").take(200))
            }
        }
        if (Regex("(?i)\\b(проверь|проверить|проанализируй|inspect|check)\\s+(этот\\s+)?(код|code)\\b").containsMatchIn(text)) {
            val code = payload(text)
            if (code.isBlank()) return Result("Code Engine", "Вставь код после команды.")
            if (code.length > 65536) return Result("Code Engine", "Фрагмент превышает лимит 64 КБ.")
            val opens = mutableListOf<Char>()
            var quote: Char? = null
            var escaped = false
            for (c in code) {
                if (quote != null) {
                    if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == quote) quote = null
                } else if (c == '"' || c == '\'') quote = c
                else if (c == '(' || c == '[' || c == '{') opens.add(c)
                else if (c == ')' || c == ']' || c == '}') {
                    val expected = when (c) { ')' -> '('; ']' -> '['; else -> '{' }
                    if (opens.isEmpty() || opens.removeAt(opens.lastIndex) != expected) {
                        return Result("Code Engine", "Найдена лишняя или несовпадающая закрывающая скобка.")
                    }
                }
            }
            if (quote != null || opens.isNotEmpty()) return Result("Code Engine", "Обнаружена незакрытая строка или скобка.")
            return Result("Code Engine", "Базовая структурная проверка пройдена. Это не заменяет компиляцию и тесты.")
        }
        val conversion = convertUnits(text)
        if (conversion != null) return conversion
        val expression = mathExpression(text) ?: return null
        return try {
            val result = Parser(expression).parse()
            if (!result.isFinite()) Result("Math Engine", "Результат не является конечным числом.")
            else Result("Math Engine", if (result == 0.0) "0" else BigDecimal.valueOf(result).stripTrailingZeros().toPlainString())
        } catch (e: ArithmeticException) {
            Result("Math Engine", "Ошибка вычисления: " + (e.message ?: "арифметическая ошибка"))
        } catch (_: IllegalArgumentException) {
            Result("Math Engine", "Некорректное выражение. Проверь числа, операторы и скобки.")
        }
    }

    private data class UnitDef(val dimension: String, val factor: Double, val symbol: String)

    private fun convertUnits(text: String): Result? {
        val match = Regex(
            "(?i)^\\s*(?:(?:переведи|перевести|конвертируй|convert)\\s+)?" +
                "([+-]?(?:\\d+(?:[.,]\\d*)?|[.,]\\d+))\\s*" +
                "([\\p{L}/°]+)\\s+(?:в|to)\\s+([\\p{L}/°]+)\\s*\\??$"
        ).matchEntire(text) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val from = unit(match.groupValues[2]) ?: return null
        val to = unit(match.groupValues[3]) ?: return null
        if (from.dimension != to.dimension) {
            return Result("Unit Engine", "Нельзя напрямую перевести разные типы величин.")
        }
        val converted = if (from.dimension == "temperature") {
            val celsius = when (from.symbol) {
                "°C" -> value
                "°F" -> (value - 32.0) * 5.0 / 9.0
                else -> return null
            }
            when (to.symbol) {
                "°C" -> celsius
                "°F" -> celsius * 9.0 / 5.0 + 32.0
                else -> return null
            }
        } else value * from.factor / to.factor
        if (!converted.isFinite()) return Result("Unit Engine", "Результат преобразования слишком велик.")
        val formatted = BigDecimal.valueOf(converted)
            .round(java.math.MathContext(12, java.math.RoundingMode.HALF_UP))
            .stripTrailingZeros().toPlainString()
        return Result("Unit Engine", formatted + " " + to.symbol)
    }

    private fun unit(raw: String): UnitDef? {
        val key = raw.lowercase().replace("°", "")
        return when (key) {
            "мм", "mm", "миллиметр", "миллиметра", "миллиметров" -> UnitDef("length", 0.001, "мм")
            "см", "cm", "сантиметр", "сантиметра", "сантиметров" -> UnitDef("length", 0.01, "см")
            "м", "m", "метр", "метра", "метров", "meter", "meters" -> UnitDef("length", 1.0, "м")
            "км", "km", "километр", "километра", "километров" -> UnitDef("length", 1000.0, "км")
            "дюйм", "дюйма", "дюймов", "in", "inch", "inches" -> UnitDef("length", 0.0254, "дюйм")
            "фут", "фута", "футов", "ft" -> UnitDef("length", 0.3048, "фут")
            "мг", "mg" -> UnitDef("mass", 0.000001, "мг")
            "г", "g", "грамм", "грамма", "граммов" -> UnitDef("mass", 0.001, "г")
            "кг", "kg", "килограмм", "килограмма", "килограммов" -> UnitDef("mass", 1.0, "кг")
            "т", "тонна", "тонны", "тонн", "t" -> UnitDef("mass", 1000.0, "т")
            "мл", "ml" -> UnitDef("volume", 0.001, "мл")
            "л", "l", "литр", "литра", "литров" -> UnitDef("volume", 1.0, "л")
            "м/с", "m/s" -> UnitDef("speed", 1.0, "м/с")
            "км/ч", "km/h" -> UnitDef("speed", 1.0 / 3.6, "км/ч")
            "вт", "w", "ватт", "ватта", "ваттов" -> UnitDef("power", 1.0, "Вт")
            "квт", "kw", "киловатт", "киловатта", "киловаттов" -> UnitDef("power", 1000.0, "кВт")
            "сек", "секунда", "секунды", "секунд", "s" -> UnitDef("time", 1.0, "с")
            "мин", "минута", "минуты", "минут", "min" -> UnitDef("time", 60.0, "мин")
            "ч", "час", "часа", "часов", "h", "hr" -> UnitDef("time", 3600.0, "ч")
            "c", "цельсий", "градус", "градуса", "градусов" -> UnitDef("temperature", 1.0, "°C")
            "f", "фаренгейт" -> UnitDef("temperature", 1.0, "°F")
            else -> null
        }
    }

    private fun payload(text: String): String {
        val colon = text.indexOf(':')
        if (colon >= 0 && colon < text.length - 1) return text.substring(colon + 1).trim()
        val newline = text.indexOf('\n')
        return if (newline >= 0) text.substring(newline + 1).trim() else ""
    }

    private fun mathExpression(text: String): String? {
        var value = text.trim()
        val prefix = Regex("(?i)^(реши|вычисли|посчитай|сколько будет|сколько|calculate|solve)\\s*")
        value = value.replaceFirst(prefix, "").trim().removeSuffix("?").trim()
        if (value.isEmpty() || value.length > 300) return null
        if (!value.any(Char::isDigit) || !value.any { it in "+-*/%^×÷" }) return null
        if (!value.all { it.isDigit() || it in ".,+-*/%^×÷() \\t" }) return null
        return value
    }

    private class Parser(source: String) {
        private val tokens = tokenize(source)
        private var p = 0
        fun parse(): Double {
            val value = add()
            require(p == tokens.size)
            return value
        }
        private fun add(): Double {
            var v = multiply()
            while (peek("+") || peek("-")) {
                val op = take(); val r = multiply()
                v = if (op == "+") v + r else v - r
            }
            return v
        }
        private fun multiply(): Double {
            var v = unary()
            while (peek("*") || peek("/") || peek("%")) {
                val op = take(); val r = unary()
                if ((op == "/" || op == "%") && r == 0.0) throw ArithmeticException("деление на ноль")
                v = when (op) { "*" -> v * r; "/" -> v / r; else -> v % r }
            }
            return v
        }
        private fun unary(): Double {
            if (peek("+")) { take(); return unary() }
            if (peek("-")) { take(); return -unary() }
            return power()
        }
        private fun power(): Double {
            val base = primary()
            if (peek("^")) {
                take(); val exponent = unary()
                if (kotlin.math.abs(exponent) > 1000.0) throw ArithmeticException("слишком большая степень")
                return Math.pow(base, exponent)
            }
            return base
        }
        private fun primary(): Double {
            if (peek("(")) {
                take(); val v = add(); require(peek(")")); take(); return v
            }
            val t = tokens.getOrNull(p) ?: throw IllegalArgumentException()
            require(t.firstOrNull()?.isDigit() == true || t.startsWith("."))
            p++
            return t.toDouble()
        }
        private fun peek(s: String) = tokens.getOrNull(p) == s
        private fun take() = tokens[p++]
        companion object {
            private fun tokenize(input: String): List<String> {
                val s = input.replace(',', '.').replace('×', '*').replace('÷', '/')
                val out = mutableListOf<String>(); var i = 0
                while (i < s.length) {
                    val c = s[i]
                    if (c.isWhitespace()) { i++; continue }
                    if (c.isDigit() || c == '.') {
                        val start = i; var dots = 0
                        while (i < s.length && (s[i].isDigit() || s[i] == '.')) {
                            if (s[i] == '.') dots++
                            require(dots <= 1); i++
                        }
                        require(s.substring(start, i) != ".")
                        out.add(s.substring(start, i))
                    } else {
                        require(c in "+-*/%^()")
                        out.add(c.toString()); i++
                    }
                    require(out.size <= 256)
                }
                require(out.isNotEmpty())
                return out
            }
        }
    }
}
