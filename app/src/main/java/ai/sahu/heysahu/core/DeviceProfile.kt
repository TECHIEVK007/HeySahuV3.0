package ai.sahu.heysahu.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build

enum class BrainTier { FULL_LOCAL, HYBRID, COMMAND_ONLY }

data class DeviceProfile(
    val totalRamBytes: Long,
    val abi: String,
    val is64Bit: Boolean,
    val androidRelease: String,
    val sdkInt: Int,
    val manufacturer: String,
    val model: String,
) {
    val tier: BrainTier get() = tierFor(totalRamBytes, is64Bit)
    val totalRamGb: Double get() = totalRamBytes / GB.toDouble()

    companion object {
        private const val GB = 1024L * 1024 * 1024
        // Tier thresholds. totalMem reports a bit under the marketed size (an "8 GB" phone shows ~7.3).
        const val FULL_LOCAL_MIN_RAM = 7 * GB
        const val HYBRID_MIN_RAM = 3 * GB

        fun tierFor(totalRamBytes: Long, is64Bit: Boolean): BrainTier = when {
            // 32-bit userspace can't map a useful local model.
            is64Bit && totalRamBytes >= FULL_LOCAL_MIN_RAM -> BrainTier.FULL_LOCAL
            totalRamBytes >= HYBRID_MIN_RAM -> BrainTier.HYBRID
            else -> BrainTier.COMMAND_ONLY
        }

        fun read(context: Context): DeviceProfile {
            val mem = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(mem)
            return DeviceProfile(
                totalRamBytes = mem.totalMem,
                abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
                is64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty(),
                androidRelease = Build.VERSION.RELEASE,
                sdkInt = Build.VERSION.SDK_INT,
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
            )
        }
    }
}
