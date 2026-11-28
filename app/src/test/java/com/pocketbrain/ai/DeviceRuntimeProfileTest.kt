package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceRuntimeProfileTest {
    @Test
    fun lowRamDevicesUseConservativeLimits() {
        val profile = DeviceRuntimeProfile.select(128, 2048L, 8, true)
        assertEquals("ЭКОНОМ", profile.name)
        assertEquals(512, profile.maxPromptTokens)
        assertEquals(64, profile.maxOutputTokens)
        assertEquals(2, profile.threads)
        assertEquals(64, profile.microBatchTokens)
    }

    @Test
    fun thirtyTwoBitRuntimeUsesConservativeLimitsEvenOnHighRamDevices() {
        val profile = DeviceRuntimeProfile.select(512, 8192L, 8, false, is64Bit = false)
        assertEquals("32-BIT ЭКОНОМ", profile.name)
        assertEquals(512, profile.maxPromptTokens)
        assertEquals(64, profile.maxOutputTokens)
        assertEquals(0, profile.gpuLayerTarget)
    }

    @Test
    fun midRangeDevicesUseBalancedLimits() {
        val profile = DeviceRuntimeProfile.select(256, 4096L, 8, false)
        assertEquals("СБАЛАНСИРОВАННЫЙ", profile.name)
        assertEquals(1024, profile.maxPromptTokens)
        assertEquals(160, profile.maxOutputTokens)
        assertEquals(16, profile.gpuLayerTarget)
    }

    @Test
    fun highMemoryDevicesCanUseMoreCpuAndContext() {
        val profile = DeviceRuntimeProfile.select(512, 8192L, 8, false)
        assertEquals("ПРОИЗВОДИТЕЛЬНЫЙ • THERMAL-SAFE", profile.name)
        assertEquals(1280, profile.maxPromptTokens)
        assertEquals(192, profile.maxOutputTokens)
        assertEquals(24, profile.gpuLayerTarget)
        assertEquals(256, profile.microBatchTokens)
    }

    @Test
    fun fourBModelIsNotMistakenForEightBByOverlappingFileSize() {
        val profile = DeviceRuntimeProfile.select(
            512, 8192L, 8, false, availableMemoryMb = 6200L, modelSizeMb = 3282L,
            modelFileName = "Qwen3-4B-Q4_K_M.gguf"
        )
        assertEquals("4B • RAM-BALANCED", profile.name)
        assertEquals(1024, profile.maxPromptTokens)
        assertEquals(false, profile.singlePass)
    }

    @Test
    fun decimalAndLargerParameterNamesAreNotMistakenForEightB() {
        val decimalModel = DeviceRuntimeProfile.select(
            512, 8192L, 8, false, availableMemoryMb = 6200L,
            modelSizeMb = 800L, modelFileName = "Qwen3-0.8B-Q4_K_M.gguf"
        )
        val largerModel = DeviceRuntimeProfile.select(
            512, 8192L, 8, false, availableMemoryMb = 6200L,
            modelSizeMb = 10_000L, modelFileName = "Qwen3-18B-Q2_K.gguf"
        )

        assertEquals(false, decimalModel.singlePass)
        assertEquals(false, largerModel.singlePass)
        assertEquals(false, decimalModel.name.startsWith("8B •"))
        assertEquals(false, largerModel.name.startsWith("8B •"))
    }

    @Test
    fun eightBQ2UsesSafeProfileAtItsMemoryThreshold() {
        val profile = DeviceRuntimeProfile.select(
            512, 8192L, 8, false, availableMemoryMb = 5500L, modelSizeMb = 3282L,
            modelFileName = "Qwen3-8B-Q2_K.gguf"
        )
        assertEquals("8B • CPU-SAFE", profile.name)
        assertEquals(true, profile.singlePass)
        assertEquals(256, profile.maxPromptTokens)
        assertEquals(128, profile.maxOutputTokens)
        assertEquals(2, profile.threads)
        assertEquals(0, profile.gpuLayerTarget)
        assertEquals(32, profile.microBatchTokens)
    }

    @Test
    fun eightBQ3UsesHigherProfileWhenMoreMemoryIsAvailable() {
        val profile = DeviceRuntimeProfile.select(
            512, 8192L, 8, false, availableMemoryMb = 6200L, modelSizeMb = 3770L,
            modelFileName = "Qwen3-8B-Q3_K_S.gguf"
        )
        assertEquals("8B • CPU-STABLE", profile.name)
        assertEquals(true, profile.singlePass)
        assertEquals(256, profile.maxPromptTokens)
        assertEquals(256, profile.maxOutputTokens)
        assertEquals(2, profile.threads)
        assertEquals(0, profile.gpuLayerTarget)
        assertEquals(32, profile.microBatchTokens)
    }

    @Test
    fun largeModelsUseReducedContextAndThreadBudget() {
        val profile = DeviceRuntimeProfile.select(
            512, 12288L, 8, false, availableMemoryMb = 1800L, modelSizeMb = 6200L
        )
        assertEquals("БОЛЬШАЯ МОДЕЛЬ • RAM-SAFE", profile.name)
        assertEquals(512, profile.maxPromptTokens)
        assertEquals(96, profile.maxOutputTokens)
        assertEquals(3, profile.threads)
    }

    @Test
    fun criticalThermalStateReducesEveryExpensiveRuntimeBudget() {
        val profile = DeviceRuntimeProfile.select(
            512, 8192L, 8, false, availableMemoryMb = 6200L,
            modelFileName = "Qwen3-8B-Q3_K_S.gguf", thermalStatus = 4
        )
        assertEquals(256, profile.maxPromptTokens)
        assertEquals(48, profile.maxOutputTokens)
        assertEquals(1, profile.threads)
        assertEquals(0, profile.gpuLayerTarget)
        assertEquals(32, profile.microBatchTokens)
    }

    @Test
    fun severeThermalStateUsesCoolingProfile() {
        val profile = DeviceRuntimeProfile.select(512, 8192L, 8, false, thermalStatus = 3)
        assertEquals(512, profile.maxPromptTokens)
        assertEquals(64, profile.maxOutputTokens)
        assertEquals(2, profile.threads)
        assertEquals(8, profile.gpuLayerTarget)
    }

    @Test
    fun memoryPressureReducesFourBModelBudget() {
        val profile = DeviceRuntimeProfile.select(
            512, 8192L, 8, false, availableMemoryMb = 1100L, modelSizeMb = 2500L
        )
        assertEquals("4B • RAM-BALANCED", profile.name)
        assertEquals(384, profile.maxPromptTokens)
        assertEquals(96, profile.maxOutputTokens)
        assertEquals(2, profile.threads)
        assertEquals(64, profile.microBatchTokens)
    }

    @Test
    fun threadCountNeverExceedsAvailableCores() {
        val profile = DeviceRuntimeProfile.select(512, 8192L, 2, false)
        assertEquals(2, profile.threads)
    }

    @Test
    fun lowAvailableMemoryForcesConservativeProfile() {
        val profile = DeviceRuntimeProfile.select(512, 8192L, 8, false, availableMemoryMb = 512L)
        assertEquals("ЭКОНОМ", profile.name)
        assertEquals(2, profile.threads)
    }

    @Test
    fun androidLowMemorySignalForcesConservativeProfile() {
        val profile = DeviceRuntimeProfile.select(
            512, 8192L, 8, false, availableMemoryMb = 4096L, isMemoryLow = true
        )
        assertEquals("ЭКОНОМ", profile.name)
    }
}
