package com.pocketbrain.ai

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFileRulesTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun acceptsCompleteGgufV3Header() {
        val model = temporaryFolder.newFile("small-model.gguf")
        model.writeBytes(validHeader())

        assertNull(ModelFileRules.validate(model))
    }

    @Test
    fun acceptsUppercaseGgufExtension() {
        val model = temporaryFolder.newFile("small-model.GGUF")
        model.writeBytes(validHeader())

        assertNull(ModelFileRules.validate(model))
    }

    @Test
    fun rejectsUnsupportedExtension() {
        val model = temporaryFolder.newFile("model.bin")
        model.writeBytes(validHeader())

        assertEquals("Поддерживаются только файлы .gguf.", ModelFileRules.validate(model))
    }

    @Test
    fun rejectsMissingFile() {
        val model = File(temporaryFolder.root, "missing.gguf")

        assertEquals("Файл модели не найден.", ModelFileRules.validate(model))
    }

    @Test
    fun rejectsEmptyFile() {
        val model = temporaryFolder.newFile("empty.gguf")

        assertEquals("Файл модели пустой.", ModelFileRules.validate(model))
    }

    @Test
    fun rejectsTruncatedHeader() {
        val model = temporaryFolder.newFile("truncated.gguf")
        model.writeBytes("GGUF".toByteArray(Charsets.US_ASCII))

        assertEquals("Заголовок GGUF неполный.", ModelFileRules.validate(model))
    }

    @Test
    fun rejectsExcessiveTensorCount() {
        val model = temporaryFolder.newFile("too-many-tensors.gguf")
        model.writeBytes(validHeader(tensorCount = 100_001L))

        assertEquals("GGUF содержит недопустимое количество тензоров.", ModelFileRules.validate(model))
    }

    @Test
    fun rejectsExcessiveMetadataCount() {
        val model = temporaryFolder.newFile("too-many-metadata.gguf")
        model.writeBytes(validHeader(metadataCount = 100_001L))

        assertEquals("GGUF содержит недопустимое количество метаданных.", ModelFileRules.validate(model))
    }

    @Test
    fun rejectsZeroTensorCount() {
        val model = temporaryFolder.newFile("empty-tensors.gguf")
        model.writeBytes(validHeader(tensorCount = 0L))

        assertEquals("GGUF содержит недопустимое количество тензоров.", ModelFileRules.validate(model))
    }

    @Test
    fun rejectsUnsupportedHeaderVersion() {
        val model = temporaryFolder.newFile("future-version.gguf")
        model.writeBytes(validHeader(version = 99))

        assertEquals("Неподдерживаемая версия GGUF: 99.", ModelFileRules.validate(model))
    }

    @Test
    fun rejectsFileWithoutGgufMagic() {
        val model = temporaryFolder.newFile("not-a-model.gguf")
        model.writeBytes(validHeader(magic = "TEXT"))

        assertEquals("Файл не является корректной GGUF-моделью.", ModelFileRules.validate(model))
    }

    private fun validHeader(
        version: Int = 3,
        magic: String = "GGUF",
        tensorCount: Long = 1L,
        metadataCount: Long = 1L
    ): ByteArray {
        return ByteBuffer.allocate(24)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put(magic.toByteArray(Charsets.US_ASCII))
            .putInt(version)
            .putLong(tensorCount)
            .putLong(metadataCount)
            .array()
    }
}
