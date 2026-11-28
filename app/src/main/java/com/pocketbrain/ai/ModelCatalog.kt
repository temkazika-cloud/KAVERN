package com.pocketbrain.ai

data class DownloadableModel(
    val id: String,
    val displayName: String,
    val parameterBillions: Float,
    val fileName: String,
    val url: String,
    val estimatedSizeMb: Long
)

data class LocalModelOption(
    val id: String,
    val displayName: String,
    val parameterBillions: Float,
    val quantization: String,
    val estimatedDiskMb: Int,
    val minimumAvailableRamMb: Long,
    val recommendedFor: String
)

object ModelCatalog {
    val models = listOf(
        LocalModelOption("qwen-0.6b-q4", "Qwen 0.6B Q4", 0.6f, "Q4_0", 430, 1900L, "Надёжный резервный режим для телефонов с ограниченной свободной памятью"),
        LocalModelOption("qwen-1.7b-q4km", "Qwen 1.7B Q4_K_M", 1.7f, "Q4_K_M", 1280, 2900L, "Основной безопасный вариант для смартфонов с 8 ГБ ОЗП"),
        LocalModelOption("qwen-4b-q4", "Qwen 4B Q4_K_M", 4.0f, "Q4_K_M", 2500, 4500L, "Только если Android показывает не менее 4.5 ГБ свободной RAM"),
        LocalModelOption("qwen-7b-q4km", "Qwen2.5 7B Instruct Q4_K_M", 7.0f, "Q4_K_M", 4680, 8192L, "Не рекомендуется для телефонов с 8 ГБ ОЗП"),
        LocalModelOption("qwen3-8b-q2k", "Qwen3 8B Q2_K • ЭКСПЕРИМЕНТ", 8.0f, "Q2_K", 3282, 5500L, "Самый компактный 8B-вариант; сильная потеря качества из-за 2-bit квантования; требуется не менее 5.5 ГБ свободной RAM"),
        LocalModelOption("qwen3-8b-q3ks", "Qwen3 8B Q3_K_S • ЭКСПЕРИМЕНТ", 8.0f, "Q3_K_S", 3770, 6200L, "Более качественный, но более тяжёлый 8B-вариант; требуется не менее 6.2 ГБ свободной RAM"),
        LocalModelOption("qwen3-14b-iq2xs", "Qwen3 14B IQ2_XS • эксперимент", 14.0f, "IQ2_XS", 4800, 8192L, "Только для устройств с большим запасом свободной RAM; сильная потеря качества из-за 2-bit квантования")
    )

    val downloads = listOf(
        DownloadableModel("qwen-0.6b-q4", "Qwen3 0.6B Q4_0", 0.6f, "Qwen3-0.6B-Q4_0.gguf", "https://huggingface.co/ggml-org/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_0.gguf", 430L),
        DownloadableModel("qwen-1.7b-q4km", "Qwen3 1.7B Q4_K_M", 1.7f, "Qwen3-1.7B-Q4_K_M.gguf", "https://huggingface.co/second-state/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf", 1280L),
        DownloadableModel("qwen-4b-q4km", "Qwen3 4B Q4_K_M", 4.0f, "Qwen3-4B-Q4_K_M.gguf", "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf", 2500L),
        DownloadableModel("qwen-7b-q4km", "Qwen2.5 7B Instruct Q4_K_M", 7.0f, "Qwen2.5-7B-Instruct-Q4_K_M.gguf", "https://huggingface.co/bartowski/Qwen2.5-7B-Instruct-GGUF/resolve/main/Qwen2.5-7B-Instruct-Q4_K_M.gguf", 4680L),
        DownloadableModel("qwen3-8b-q2k", "Qwen3 8B Q2_K • ЭКСПЕРИМЕНТ", 8.0f, "Qwen3-8B-Q2_K.gguf", "https://huggingface.co/second-state/Qwen3-8B-GGUF/resolve/main/Qwen3-8B-Q2_K.gguf", 3282L),
        DownloadableModel("qwen3-8b-q3ks", "Qwen3 8B Q3_K_S • ЭКСПЕРИМЕНТ", 8.0f, "Qwen3-8B-Q3_K_S.gguf", "https://huggingface.co/second-state/Qwen3-8B-GGUF/resolve/main/Qwen3-8B-Q3_K_S.gguf", 3770L),
        DownloadableModel("qwen3-14b-iq2xs", "Qwen3 14B IQ2_XS • ЭКСПЕРИМЕНТ", 14.0f, "Qwen3-14B-IQ2_XS.gguf", "https://huggingface.co/bartowski/Qwen_Qwen3-14B-GGUF/resolve/main/Qwen3-14B-IQ2_XS.gguf", 4800L)
    )

    fun recommend(device: DeviceCapabilities): LocalModelOption {
        if (!device.is64Bit) return models.first()
        val target = when {
            device.totalRamMb >= 11000L -> models[3]
            device.totalRamMb >= 7600L && device.availableRamMb >= 5500L -> models[5]
            device.totalRamMb >= 6000L -> models[2]
            device.totalRamMb >= 3500L -> models[1]
            else -> models[0]
        }
        return models.lastOrNull {
            it.parameterBillions <= target.parameterBillions &&
                device.availableRamMb >= it.minimumAvailableRamMb
        } ?: models.first()
    }

    fun availableDownloads(device: DeviceCapabilities): List<DownloadableModel> =
        downloads.filter { download ->
            val model = models.firstOrNull { it.id == download.id }
            model != null &&
                (device.is64Bit || download.id == "qwen-0.6b-q4") &&
                device.availableRamMb >= model.minimumAvailableRamMb
        }

    fun recommendedDownload(device: DeviceCapabilities): DownloadableModel {
        val target = recommend(device)
        return availableDownloads(device).minByOrNull {
            kotlin.math.abs(it.parameterBillions - target.parameterBillions)
        } ?: downloads.first()
    }

    fun installedModelFiles(directory: java.io.File): List<java.io.File> =
        directory.listFiles()
            ?.filter {
                it.isFile &&
                    it.extension.equals("gguf", ignoreCase = true) &&
                    !it.name.startsWith("incoming-", ignoreCase = true)
            }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
}
