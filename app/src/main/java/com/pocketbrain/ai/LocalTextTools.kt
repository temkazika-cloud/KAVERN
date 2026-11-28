package com.pocketbrain.ai

import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

/** Small deterministic text utilities. No filesystem, network, or code execution. */
internal object LocalTextTools {
    data class Result(val output: String)

    private enum class Operation { SHA256, BASE64_ENCODE, BASE64_DECODE, TEXT_STATS }

    fun supports(input: String): Boolean = operation(input) != null

    fun execute(input: String): Result? {
        val operation = operation(input) ?: return null
        val payload = input.substringAfter(':', "").trim()
        if (payload.isEmpty()) return Result("Укажи текст после команды.")
        return try {
            val output = when (operation) {
                Operation.SHA256 -> sha256(payload)
                Operation.BASE64_ENCODE -> Base64.getEncoder().encodeToString(payload.toByteArray(StandardCharsets.UTF_8))
                Operation.BASE64_DECODE -> decodeBase64(payload)
                Operation.TEXT_STATS -> {
                    val words = Regex("\\S+").findAll(payload).count()
                    "Символов: ${payload.length}; символов без пробелов: ${payload.count { !it.isWhitespace() }}; слов: $words; строк: ${payload.lines().size}."
                }
            }
            Result(output)
        } catch (_: IllegalArgumentException) {
            Result("Некорректные данные Base64.")
        } catch (_: Exception) {
            Result("Не удалось обработать текст.")
        }
    }

    private fun operation(input: String): Operation? {
        val command = input.substringBefore(':').trim().lowercase()
        return when (command) {
            "sha256", "хэш sha256", "хеш sha256" -> Operation.SHA256
            "base64 encode", "base64 кодировать", "base64 закодировать" -> Operation.BASE64_ENCODE
            "base64 decode", "base64 декодировать", "base64 раскодировать" -> Operation.BASE64_DECODE
            "статистика текста", "text stats" -> Operation.TEXT_STATS
            else -> null
        }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun decodeBase64(value: String): String {
        val bytes = Base64.getDecoder().decode(value)
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    }
}
