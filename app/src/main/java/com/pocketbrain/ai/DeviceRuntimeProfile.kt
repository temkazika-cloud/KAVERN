package com.pocketbrain.ai

data class DeviceRuntimeProfile(
    val name: String,
    val maxPromptTokens: Int,
    val maxOutputTokens: Int,
    val threads: Int,
    val gpuLayerTarget: Int = 0,
    val microBatchTokens: Int = 128,
    val singlePass: Boolean = false
) {
    companion object {
        fun select(
            memoryClassMb: Int,
            totalMemoryMb: Long,
            availableProcessors: Int,
            isLowRamDevice: Boolean,
            availableMemoryMb: Long = totalMemoryMb,
            isMemoryLow: Boolean = false,
            is64Bit: Boolean = true,
            modelSizeMb: Long = 0L,
            thermalStatus: Int = 0,
            modelFileName: String = ""
        ): DeviceRuntimeProfile {
            val cores = availableProcessors.coerceAtLeast(1)
            val isEightB = Regex("(?<![A-Za-z0-9.])8b(?=$|[-_.])", RegexOption.IGNORE_CASE)
                .containsMatchIn(modelFileName)
            val memoryPressureLimitMb = maxOf(384L, totalMemoryMb / 10L)
            val memoryPressure = isMemoryLow || availableMemoryMb < memoryPressureLimitMb

            val base = when {
                !is64Bit -> DeviceRuntimeProfile(
                    name = "32-BIT ЭКОНОМ",
                    maxPromptTokens = 512,
                    maxOutputTokens = 64,
                    threads = minOf(2, cores),
                    gpuLayerTarget = 0,
                    microBatchTokens = 64
                )

                // Model identity is safer than GGUF size: Q2/Q3 files overlap
                // with the size range of other parameter-count families.
                isEightB -> {
                    val highMemory = availableMemoryMb >= 6200L && !isMemoryLow
                    DeviceRuntimeProfile(
                        name = if (highMemory) "8B • CPU-STABLE" else "8B • CPU-SAFE",
                        // Keep the context and decode budget deliberately small:
                        // model weights dominate memory on 8 GB phones. GPU offload
                        // is disabled because Adreno shares the same physical RAM.
                        maxPromptTokens = 256,
                        maxOutputTokens = when {
                            availableMemoryMb >= 6200L && !isMemoryLow -> 256
                            availableMemoryMb >= 5000L && !isMemoryLow -> 128
                            else -> 64
                        },
                        threads = minOf(2, cores),
                        gpuLayerTarget = 0,
                        microBatchTokens = 32,
                        singlePass = true
                    )
                }

                modelSizeMb in 2000L..3499L -> {
                    val pressured = isLowRamDevice || memoryPressure || availableMemoryMb < 1500L
                    val promptTokens = when {
                        availableMemoryMb < 1200L -> 384
                        availableMemoryMb < 2200L -> 512
                        availableMemoryMb < 3500L -> 768
                        else -> 1024
                    }
                    DeviceRuntimeProfile(
                        name = "4B • RAM-BALANCED",
                        maxPromptTokens = promptTokens,
                        maxOutputTokens = if (pressured) 96 else 128,
                        threads = minOf(if (pressured) 2 else if (availableMemoryMb < 2500L) 3 else 4, cores),
                        gpuLayerTarget = if (availableMemoryMb >= 3500L && !memoryPressure) 16 else 8,
                        microBatchTokens = if (pressured) 64 else 128
                    )
                }

                modelSizeMb >= 4000L -> {
                    val promptTokens = when {
                        availableMemoryMb >= 2500L -> 768
                        availableMemoryMb >= 1200L -> 512
                        else -> 384
                    }
                    DeviceRuntimeProfile(
                        name = "БОЛЬШАЯ МОДЕЛЬ • RAM-SAFE",
                        maxPromptTokens = promptTokens,
                        maxOutputTokens = 96,
                        threads = minOf(if (availableMemoryMb < 1500L || isMemoryLow) 1 else 3, cores),
                        gpuLayerTarget = if (availableMemoryMb >= 2500L && !memoryPressure) 8 else 4,
                        microBatchTokens = 64
                    )
                }

                else -> {
                    val lowMemory = isLowRamDevice ||
                        memoryClassMb < 192 ||
                        totalMemoryMb < 3072L ||
                        memoryPressure

                    when {
                        lowMemory -> DeviceRuntimeProfile(
                            name = "ЭКОНОМ",
                            maxPromptTokens = 512,
                            maxOutputTokens = 64,
                            threads = minOf(2, cores),
                            gpuLayerTarget = 4,
                            microBatchTokens = 64
                        )

                        memoryClassMb < 384 || totalMemoryMb < 6144L -> DeviceRuntimeProfile(
                            name = "СБАЛАНСИРОВАННЫЙ",
                            maxPromptTokens = 1024,
                            maxOutputTokens = 160,
                            threads = minOf(4, cores),
                            gpuLayerTarget = 16,
                            microBatchTokens = 128
                        )

                        else -> DeviceRuntimeProfile(
                            name = "ПРОИЗВОДИТЕЛЬНЫЙ • THERMAL-SAFE",
                            maxPromptTokens = 1280,
                            maxOutputTokens = 192,
                            threads = minOf(4, cores),
                            gpuLayerTarget = 24,
                            microBatchTokens = 256
                        )
                    }
                }
            }
            return applyThermalLimit(base, thermalStatus)
        }

        private fun applyThermalLimit(profile: DeviceRuntimeProfile, thermalStatus: Int): DeviceRuntimeProfile =
            when {
                thermalStatus >= 4 -> profile.copy(
                    name = profile.name + " • CRITICAL-COOL",
                    maxPromptTokens = minOf(profile.maxPromptTokens, 384),
                    maxOutputTokens = minOf(profile.maxOutputTokens, 48),
                    threads = 1,
                    gpuLayerTarget = minOf(profile.gpuLayerTarget, 4),
                    microBatchTokens = minOf(profile.microBatchTokens, 32)
                )
                thermalStatus >= 3 -> profile.copy(
                    name = profile.name + " • COOLING",
                    maxPromptTokens = minOf(profile.maxPromptTokens, 512),
                    maxOutputTokens = minOf(profile.maxOutputTokens, 64),
                    threads = minOf(profile.threads, 2),
                    gpuLayerTarget = minOf(profile.gpuLayerTarget, 8),
                    microBatchTokens = minOf(profile.microBatchTokens, 64)
                )
                thermalStatus >= 2 -> profile.copy(
                    name = profile.name + " • THERMAL-LIMIT",
                    maxPromptTokens = minOf(profile.maxPromptTokens, 768),
                    maxOutputTokens = minOf(profile.maxOutputTokens, 96),
                    threads = minOf(profile.threads, 3),
                    microBatchTokens = minOf(profile.microBatchTokens, 128)
                )
                else -> profile
            }
    }
}
