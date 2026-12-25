package com.example.moonvm.backend

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import com.example.moonvm.model.VmConfig
import java.io.File

/**
 * Probes the real Android host environment for native self-hosted QEMU JNI libraries,
 * firmware blobs, ABI support, RAM, CPU cores, and app-private storage.
 *
 * Play Policy Note: MoonVM never dynamically downloads executable binaries (DCL) at runtime.
 * Prebuilt QEMU shared libraries (e.g., libqemu-system-aarch64.so, libqemu-img.so) must be
 * packaged inside app/src/main/jniLibs/arm64-v8a/ at build time to enable native execution.
 */
object NativeQemuRuntimeProbe {

    private val EXPECTED_QEMU_AARCH64 = listOf("libqemu-system-aarch64.so", "libqemu_aarch64.so")
    private val EXPECTED_QEMU_X8664 = listOf("libqemu-system-x86_64.so", "libqemu_x86_64.so")
    private val EXPECTED_QEMU_IMG = listOf("libqemu-img.so", "libqemu_img.so")

    fun probe(context: Context): NativeRuntimeReport {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val primaryAbi = abis.firstOrNull() ?: "unknown"
        val isArm64 = abis.any { it.equals("arm64-v8a", ignoreCase = true) }
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val memInfo = ActivityManager.MemoryInfo()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.getMemoryInfo(memInfo)

        val storageRoot = context.filesDir
        val statFs = runCatching { StatFs(storageRoot.absolutePath) }.getOrNull()
        val freeBytes = statFs?.availableBytes ?: storageRoot.usableSpace
        val totalBytes = statFs?.totalBytes ?: storageRoot.totalSpace

        val libDirPath = context.applicationInfo.nativeLibraryDir ?: ""
        val libDir = File(libDirPath)
        val libFiles = if (libDir.exists() && libDir.isDirectory) {
            libDir.listFiles()?.map { it.name }.orEmpty()
        } else {
            emptyList()
        }

        val qemuLibs = libFiles.filter { it.contains("qemu", ignoreCase = true) }
        val hasAarch64 = libFiles.any { it in EXPECTED_QEMU_AARCH64 }
        val hasX8664 = libFiles.any { it in EXPECTED_QEMU_X8664 }
        val hasImg = libFiles.any { it in EXPECTED_QEMU_IMG }

        val firmwareDir = File(context.filesDir, "moonvm/firmware")
        val hasUefiArm64 = listOf(
            File(firmwareDir, "edk2-aarch64-code.fd"),
            File(firmwareDir, "AAVMF_CODE.fd"),
            File(firmwareDir, "QEMU_EFI.fd")
        ).any { it.exists() && it.length() > 0L }

        val hasUefiX86 = listOf(
            File(firmwareDir, "edk2-x86_64-code.fd"),
            File(firmwareDir, "OVMF_CODE.fd")
        ).any { it.exists() && it.length() > 0L }

        val kvmAccessible = runCatching {
            val kvm = File("/dev/kvm")
            kvm.exists() && kvm.canRead() && kvm.canWrite()
        }.getOrDefault(false)

        val missing = mutableListOf<String>()
        if (!hasAarch64 && !hasX8664) {
            missing += "Bundled QEMU JNI binary (jniLibs/$primaryAbi/libqemu-system-aarch64.so or libqemu-system-x86_64.so)"
        }
        if (!hasImg) {
            missing += "Bundled qemu-img library (jniLibs/$primaryAbi/libqemu-img.so)"
        }
        if (!hasUefiArm64 && !hasUefiX86) {
            missing += "UEFI firmware (edk2-aarch64-code.fd / OVMF_CODE.fd) in app storage or APK assets"
        }

        val note = if (hasAarch64 || hasX8664) {
            "Native QEMU shared library detected in APK nativeLibraryDir." +
                if (!kvmAccessible) " /dev/kvm is not accessible on this Android build; TCG multi-thread emulation will be used." else ""
        } else {
            "No native libqemu*.so binaries are bundled in this build yet. " +
                "Per Play policy, MoonVM does not download executable binaries at runtime. " +
                "Use the optional Termux backend or External Linux SSH host to boot real QEMU VMs until prebuilt arm64-v8a QEMU JNI libraries are added at build time."
        }

        return NativeRuntimeReport(
            primaryAbi = primaryAbi,
            supportedAbis = abis,
            isArm64Device = isArm64,
            cpuCores = cpuCores,
            totalRamBytes = memInfo.totalMem,
            availableRamBytes = memInfo.availMem,
            appStorageFreeBytes = freeBytes,
            appStorageTotalBytes = totalBytes,
            nativeLibDir = libDirPath,
            qemuAarch64LibFound = hasAarch64,
            qemuX8664LibFound = hasX8664,
            qemuImgLibFound = hasImg,
            uefiAarch64FirmwareFound = hasUefiArm64,
            uefiX8664FirmwareFound = hasUefiX86,
            kvmAccessible = kvmAccessible,
            bundledLibCount = libFiles.size,
            detectedQemuLibs = qemuLibs,
            missingRequirements = missing,
            integrationNote = note
        )
    }

