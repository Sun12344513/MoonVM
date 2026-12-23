package com.example.moonvm.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AdapterType(val label: String) {
    TERMUX("Android Termux"),
    LINUX("Debian / Ubuntu"),
    DOCKER("Docker")
}

enum class AuthMethod(val label: String) {
    PASSWORD("Password"),
    KEY("SSH Private Key")
}

enum class DiskFormat(val label: String, val qemuFormat: String) {
    QCOW2("QCOW2", "qcow2"),
    RAW("RAW", "raw")
}

enum class FirmwareType(val label: String) {
    BIOS("Legacy BIOS"),
    UEFI("UEFI (OVMF/AAVMF)")
}

enum class NetworkMode(val label: String) {
    USER("User-mode (SLIRP)"),
    BRIDGE("Bridge"),
    TAP("TAP"),
    ISOLATED("Isolated")
}

enum class VmStatus(val label: String) {
    STOPPED("Stopped"),
    RUNNING("Running"),
    PAUSED("Paused"),
    STARTING("Starting"),
    ERROR("Error")
}

enum class VncScaling(val label: String) {
    FIT("Fit Window"),
    ORIGINAL("1:1 Original"),
    STRETCH("Stretch")
}

@Keep
@IgnoreExtraProperties
data class HostProfile(
    @DocumentId val id: String = "",
    val name: String = "",
    val adapter: String = AdapterType.TERMUX.name,
    val address: String = "127.0.0.1",
    val sshPort: Long = 8022L,
    val username: String = "",
    val apiPort: Long = 0L,
    val vncPortBase: Long = 5900L,
    val architecture: String = "aarch64",
    val authMethod: String = AuthMethod.PASSWORD.name,
    val notes: String? = null,
    val storageRoot: String? = null,
    val qemuBinary: String? = null,
    val kvmAvailable: Boolean = false,
    val lastSeenSummary: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun adapterEnum(): AdapterType =
        AdapterType.entries.firstOrNull { it.name == adapter } ?: AdapterType.TERMUX

    fun authMethodEnum(): AuthMethod =
        AuthMethod.entries.firstOrNull { it.name == authMethod } ?: AuthMethod.PASSWORD
}

@Keep
@IgnoreExtraProperties
data class VmConfig(
    @DocumentId val id: String = "",
    val hostId: String = "",
    val name: String = "",
    val osPreset: String = "Debian 12",
    val architecture: String = "aarch64",
    val cpuCores: Long = 2L,
    val ramMb: Long = 1024L,
    val diskPath: String = "~/MoonVM/VirtualDisks/vm.qcow2",
    val diskFormat: String = DiskFormat.QCOW2.name,
    val isoPath: String? = null,
    val bootOrder: String = "dc",
    val firmware: String = FirmwareType.UEFI.name,
    val networkMode: String = NetworkMode.USER.name,
    val portForwards: String? = null,
    val displayAdapter: String = "virtio-gpu-pci",
    val vncPort: Long = 5900L,
    val qmpPort: Long = 4444L,
    val headless: Boolean = false,
    val lowMemoryMode: Boolean = true,
    val audioEnabled: Boolean = false,
    val usbTablet: Boolean = true,
    val status: String = VmStatus.STOPPED.name,
    val notes: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun diskFormatEnum(): DiskFormat =
        DiskFormat.entries.firstOrNull { it.name == diskFormat } ?: DiskFormat.QCOW2

    fun firmwareEnum(): FirmwareType =
        FirmwareType.entries.firstOrNull { it.name == firmware } ?: FirmwareType.UEFI

    fun networkModeEnum(): NetworkMode =
        NetworkMode.entries.firstOrNull { it.name == networkMode } ?: NetworkMode.USER

    fun statusEnum(): VmStatus =
        VmStatus.entries.firstOrNull { it.name == status } ?: VmStatus.STOPPED
}

@Keep
@IgnoreExtraProperties
data class VirtualDisk(
    @DocumentId val id: String = "",
    val hostId: String = "",
    val name: String = "",
    val path: String = "",
    val format: String = DiskFormat.QCOW2.name,
    val capacityGb: Long = 16L,
    val actualBytes: Long = 0L,
    val backingFile: String? = null,
    val attachedVmId: String? = null,
    val health: String = "Healthy",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun formatEnum(): DiskFormat =
        DiskFormat.entries.firstOrNull { it.name == format } ?: DiskFormat.QCOW2
}

