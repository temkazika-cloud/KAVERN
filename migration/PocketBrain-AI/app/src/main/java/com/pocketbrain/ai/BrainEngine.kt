package com.pocketbrain.ai

class BrainEngine(private val database: BrainDatabase) {
    fun answer(question: String): String {
        val normalized = nativeNormalize(question)
        if (normalized.isBlank()) return "Напиши вопрос."
        val known = database.findKnowledge(normalized)
        if (known != null) {
            database.saveConversation(normalized, known)
            return known
        }
        val remembered = database.findMemory(normalized)
        if (remembered != null) {
            database.saveConversation(normalized, remembered)
            return remembered
        }
        val response = "В локальной базе пока нет проверенного ответа. Подключение языковой модели и поиск источников — следующие этапы. Я не буду выдумывать факты."
        database.saveConversation(normalized, response)
        return response
    }
    private external fun nativeNormalize(input: String): String
    companion object { init { System.loadLibrary("pocketbrain_native") } }
}
