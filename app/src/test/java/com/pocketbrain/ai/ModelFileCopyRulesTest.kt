package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelFileCopyRulesTest {
    @Test
    fun acceptsInputExactlyAtLimit() {
        val input = ByteArray(1024) { it.toByte() }
        val output = java.io.ByteArrayOutputStream()
        val copied = ModelFileCopyRules.copy(input.inputStream(), output, 1024L)
        assertEquals(1024L, copied)
        assertTrue(input.contentEquals(output.toByteArray()))
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsInputLargerThanLimit() {
        ModelFileCopyRules.copy(ByteArray(1025).inputStream(), java.io.ByteArrayOutputStream(), 1024L)
    }

    @Test
    fun cancellationDuringReadStopsBeforeWritingReturnedChunk() {
        var cancelled = false
        val input = object : java.io.ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val count = super.read(buffer, offset, length)
                if (count > 0) cancelled = true
                return count
            }
        }
        val output = java.io.ByteArrayOutputStream()
        val error = runCatching {
            ModelFileCopyRules.copy(input, output, 8L, bufferSize = 2) { cancelled }
        }.exceptionOrNull()

        assertTrue(error is java.util.concurrent.CancellationException)
        assertEquals(0, output.size())
    }

    @Test
    fun supportsLongMaxLimitWithoutOverflow() {
        val input = byteArrayOf(1, 2, 3)
        val output = java.io.ByteArrayOutputStream()
        val copied = ModelFileCopyRules.copy(input.inputStream(), output, Long.MAX_VALUE, bufferSize = 2)
        assertEquals(3L, copied)
        assertTrue(input.contentEquals(output.toByteArray()))
    }

    @Test
    fun acceptsEmptyInput() {
        assertEquals(0L, ModelFileCopyRules.copy(ByteArray(0).inputStream(), java.io.ByteArrayOutputStream(), 1L))
    }

    @Test(expected = java.util.concurrent.CancellationException::class)
    fun stopsWhenCancellationIsRequested() {
        ModelFileCopyRules.copy(ByteArray(1024).inputStream(), java.io.ByteArrayOutputStream(), 2048L) { true }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveLimit() {
        ModelFileCopyRules.copy(ByteArray(0).inputStream(), java.io.ByteArrayOutputStream(), 0L)
    }
}
