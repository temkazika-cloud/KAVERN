package com.pocketbrain.ai

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.PowerManager

data class DeviceCapabilities(
    val deviceName: String,
    val manufacturer: String,
    val model: String,
    val soc: String,
    val hardware: String,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val memoryClassMb: Int,
    val cpuCores: Int,
    val lowRamDevice: Boolean,
    val lowMemory: Boolean,
    val vulkanAvailable: Boolean,
    val gpuDescription: String,
    val is64Bit: Boolean = true,
    val thermalStatus: Int = 0
)

object DeviceDetector {
    fun detect(context: Context): DeviceCapabilities {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager?.currentThermalStatus ?: 0
        } else 0
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)

        val manufacturer = Build.MANUFACTURER.orEmpty()
        val model = Build.MODEL.orEmpty()
        val hardware = Build.HARDWARE.orEmpty()
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.orEmpty().ifBlank { hardware }
        } else {
            hardware
        }
        val vulkan = context.packageManager.hasSystemFeature(
            PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL
        )
        val gpu = when {
            hardware.contains("qcom", ignoreCase = true) ||
                soc.startsWith("SM", ignoreCase = true) -> "Qualcomm Adreno (модель требует проверки)"
            hardware.contains("exynos", ignoreCase = true) ||
                hardware.contains("mt", ignoreCase = true) -> "GPU производителя SoC (модель не определена)"
            else -> "GPU не определён автоматически"
        }

        return DeviceCapabilities(
            deviceName = listOf(manufacturer, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Android" },
            manufacturer = manufacturer,
            model = model,
            soc = soc,
            hardware = hardware,
            totalRamMb = memory.totalMem / MB,
            availableRamMb = memory.availMem / MB,
            memoryClassMb = manager.memoryClass,
            cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            lowRamDevice = manager.isLowRamDevice,
            lowMemory = memory.lowMemory,
            vulkanAvailable = vulkan,
            gpuDescription = gpu,
            is64Bit = Process.is64Bit(),
            thermalStatus = thermalStatus
        )
    }

    private const val MB = 1024L * 1024L
}
