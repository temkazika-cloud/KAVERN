package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {
    private fun device(total: Long, available: Long, is64Bit: Boolean = true) = DeviceCapabilities(
        deviceName = "Test phone",
        manufacturer = "Test",
        model = "Test",
        soc = "Test SoC",
        hardware = "test",
        totalRamMb = total,
        availableRamMb = available,
        memoryClassMb = 256,
        cpuCores = 8,
        lowRamDevice = false,
        lowMemory = false,
        vulkanAvailable = true,
        gpuDescription = "Test GPU",
        is64Bit = is64Bit
    )

    @Test
    fun sixAndEightGbDevicesTargetFourBWhenMemoryAllows() {
        assertEquals("qwen-4b-q4", ModelCatalog.recommend(device(6144L, 4600L)).id)
        assertEquals("qwen-4b-q4", ModelCatalog.recommend(device(8192L, 4600L)).id)
    }

    @Test
    fun twelveGbDeviceCanTargetSevenBWhenEnoughRamIsAvailable() {
        assertEquals("qwen-7b-q4km", ModelCatalog.recommend(device(12288L, 9000L)).id)
    }

    @Test
    fun eightBExperimentalModelsAreSelectedOnlyWhenTheirRamGateIsMet() {
        assertEquals("qwen-4b-q4", ModelCatalog.recommend(device(8192L, 5400L)).id)
        assertEquals("qwen3-8b-q2k", ModelCatalog.recommend(device(8192L, 5500L)).id)
        assertEquals("qwen3-8b-q3ks", ModelCatalog.recommend(device(8192L, 6200L)).id)
    }

    @Test
    fun eightBExperimentalDownloadsAreHiddenBelowTheirMemoryGates() {
        val belowQ2 = ModelCatalog.availableDownloads(device(8192L, 5400L)).map { it.id }
        assertTrue(belowQ2.none { it == "qwen3-8b-q2k" })
        val q2Eligible = ModelCatalog.availableDownloads(device(8192L, 5500L)).map { it.id }
        assertTrue(q2Eligible.contains("qwen3-8b-q2k"))
        assertTrue(q2Eligible.none { it == "qwen3-8b-q3ks" })
        val q3Eligible = ModelCatalog.availableDownloads(device(8192L, 6200L)).map { it.id }
        assertTrue(q3Eligible.contains("qwen3-8b-q3ks"))
    }

    @Test
    fun experimentalFourteenBModelIsAvailableButNeverAutoRecommended() {
        assertEquals("qwen-7b-q4km", ModelCatalog.recommend(device(12288L, 9000L)).id)
        assertEquals("qwen3-14b-iq2xs", ModelCatalog.downloads.last().id)
        assertEquals(14.0f, ModelCatalog.downloads.last().parameterBillions)
    }

    @Test
    fun fourBNeedsAtLeastFourPointFiveGbFreeMemory() {
        assertEquals("qwen-1.7b-q4km", ModelCatalog.recommend(device(8192L, 4400L)).id)
        assertEquals("qwen-4b-q4", ModelCatalog.recommend(device(8192L, 4600L)).id)
    }

    @Test
    fun eightGbPhoneOnlySeesModelsThatFitCurrentFreeRam() {
        val available = ModelCatalog.availableDownloads(device(8192L, 3200L)).map { it.id }
        assertEquals(listOf("qwen-0.6b-q4", "qwen-1.7b-q4km"), available)
    }

    @Test
    fun lowFreeMemoryFallsBackToSmallerModel() {
        assertEquals("qwen-1.7b-q4km", ModelCatalog.recommend(device(8192L, 3200L)).id)
    }

    @Test
    fun thirtyTwoBitProcessStaysOnSmallModelEvenWithLargePhysicalRam() {
        assertEquals("qwen-0.6b-q4", ModelCatalog.recommend(device(12288L, 8192L, false)).id)
    }

    @Test
    fun incompleteIncomingFilesAreNotListedAsInstalledModels() {
        val directory = createTempDir()
        try {
            java.io.File(directory, "incoming-123.gguf").writeBytes(ByteArray(24))
            java.io.File(directory, "model-123.gguf").writeBytes(ByteArray(24))
            assertEquals(listOf("model-123.gguf"), ModelCatalog.installedModelFiles(directory).map { it.name })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun veryLowMemoryUsesSmallestModel() {
        assertEquals("qwen-0.6b-q4", ModelCatalog.recommend(device(3072L, 700L)).id)
    }
}