@Keep
@IgnoreExtraProperties
data class IsoImage(
    @DocumentId val id: String = "",
    val hostId: String = "",
    val filename: String = "",
    val path: String = "",
    val sizeBytes: Long = 0L,
    val architecture: String = "aarch64",
    val attachedVmId: String? = null,
    val sha256: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VmSnapshot(
    @DocumentId val id: String = "",
    val vmId: String = "",
    val hostId: String? = null,
    val name: String = "",
    val description: String = "",
    val sizeNote: String = "Unknown",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SshBookmark(
    @DocumentId val id: String = "",
    val label: String = "",
    val host: String = "127.0.0.1",
    val port: Long = 8022L,
    val username: String = "",
    val authMethod: String = AuthMethod.PASSWORD.name,
    val timeoutSec: Long = 15L,
    val hostId: String? = null,
    val secretRefId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun authMethodEnum(): AuthMethod =
        AuthMethod.entries.firstOrNull { it.name == authMethod } ?: AuthMethod.PASSWORD
}

@Keep
@IgnoreExtraProperties
data class WorkspacePrefs(
    val setupCompleted: Boolean = false,
    val defaultScaling: String = VncScaling.FIT.name,
    val terminalFontSp: Long = 12L,
    val lowMemoryWarnMb: Long = 768L,
    val logRetentionLines: Long = 2000L,
    val defaultAdapter: String = AdapterType.TERMUX.name,
    val defaultHostId: String? = null,
    val safTreeUri: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun scalingEnum(): VncScaling =
        VncScaling.entries.firstOrNull { it.name == defaultScaling } ?: VncScaling.FIT

    fun adapterEnum(): AdapterType =
        AdapterType.entries.firstOrNull { it.name == defaultAdapter } ?: AdapterType.TERMUX
}

// Runtime UI models
sealed class UiState<out T> {
    data object Loading : UiState<Nothing>()
    data class Success<T>(val data: T) : UiState<T>()
    data class Error(val message: String) : UiState<Nothing>()
}

enum class LogCategory(val label: String) {
    ALL("All"),
    QEMU("QEMU"),
    VM_BOOT("VM Boot"),
    VNC("VNC"),
    SSH("SSH"),
    SFTP("SFTP"),
    FILES("File Ops"),
    SYSTEM("System"),
    SETUP("Install")
}

enum class LogLevel { INFO, WARN, ERROR }

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val category: LogCategory,
    val level: LogLevel,
    val message: String
)

data class HostTelemetry(
    val sourceLabel: String,
    val hostname: String = "N/A",
    val arch: String = "N/A",
    val osVersion: String = "N/A",
    val kernelVersion: String = "N/A",
    val cpuModel: String = "N/A",
    val cpuCores: Int? = null,
    val cpuUsagePct: Float? = null,
    val ramTotalBytes: Long? = null,
    val ramAvailableBytes: Long? = null,
    val storageTotalBytes: Long? = null,
    val storageFreeBytes: Long? = null,
    val netRxBytes: Long? = null,
    val netTxBytes: Long? = null,
    val networkInterfaces: List<String> = emptyList(),
    val qemuVersion: String? = null,
    val qemuBinaryPath: String? = null,
    val qemuMachineTypes: List<String> = emptyList(),
    val qemuAccelerators: List<String> = emptyList(),
    val kvmAvailable: Boolean? = null,
    val hasRoot: Boolean? = null,
    val hasSudo: Boolean? = null,
    val hasSystemd: Boolean? = null,
    val hasDocker: Boolean? = null,
    val storageWritable: Boolean? = null,
    val busyPorts: List<Int> = emptyList(),
    val vncAvailable: Boolean? = null,
    val sshAvailable: Boolean? = null,
    val termuxDetected: Boolean? = null,
    val uptimeText: String? = null,
    val missingDependencies: List<String> = emptyList(),
    val lowMemoryWarning: Boolean = false,
    val collectedAtMs: Long = System.currentTimeMillis()
)

enum class SshSessionMode(val label: String) {
    HOST_SSH("Host SSH"),
    GUEST_SSH("Guest SSH"),
    TROUBLESHOOT("Troubleshooting")
}

data class ManagedProcess(
    val pid: String,
    val name: String,
    val command: String,
    val cpuPct: String = "N/A",
    val memPct: String = "N/A",
    val kind: String = "QEMU"
)

data class FileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val permissions: String = "",
    val safUriString: String? = null,
    val isGuest: Boolean = false
)

enum class TransferStatus { QUEUED, TRANSFERRING, COMPLETED, FAILED, CANCELLED }

data class TransferItem(
    val id: String,
    val filename: String,
    val sourcePath: String,
    val destinationPath: String,
    val direction: String,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val startedAtMs: Long = System.currentTimeMillis(),
    val safUriString: String? = null,
    val status: TransferStatus = TransferStatus.QUEUED,
    val error: String? = null
)

data class DiagnosticCheck(
    val name: String,
    val status: String,
    val detail: String,
    val ok: Boolean
)
