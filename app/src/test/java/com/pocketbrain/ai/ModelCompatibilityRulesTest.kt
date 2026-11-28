package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCompatibilityRulesTest {
    @Test
    fun thirtyTwoBitAllowsSmallQ4ModelWithSmallerReserve() {
        val size = 430L * ModelCompatibilityRules.BYTES_PER_MB
        assertTrue(ModelCompatibilityRules.validateSize(size, false, 1200L) == null)
    }

    @Test
    fun thirtyTwoBitRejectsLargeModelBeforeLoading() {
        val size = 1280L * ModelCompatibilityRules.BYTES_PER_MB
        assertTrue(ModelCompatibilityRules.validateSize(size, false, 8192L) != null)
    }

    @Test
    fun sixtyFourBitKeepsOneGbForAndroidAndRuntime() {
        val fits = 2500L * ModelCompatibilityRules.BYTES_PER_MB
        val doesNotFit = 2700L * ModelCompatibilityRules.BYTES_PER_MB
        assertTrue(ModelCompatibilityRules.validateSize(fits, true, 4600L) == null)
        assertTrue(ModelCompatibilityRules.validateSize(doesNotFit, true, 4600L) != null)
    }

    @Test
    fun largeModelsAreBlockedWithoutEightGbFreeRam() {
        val sevenB = 4680L * ModelCompatibilityRules.BYTES_PER_MB
        val fourteenB = 4800L * ModelCompatibilityRules.BYTES_PER_MB
        assertTrue(ModelCompatibilityRules.validateSize(sevenB, true, 7000L) != null)
        assertTrue(ModelCompatibilityRules.validateSize(fourteenB, true, 7000L) != null)
        assertTrue(ModelCompatibilityRules.validateSize(sevenB, true, 8192L) == null)
    }

    @Test
    fun compactEightBQuantizationFitsOnlyWithLargeFreeRamReserve() {
        val q2Model = 3282L * ModelCompatibilityRules.BYTES_PER_MB
        assertTrue(ModelCompatibilityRules.validateSize(q2Model, true, 5500L) == null)
        assertTrue(ModelCompatibilityRules.validateSize(q2Model, true, 5000L) != null)
    }

    @Test
    fun safeCopyLimitReservesSystemAndDiskSpace() {
        val expected = (4600L * 80L / 100L - 1024L) * ModelCompatibilityRules.BYTES_PER_MB
        assertEquals(expected, ModelCompatibilityRules.maxSafeModelBytes(4600L, true))
        assertEquals(ModelCompatibilityRules.MAX_32_BIT_MODEL_BYTES,
            ModelCompatibilityRules.maxSafeModelBytes(8192L, false))
    }

    @Test
    fun unknownFileSizeIsNotRejectedBySizePolicy() {
        assertTrue(ModelCompatibilityRules.validateSize(-1L, false, 0L) == null)
    }
}
