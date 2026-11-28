package com.pocketbrain.ai

import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

object ModelFileRules {
    private const val MIN_GGUF_HEADER_SIZE = 24L
    private const val MIN_SUPPORTED_VERSION = 2
    private const val MAX_SUPPORTED_VERSION = 3
    private const val MAX_TENSOR_COUNT = 100_000L
    private const val MAX_METADATA_COUNT = 100_000L

    private data class Header(
        val version: Int,
        val tensorCount: Long,
        val metadataCount: Long
    )

    fun validate(file: File): String? {
        if (!file.exists() || !file.isFile) return "Файл модели не найден."
        if (!file.name.endsWith(".gguf", ignoreCase = true)) return "Поддерживаются только файлы .gguf."
        if (file.length() == 0L) return "Файл модели пустой."
        if (!file.canRead()) return "Нет доступа для чтения файла модели."
        if (file.length() < MIN_GGUF_HEADER_SIZE) return "Заголовок GGUF неполный."

        val header = runCatching {
            val bytes = ByteArray(MIN_GGUF_HEADER_SIZE.toInt())
            DataInputStream(file.inputStream()).use { it.readFully(bytes) }
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "GGUF") {
                return "Файл не является корректной GGUF-моделью."
            }
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply { position(4) }.let {
                Header(it.int, it.long, it.long)
            }
        }.getOrElse {
            return "Не удалось прочитать заголовок GGUF."
        }

        if (header.version !in MIN_SUPPORTED_VERSION..MAX_SUPPORTED_VERSION) {
            return "Неподдерживаемая версия GGUF: ${header.version}."
        }
        if (header.tensorCount !in 1L..MAX_TENSOR_COUNT) {
            return "GGUF содержит недопустимое количество тензоров."
        }
        if (header.metadataCount !in 1L..MAX_METADATA_COUNT) {
            return "GGUF содержит недопустимое количество метаданных."
        }
        return null
    }
}
