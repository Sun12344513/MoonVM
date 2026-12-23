package com.example.moonvm.localapi

enum class OsFamily(val label: String) {
    LINUX("Linux"),
    WINDOWS("Windows")
}

data class OsCatalogEntry(
    val id: String,
    val name: String,
    val family: OsFamily,
    val version: String,
    val architecture: String,
    val isoFilename: String,
    val officialIsoUrl: String?,
    val sha256: String? = null,
    val minRamMb: Int,
    val recommendedRamMb: Int,
    val minDiskGb: Int,
    val firmware: String = "UEFI",
    val requiresUserSuppliedIso: Boolean = false,
    val installNote: String,
    val supportsUnattended: Boolean = false
)

/**
 * Curated official operating system distribution catalog.
 * Only official HTTPS vendor URLs are included. Windows 10/11 require user-supplied
 * ISOs due to Microsoft licensing/EULA download gating.
 */
object OsCatalog {
    val entries: List<OsCatalogEntry> = listOf(
        OsCatalogEntry(
            id = "debian-12-arm64",
            name = "Debian 12 (Bookworm)",
            family = OsFamily.LINUX,
            version = "12",
            architecture = "aarch64",
            isoFilename = "debian-12-arm64-netinst.iso",
            officialIsoUrl = "https://cdimage.debian.org/debian-cd/current/arm64/iso-cd/debian-12.10.0-arm64-netinst.iso",
            minRamMb = 512,
            recommendedRamMb = 1024,
            minDiskGb = 12,
            firmware = "UEFI",
            installNote = "Official Debian ARM64 netinst image. Runs smoothly on Android ARM64 via TCG."
        ),
        OsCatalogEntry(
            id = "debian-13-arm64",
            name = "Debian 13 (Trixie)",
            family = OsFamily.LINUX,
            version = "13",
            architecture = "aarch64",
            isoFilename = "debian-13-arm64-netinst.iso",
            officialIsoUrl = "https://cdimage.debian.org/cdimage/weekly-builds/arm64/iso-cd/debian-testing-arm64-netinst.iso",
            minRamMb = 512,
            recommendedRamMb = 1024,
            minDiskGb = 12,
            firmware = "UEFI",
            installNote = "Rolling testing ARM64 installer. Interactive installer shown inside Remote Display."
        ),
        OsCatalogEntry(
            id = "ubuntu-2404-server-arm64",
            name = "Ubuntu Server 24.04 LTS",
            family = OsFamily.LINUX,
            version = "24.04",
            architecture = "aarch64",
            isoFilename = "ubuntu-24.04-live-server-arm64.iso",
            officialIsoUrl = "https://cdimage.ubuntu.com/releases/24.04/release/ubuntu-24.04.2-live-server-arm64.iso",
            minRamMb = 1024,
            recommendedRamMb = 2048,
            minDiskGb = 16,
            firmware = "UEFI",
            installNote = "Lightweight ARM64 server LTS. Supports cloud-init / interactive Subiquity install."
        ),
        OsCatalogEntry(
            id = "ubuntu-2404-desktop-x64",
            name = "Ubuntu Desktop 24.04 LTS",
            family = OsFamily.LINUX,
            version = "24.04",
            architecture = "x86_64",
            isoFilename = "ubuntu-24.04-desktop-amd64.iso",
            officialIsoUrl = "https://releases.ubuntu.com/24.04/ubuntu-24.04.2-desktop-amd64.iso",
            minRamMb = 2048,
            recommendedRamMb = 4096,
            minDiskGb = 25,
            firmware = "UEFI",
            installNote = "x86_64 emulated via TCG on ARM64 phones (slow). Recommended for high-RAM devices or x86_64 hosts."
        ),
        OsCatalogEntry(
            id = "alpine-321-arm64",
            name = "Alpine Linux 3.21",
            family = OsFamily.LINUX,
            version = "3.21",
            architecture = "aarch64",
            isoFilename = "alpine-virt-3.21.3-aarch64.iso",
            officialIsoUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/aarch64/alpine-virt-3.21.3-aarch64.iso",
            minRamMb = 256,
            recommendedRamMb = 512,
            minDiskGb = 4,
            firmware = "UEFI",
            installNote = "Ultra-fast ~70 MB image. Ideal for low-RAM Android devices and instant testing."
        ),
        OsCatalogEntry(
            id = "fedora-41-arm64",
            name = "Fedora Server 41",
            family = OsFamily.LINUX,
            version = "41",
            architecture = "aarch64",
            isoFilename = "Fedora-Server-dvd-aarch64-41.iso",
            officialIsoUrl = "https://download.fedoraproject.org/pub/fedora/linux/releases/41/Server/aarch64/iso/Fedora-Server-dvd-aarch64-41-1.4.iso",
            minRamMb = 1024,
            recommendedRamMb = 2048,
            minDiskGb = 20,
            firmware = "UEFI",
            installNote = "Official Fedora ARM64 server installer."
        ),
        OsCatalogEntry(
            id = "arch-linux-x64",
            name = "Arch Linux (Latest)",
            family = OsFamily.LINUX,
            version = "Rolling",
            architecture = "x86_64",
            isoFilename = "archlinux-x86_64.iso",
            officialIsoUrl = "https://geo.mirror.pkgbuild.com/iso/latest/archlinux-x86_64.iso",
            minRamMb = 512,
            recommendedRamMb = 1536,
            minDiskGb = 12,
            firmware = "UEFI",
            installNote = "Runs under qemu-system-x86_64 TCG emulation on ARM64 devices."
        ),
        OsCatalogEntry(
            id = "kali-linux-arm64",
            name = "Kali Linux Installer",
            family = OsFamily.LINUX,
            version = "2024.4",
            architecture = "aarch64",
            isoFilename = "kali-linux-2024.4-installer-arm64.iso",
            officialIsoUrl = "https://cdimage.kali.org/kali-2024.4/kali-linux-2024.4-installer-arm64.iso",
            minRamMb = 1536,
            recommendedRamMb = 2048,
            minDiskGb = 24,
            firmware = "UEFI",
            installNote = "Official Kali ARM64 installer for authorized security research."
        ),
        OsCatalogEntry(
            id = "windows-10-x64",
            name = "Windows 10 (64-bit)",
            family = OsFamily.WINDOWS,
            version = "22H2",
            architecture = "x86_64",
            isoFilename = "Win10_x64.iso",
            officialIsoUrl = null,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            minDiskGb = 40,
            firmware = "UEFI",
            requiresUserSuppliedIso = true,
            installNote = "Requires user-supplied official Microsoft ISO (import via SAF or URL). Slow under TCG on mobile."
        ),
        OsCatalogEntry(
            id = "windows-11-arm64",
            name = "Windows 11 (ARM64)",
            family = OsFamily.WINDOWS,
            version = "24H2",
            architecture = "aarch64",
            isoFilename = "Win11_ARM64.iso",
            officialIsoUrl = null,
            minRamMb = 4096,
            recommendedRamMb = 6144,
            minDiskGb = 64,
            firmware = "UEFI",
            requiresUserSuppliedIso = true,
            installNote = "Requires user-supplied official Microsoft ARM64 ISO. Requires >=4 GB free RAM & UEFI."
        )
    )

    fun compatibleWith(hostArch: String, includeSlowEmulation: Boolean = true): List<OsCatalogEntry> {
        val isArmHost = hostArch.lowercase().contains("arm") || hostArch.lowercase().contains("aarch64")
        return entries.filter { entry ->
            if (includeSlowEmulation) true
            else if (isArmHost) entry.architecture == "aarch64"
            else entry.architecture == "x86_64"
        }
    }
}
