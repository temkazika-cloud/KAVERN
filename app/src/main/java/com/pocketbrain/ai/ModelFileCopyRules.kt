package com.pocketbrain.ai

import java.io.InputStream
import java.io.OutputStream

internal object ModelFileCopyRules {
    fun copy(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long,
        bufferSize: Int = 256 * 1024,
        isCancelled: () -> Boolean = { false }
    ): Long {
        require(maxBytes > 0L) { "Лимит копирования должен быть положительным." }
        require(bufferSize > 0) { "Размер буфера должен быть положительным." }
        val buffer = ByteArray(bufferSize)
        var copied = 0L
        while (true) {
            if (isCancelled()) throw java.util.concurrent.CancellationException("Копирование модели отменено.")
            val remaining = maxBytes - copied
            val readLength = if (remaining >= buffer.size.toLong()) buffer.size else (remaining + 1L).toInt()
            val count = input.read(buffer, 0, readLength)
            if (count < 0) break
            // A blocking read may return after cancellation was requested. Check
            // again before writing that newly-read chunk to the staged output.
            if (isCancelled()) throw java.util.concurrent.CancellationException("Копирование модели отменено.")
            if (count.toLong() > remaining) {
                throw IllegalStateException("Файл превышает безопасный лимит копирования.")
            }
            output.write(buffer, 0, count)
            copied += count
        }
        return copied
    }
}