    /**
     * Honest Native Android backend implementation. Never fakes RUNNING/DESKTOP_READY.
     */
    fun createNativeBackend(context: Context): VmExecutionBackend = object : VmExecutionBackend {
        override val type: BackendType = BackendType.NATIVE_ANDROID
        override val displayName: String = "Native Android Backend (Self-Hosted)"

        override fun probeAvailability(): VmBackendStatus {
            val report = probe(context)
            return VmBackendStatus(
                backend = BackendType.NATIVE_ANDROID,
                available = report.nativeQemuAvailable,
                statusCode = report.readinessLabel,
                summary = if (report.nativeQemuAvailable) {
                    "Native QEMU library found (${report.detectedQemuLibs.joinToString(", ")})"
                } else {
                    "Native QEMU JNI runtime not packaged in APK (app-private image/VM storage is ready)"
                },
                requiresUserAction = !report.nativeQemuAvailable,
                details = report.missingRequirements
            )
        }

        override fun describeLaunchStrategy(vm: VmConfig): String {
            val report = probe(context)
            return if (report.nativeQemuAvailable) {
                val accel = if (report.kvmAccessible) "KVM" else "TCG multi-thread"
                "Native libqemu (${vm.architecture}, $accel, ${vm.ramMb} MB RAM)"
            } else {
                "Blocked: native libqemu*.so missing from APK — switch to optional Termux or External Linux host for live QEMU boot"
            }
        }
    }

    /**
     * Summary of the expected Debian 12 Bookworm desktop software suite and honest TCG compatibility notes.
     */
    object DebianSuiteSpec {
        val coreMandatoryPackages = listOf(
            "xfce4", "xfce4-session", "xfce4-panel", "xfdesktop4", "xfwm4",
            "xfce4-settings", "xfce4-appfinder", "xfce4-terminal", "xfce4-taskmanager",
            "thunar", "thunar-archive-plugin", "mousepad", "engrampa", "galculator",
            "ristretto", "dbus-x11", "xorg", "xinit", "lightdm", "lightdm-gtk-greeter",
            "xdg-utils", "xdg-user-dirs", "desktop-base", "pulseaudio", "pavucontrol",
            "alsa-utils", "chromium", "libreoffice-writer", "libreoffice-calc",
            "libreoffice-impress", "gimp", "imagemagick", "ffmpeg"
        )

        val optionalPackages = listOf(
            "flatpak", "bubblewrap", "xdg-desktop-portal", "zenity",
            "wine", "wine64", "wine64-preloader", "fonts-wine",
            "papirus-icon-theme", "p7zip-full", "unrar-free", "cabextract", "icoutils",
            "neofetch", "ripgrep", "jq", "htop", "tmux"
        )

        const val soberCompatibilityNote =
            "Sober (Flatpak) requires hardware Vulkan/GPU acceleration and x86_64/compatible host support. " +
                "Under software TCG emulation on Android without Vulkan passthrough, Sober is marked INCOMPATIBLE / UNSUPPORTED " +
                "and is never auto-installed as a blocking requirement."
    }
}
