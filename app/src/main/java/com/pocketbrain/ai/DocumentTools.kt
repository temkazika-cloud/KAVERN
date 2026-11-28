package com.pocketbrain.ai

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** Read-only operations over one user-selected document held in bounded app memory. */
internal object DocumentTools {
    const val MAX_DOCUMENT_CHARS = 200_000
    private const val MAX_MATCHES = 20
    private const val MAX_OUTPUT_CHARS = 1_800
    private const val MAX_ANALYSIS_CHARS = 6_000

    fun supports(input: String): Boolean {
        val command = input.trim()
        return command.startsWith("найди в документе:", true) ||
            command.startsWith("поиск в документе:", true) ||
            command.startsWith("покажи строки документа:", true) ||
            isAnalysisCommand(command, "прочитай документ для анализа") ||
            isAnalysisCommand(command, "содержимое документа для анализа") ||
            command.equals("заголовки документа", true) ||
            command.equals("статистика документа", true) ||
            command.equals("форматируй json документа", true)
    }

    fun execute(input: String, documentName: String?, documentText: String?): String? {
        if (!supports(input)) return null
        if (documentText.isNullOrBlank()) return "Сначала выбери текстовый документ кнопкой «ОТКРЫТЬ ДОКУМЕНТ»."
        if (documentText.length > MAX_DOCUMENT_CHARS) return "Документ превышает лимит $MAX_DOCUMENT_CHARS символов."
        val command = input.trim()
        val lines = documentText.lineSequence().toList()
        val result = when {
            command.startsWith("найди в документе:", true) ||
                command.startsWith("поиск в документе:", true) -> {
                val query = command.substringAfter(':').trim()
                if (query.isEmpty()) return "Укажи фразу для поиска после двоеточия."
                val matches = lines.mapIndexedNotNull { index, line ->
                    if (line.contains(query, ignoreCase = true)) {
                        "${index + 1}: ${line.take(220)}"
                    } else null
                }.take(MAX_MATCHES)
                if (matches.isEmpty()) "Совпадений не найдено."
                else "Документ: ${documentName.orEmpty()}\nНайдено показанных совпадений: ${matches.size}\n${matches.joinToString("\n")}"
            }
            command.startsWith("покажи строки документа:", true) -> {
                val range = command.substringAfter(':').trim().split(Regex("\\s*[-–]\\s*"))
                if (range.size != 2) return "Формат: покажи строки документа: 5-12"
                val start = range[0].toIntOrNull() ?: return "Номер первой строки некорректен."
                val end = range[1].toIntOrNull() ?: return "Номер последней строки некорректен."
                if (start < 1 || end < start || end - start > 99) return "Допустимый диапазон: до 100 строк."
                val selected = lines.drop(start - 1).take(end - start + 1)
                if (selected.isEmpty()) "В документе нет таких строк."
                else selected.mapIndexed { index, line -> "${start + index}: $line" }.joinToString("\n")
            }
            isAnalysisCommand(command, "прочитай документ для анализа") ||
                isAnalysisCommand(command, "содержимое документа для анализа") -> {
                val query = command.substringAfter(':', "").trim().take(500)
                val excerpt = if (query.isBlank()) {
                    documentText.take(MAX_ANALYSIS_CHARS)
                } else {
                    DocumentRetrievalRules.retrieve(documentText, query, MAX_ANALYSIS_CHARS)
                }
                buildString {
                    append("Содержимое выбранного документа: ").append(documentName.orEmpty()).append("\n")
                    if (query.isBlank()) {
                        append("Передано символов: ").append(excerpt.length).append(" из ").append(documentText.length).append("\n")
                        append(excerpt)
                        if (excerpt.length < documentText.length) append("\n[Документ сокращён: для анализа передана только начальная часть]")
                    } else {
                        append("Цель анализа: ").append(query).append("\n")
                        append("Выдержки выбраны поиском по всему документу (").append(documentText.length).append(" символов).\n")
                        append(excerpt)
                    }
                }
            }
            command.equals("заголовки документа", true) -> {
                val headings = lines.mapIndexedNotNull { index, line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("#") || (trimmed.length in 3..100 && trimmed == trimmed.uppercase() && trimmed.any(Char::isLetter))) {
                        "${index + 1}: ${trimmed.take(160)}"
                    } else null
                }.take(MAX_MATCHES)
                if (headings.isEmpty()) "Явных заголовков не найдено."
                else headings.joinToString("\n")
            }
            command.equals("статистика документа", true) -> {
                val words = Regex("\\S+").findAll(documentText).count()
                "Файл: ${documentName.orEmpty()}\nСимволов: ${documentText.length}\nСтрок: ${lines.size}\nСлов: $words"
            }
            command.equals("форматируй json документа", true) -> {
                try {
                    val tokener = JSONTokener(documentText)
                    val parsed = tokener.nextValue()
                    if (tokener.nextClean() != 0.toChar()) return "После JSON найдены лишние данные."
                    when (parsed) {
                        is JSONObject -> parsed.toString(2)
                        is JSONArray -> parsed.toString(2)
                        else -> return "Документ содержит корректный JSON, но корневое значение не объект и не массив."
                    }
                } catch (_: JSONException) {
                    return "Документ не содержит корректный JSON."
                } catch (_: Exception) {
                    return "Не удалось разобрать JSON документа."
                }
            }
            else -> return null
        }
        val isAnalysis = isAnalysisCommand(command, "прочитай документ для анализа") ||
            isAnalysisCommand(command, "содержимое документа для анализа")
        val outputLimit = if (isAnalysis) 7_000 else MAX_OUTPUT_CHARS
        return if (result.length <= outputLimit) result else result.take(outputLimit) + "\n[Результат сокращён]"
    }

    private fun isAnalysisCommand(command: String, prefix: String): Boolean =
        command.equals(prefix, true) || command.startsWith("$prefix:", true)
}
