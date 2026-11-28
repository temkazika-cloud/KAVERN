package com.pocketbrain.ai

object ModelCompatibilityRules {
    const val BYTES_PER_MB = 1024L * 1024L
    const val MAX_32_BIT_MODEL_BYTES = 768L * BYTES_PER_MB
    const val RAM_BUDGET_PERCENT = 80L
    const val LARGE_MODEL_MIN_AVAILABLE_RAM_MB = 8192L
    const val LARGE_MODEL_SIZE_MB = 4500L
    const val ANDROID_RUNTIME_RESERVE_64_MB = 1024L
    const val ANDROID_RUNTIME_RESERVE_32_MB = 256L

    fun maxSafeModelBytes(availableRamMb: Long, is64Bit: Boolean): Long {
        val reserveMb = if (is64Bit) ANDROID_RUNTIME_RESERVE_64_MB else ANDROID_RUNTIME_RESERVE_32_MB
        val budgetMb = (availableRamMb.coerceAtLeast(0L) * RAM_BUDGET_PERCENT / 100L) - reserveMb
        var maxBytes = budgetMb.coerceAtLeast(0L) * BYTES_PER_MB
        if (!is64Bit) maxBytes = minOf(maxBytes, MAX_32_BIT_MODEL_BYTES)
        if (availableRamMb < LARGE_MODEL_MIN_AVAILABLE_RAM_MB) {
            maxBytes = minOf(maxBytes, LARGE_MODEL_SIZE_MB * BYTES_PER_MB - 1L)
        }
        return maxBytes
    }

    fun validateSize(sizeBytes: Long, is64Bit: Boolean, availableRamMb: Long): String? {
        if (sizeBytes <= 0L) return null
        val sizeMb = sizeBytes / BYTES_PER_MB
        if (!is64Bit && sizeBytes > MAX_32_BIT_MODEL_BYTES) {
            return "Для 32-bit Android безопасно ограничена загрузка моделей размером до 768 МБ. Выбери Qwen 0.6B Q4_0."
        }
        if (sizeMb >= LARGE_MODEL_SIZE_MB && availableRamMb < LARGE_MODEL_MIN_AVAILABLE_RAM_MB) {
            return "Модель размером около $sizeMb МБ требует не менее $LARGE_MODEL_MIN_AVAILABLE_RAM_MB МБ свободной RAM. На телефоне с 8 ГБ ОЗП такие модели не поддерживаются стабильно; выбери Qwen 1.7B или 4B при достаточной свободной памяти."
        }
        val reserveMb = if (is64Bit) ANDROID_RUNTIME_RESERVE_64_MB else ANDROID_RUNTIME_RESERVE_32_MB
        val safeAvailableMb = (availableRamMb.coerceAtLeast(0L) * RAM_BUDGET_PERCENT / 100L) - reserveMb
        val modelBudgetBytes = safeAvailableMb.coerceAtLeast(0L) * BYTES_PER_MB
        if (sizeBytes > modelBudgetBytes) {
            val requiredMb = (sizeMb * 100L / RAM_BUDGET_PERCENT) + reserveMb
            return "Недостаточно свободной RAM для безопасной загрузки. Модель около $sizeMb МБ; желательно не менее $requiredMb МБ свободной памяти. Закрой тяжёлые приложения или выбери меньшую модель."
        }
        return null
    }
}
