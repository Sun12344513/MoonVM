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
    val fallbackIsoUrls: List<String> = emptyList(),
    val isoIndexUrl: String? = null,
    val isoFilenameRegex: String? = null,
    val sha256: String? = null,
    val minRamMb: Int,
    val recommendedRamMb: Int,
    val minDiskGb: Int,
    val firmware: String = "UEFI",
    val requiresUserSuppliedIso: Boolean = false,
    val installNote: String,
    val supportsUnattended: Boolean = false,
    val imageFormat: String = "iso"
)

/**
 * Curated official operating system distribution catalog.
 * Uses direct official HTTPS URLs plus live directory index resolvers so point-release
 * filename bumps (e.g., Debian 12.10 -> 12.13 or Alpine 3.21.x) do not fail with HTTP 404.
 * Windows 10/11 require user-supplied ISOs due to Microsoft licensing/EULA download gating.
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
            officialIsoUrl = "https://cdimage.debian.org/cdimage/archive/12.13.0/arm64/iso-cd/debian-12.13.0-arm64-netinst.iso",
            fallbackIsoUrls = listOf(
                "https://cdimage.debian.org/cdimage/archive/12.12.0/arm64/iso-cd/debian-12.12.0-arm64-netinst.iso",
                "https://cdimage.debian.org/cdimage/archive/12.11.0/arm64/iso-cd/debian-12.11.0-arm64-netinst.iso",
                "https://cdimage.debian.org/cdimage/release/12.11.0/arm64/iso-cd/debian-12.11.0-arm64-netinst.iso",
                "https://cdimage.debian.org/cdimage/archive/12.10.0/arm64/iso-cd/debian-12.10.0-arm64-netinst.iso"
            ),
            isoIndexUrl = "https://cdimage.debian.org/cdimage/archive/",
            isoFilenameRegex = "debian-12\\.[0-9]+\\.[0-9]+-arm64-netinst\\.iso",
            minRamMb = 512,
            recommendedRamMb = 1024,
            minDiskGb = 12,
            firmware = "UEFI",
            installNote = "Official Debian 12 ARM64 netinst (auto-resolved from archive mirrors). Runs smoothly on Android Termux (No Root, No ADB)."
        ),
        OsCatalogEntry(
            id = "debian-13-arm64",
            name = "Debian 13 (Trixie)",
            family = OsFamily.LINUX,
            version = "13",
            architecture = "aarch64",
            isoFilename = "debian-13-arm64-netinst.iso",
            officialIsoUrl = "https://cdimage.debian.org/debian-cd/current/arm64/iso-cd/debian-13.8.0-arm64-netinst.iso",
            isoIndexUrl = "https://cdimage.debian.org/debian-cd/current/arm64/iso-cd/",
            isoFilenameRegex = "debian-13\\.[0-9]+\\.[0-9]+-arm64-netinst\\.iso",
            minRamMb = 512,
            recommendedRamMb = 1024,
            minDiskGb = 12,
            firmware = "UEFI",
            installNote = "Current stable Debian ARM64 netinst. Auto-resolves latest point release from debian-cd/current."
        ),
        OsCatalogEntry(
            id = "alpine-321-arm64",
            name = "Alpine Linux 3.21",
            family = OsFamily.LINUX,
            version = "3.21",
            architecture = "aarch64",
            isoFilename = "alpine-virt-3.21-aarch64.iso",
            officialIsoUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/aarch64/alpine-virt-3.21.3-aarch64.iso",
            isoIndexUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/aarch64/",
            isoFilenameRegex = "alpine-virt-3\\.21\\.[0-9]+-aarch64\\.iso",
            minRamMb = 256,
            recommendedRamMb = 512,
            minDiskGb = 4,
            firmware = "UEFI",
            installNote = "Ultra-fast ~70 MB image. Ideal for low-RAM Android Termux devices (No Root, No ADB)."
        ),
        OsCatalogEntry(
            id = "ubuntu-2404-server-arm64",
            name = "Ubuntu Server 24.04 LTS",
            family = OsFamily.LINUX,
            version = "24.04",
            architecture = "aarch64",
            isoFilename = "ubuntu-24.04-live-server-arm64.iso",
            officialIsoUrl = "https://cdimage.ubuntu.com/releases/24.04/release/ubuntu-24.04.2-live-server-arm64.iso",
            isoIndexUrl = "https://cdimage.ubuntu.com/releases/24.04/release/",
            isoFilenameRegex = "ubuntu-24\\.04(\\.[0-9]+)?-live-server-arm64\\.iso",
            minRamMb = 1024,
            recommendedRamMb = 2048,
            minDiskGb = 16,
            firmware = "UEFI",
            installNote = "Lightweight ARM64 server LTS. Auto-resolves latest 24.04.x ISO from cdimage.ubuntu.com."
        ),
        OsCatalogEntry(
            id = "ubuntu-2404-desktop-x64",
            name = "Ubuntu Desktop 24.04 LTS",
            family = OsFamily.LINUX,
            version = "24.04",
            architecture = "x86_64",
            isoFilename = "ubuntu-24.04-desktop-amd64.iso",
            officialIsoUrl = "https://releases.ubuntu.com/24.04/ubuntu-24.04.2-desktop-amd64.iso",
            isoIndexUrl = "https://releases.ubuntu.com/24.04/",
            isoFilenameRegex = "ubuntu-24\\.04(\\.[0-9]+)?-desktop-amd64\\.iso",
            minRamMb = 2048,
            recommendedRamMb = 4096,
            minDiskGb = 25,
            firmware = "UEFI",
            installNote = "x86_64 emulated via TCG on ARM64 phones (slow). Recommended for high-RAM devices or x86_64 hosts."
        ),
        OsCatalogEntry(
            id = "fedora-41-arm64",
            name = "Fedora Server 41",
            family = OsFamily.LINUX,
            version = "41",
            architecture = "aarch64",
            isoFilename = "Fedora-Server-dvd-aarch64-41.iso",
            officialIsoUrl = "https://download.fedoraproject.org/pub/fedora/linux/releases/41/Server/aarch64/iso/Fedora-Server-dvd-aarch64-41-1.4.iso",
            isoIndexUrl = "https://download.fedoraproject.org/pub/fedora/linux/releases/41/Server/aarch64/iso/",
            isoFilenameRegex = "Fedora-Server-dvd-aarch64-41[^\"'<> ]*\\.iso",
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
            isoFilename = "kali-linux-installer-arm64.iso",
            officialIsoUrl = "https://cdimage.kali.org/current/kali-linux-2024.4-installer-arm64.iso",
            isoIndexUrl = "https://cdimage.kali.org/current/",
            isoFilenameRegex = "kali-linux-[0-9.a-z]+-installer-arm64\\.iso",
            minRamMb = 1536,
            recommendedRamMb = 2048,
            minDiskGb = 24,
            firmware = "UEFI",
            installNote = "Official Kali ARM64 installer auto-resolved from cdimage.kali.org/current."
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
            id = "cirros-062-arm64-img",
            name = "CirrOS 0.6.2 (IMG)",
            family = OsFamily.LINUX,
            version = "0.6.2",
            architecture = "aarch64",
            isoFilename = "cirros-0.6.2-aarch64-disk.img",
            officialIsoUrl = "https://download.cirros-cloud.net/0.6.2/cirros-0.6.2-aarch64-disk.img",
            minRamMb = 256,
            recommendedRamMb = 512,
            minDiskGb = 2,
            firmware = "UEFI",
            imageFormat = "img",
            installNote = "Tiny ~16 MB pre-built ARM64 .img disk image for instant boot testing (saved to VirtualDisks)."
        ),
        OsCatalogEntry(
            id = "ubuntu-2404-cloud-arm64-img",
            name = "Ubuntu 24.04 Cloud (IMG)",
            family = OsFamily.LINUX,
            version = "24.04",
            architecture = "aarch64",
            isoFilename = "ubuntu-24.04-server-cloudimg-arm64.img",
            officialIsoUrl = "https://cloud-images.ubuntu.com/releases/24.04/release/ubuntu-24.04-server-cloudimg-arm64.img",
            minRamMb = 1024,
            recommendedRamMb = 2048,
            minDiskGb = 8,
            firmware = "UEFI",
            imageFormat = "img",
            installNote = "Official Ubuntu 24.04 ARM64 cloud .img disk image (saved directly to VirtualDisks)."
        ),
        OsCatalogEntry(
            id = "debian-12-cloud-arm64-qcow2",
            name = "Debian 12 Cloud (QCOW2)",
            family = OsFamily.LINUX,
            version = "12",
            architecture = "aarch64",
            isoFilename = "debian-12-generic-arm64.qcow2",
            officialIsoUrl = "https://cloud.debian.org/images/cloud/bookworm/latest/debian-12-generic-arm64.qcow2",
            minRamMb = 512,
            recommendedRamMb = 1024,
            minDiskGb = 8,
            firmware = "UEFI",
            imageFormat = "qcow2",
            installNote = "Official Debian 12 ARM64 pre-installed .qcow2 cloud image (saved directly to VirtualDisks)."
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
