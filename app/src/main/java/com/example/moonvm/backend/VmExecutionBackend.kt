package com.example.moonvm.backend

import com.example.moonvm.model.VmConfig

/**
 * Execution backends supported by MoonVM.
 * Native Android is the default target; Termux and External Linux remain optional compatibility backends.
 */
enum class BackendType(val label: String, val requiresTermux: Boolean) {
    NATIVE_ANDROID("Native Android (Self-Hosted)", requiresTermux = false),
    TERMUX("Termux (Optional Compatibility)", requiresTermux = true),
    EXTERNAL_LINUX("External Linux / SSH Host", requiresTermux = false)
}

/**
 * Explicit lifecycle states for the Debian 12 Bookworm Desktop direct-boot pipeline.
 * Never jump to RUNNING or DESKTOP_READY unless the real runtime and verification gate pass.
 */
enum class DebianPrepState(val label: String, val isReady: Boolean = false) {
    NOT_INSTALLED("Not Installed"),
    DOWNLOADING("Downloading Image"),
    VERIFYING("Verifying Checksum"),
    PREPARING("Preparing Overlay & Cloud-Init"),
    BOOTING("Booting VM"),
    RUNNING("Running"),
    DESKTOP_READY("Desktop Ready", isReady = true),
    DEGRADED("Degraded (Optional Apps Missing)"),
    ERROR("Error");

    companion object {
        fun fromRaw(raw: String?): DebianPrepState {
            val norm = raw?.trim()?.uppercase().orEmpty()
            return when {
                norm == "DESKTOP_READY" || norm == "READY" -> DESKTOP_READY
                norm == "DEGRADED" -> DEGRADED
                norm == "RUNNING" -> RUNNING
                norm == "BOOTING" || norm == "STARTING" -> BOOTING
                norm == "PREPARING" || norm == "PREPARING_FIRST_BOOT" || norm == "INSTALLING" -> PREPARING
                norm == "VERIFYING" -> VERIFYING
                norm == "DOWNLOADING" -> DOWNLOADING
                norm.contains("ERROR") || norm.contains("FAIL") || norm.contains("MISSING") -> ERROR
                else -> NOT_INSTALLED
            }
        }
    }
}

/**
 * Real device inspection result for the native self-hosted QEMU runtime.
 */
data class NativeRuntimeReport(
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val isArm64Device: Boolean,
    val cpuCores: Int,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val appStorageFreeBytes: Long,
    val appStorageTotalBytes: Long,
    val nativeLibDir: String,
    val qemuAarch64LibFound: Boolean,
    val qemuX8664LibFound: Boolean,
    val qemuImgLibFound: Boolean,
    val uefiAarch64FirmwareFound: Boolean,
    val uefiX8664FirmwareFound: Boolean,
    val kvmAccessible: Boolean,
    val bundledLibCount: Int,
    val detectedQemuLibs: List<String>,
    val missingRequirements: List<String>,
    val integrationNote: String
) {
    val nativeQemuAvailable: Boolean
        get() = qemuAarch64LibFound || qemuX8664LibFound

    val readinessLabel: String
        get() = when {
            nativeQemuAvailable && qemuImgLibFound -> "NATIVE_READY"
            nativeQemuAvailable -> "NATIVE_PARTIAL"
            else -> "NATIVE_RUNTIME_MISSING"
        }
}

data class VmBackendStatus(
    val backend: BackendType,
    val available: Boolean,
    val statusCode: String,
    val summary: String,
    val requiresUserAction: Boolean = false,
    val details: List<String> = emptyList()
)

/**
 * Clean abstraction separating Native Android QEMU, optional Termux QEMU, and External Linux SSH hosts.
 * Implementations must report real runtime readiness and never fabricate RUNNING/DESKTOP_READY states.
 */
interface VmExecutionBackend {
    val type: BackendType
    val displayName: String
    fun probeAvailability(): VmBackendStatus
    fun describeLaunchStrategy(vm: VmConfig): String
}
