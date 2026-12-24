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
    val imageFormat: String = "iso",
    val defaultLogin: String? = null,
    val sourceLabel: String = "Official Mirror",
    val verifiedOfficial: Boolean = true
)

/**
 * Curated official operating system distribution catalog.
 * Defaults to pre-built, fast-booting official .qcow2 / .img cloud images instead of slow .iso
 * installers. NoCloud variants allow immediate local console login without cloud-init lockouts.
 * Windows 10/11 require user-supplied official Microsoft ISOs (no free public .qcow2 mirror exists).
 */
object OsCatalog {
    val entries: List<OsCatalogEntry> = listOf(
        // --- VERIFIED PRE-BUILT CLOUD IMAGES (.QCOW2 / .IMG) — DEFAULT & RECOMMENDED ---
        OsCatalogEntry(
            id = "debian-12-nocloud-arm64-qcow2",
            name = "Debian 12 NoCloud",
            family = OsFamily.LINUX,
            version = "12",
            architecture = "aarch64",
            isoFilename = "debian-12-nocloud-arm64.qcow2",
            officialIsoUrl = "https://cloud.debian.org/images/cloud/bookworm/latest/debian-12-nocloud-arm64.qcow2",
            minRamMb = 512,
            recommendedRamMb = 1024,
            minDiskGb = 10,
            firmware = "UEFI",
            imageFormat = "qcow2",
            defaultLogin = "root (no password — run 'passwd' after login)",
            sourceLabel = "Official Debian Cloud (cloud.debian.org)",
            verifiedOfficial = true,
            installNote = "Recommended default! Pre-installed Debian 12 .qcow2 built for local QEMU (no cloud-init lock). After login, run setup-desktop-xfce.sh for full XFCE blue desktop + Chromium + Terminal (F4) + Audio (no noVNC)."
        ),
        OsCatalogEntry(
            id = "debian-13-nocloud-arm64-qcow2",
            name = "Debian 13 NoCloud",
            family = OsFamily.LINUX,
            version = "13",
            architecture = "aarch64",
            isoFilename = "debian-13-nocloud-arm64.qcow2",
            officialIsoUrl = "https://cloud.debian.org/images/cloud/trixie/latest/debian-13-nocloud-arm64.qcow2",
            minRamMb = 512,
            recommendedRamMb = 1024,
            minDiskGb = 10,
            firmware = "UEFI",
            imageFormat = "qcow2",
            defaultLogin = "root (no password — run 'passwd' after login)",
            sourceLabel = "Official Debian Cloud (cloud.debian.org)",
            verifiedOfficial = true,
            installNote = "Latest stable Debian 13 (Trixie) ARM64 NoCloud .qcow2. Direct root console login without cloud-init lockout."
        ),
        OsCatalogEntry(
            id = "cirros-062-arm64-img",
            name = "CirrOS 0.6.2",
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
            defaultLogin = "cirros / gocubsgo",
            sourceLabel = "Official CirrOS Mirror (download.cirros-cloud.net)",
            verifiedOfficial = true,
            installNote = "Tiny ~16 MB official ARM64 .img disk for instant boot testing. Log in with cirros / gocubsgo."
        ),
        OsCatalogEntry(
            id = "alpine-nocloud-arm64-qcow2",
            name = "Alpine Linux Cloud",
            family = OsFamily.LINUX,
            version = "Latest",
            architecture = "aarch64",
            isoFilename = "nocloud_alpine-aarch64-uefi-tiny.qcow2",
            officialIsoUrl = null,
            isoIndexUrl = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/cloud/",
            isoFilenameRegex = "nocloud_alpine-[0-9.]+-aarch64-uefi-tiny-r[0-9]+\\.qcow2",
            minRamMb = 256,
            recommendedRamMb = 512,
            minDiskGb = 4,
            firmware = "UEFI",
            imageFormat = "qcow2",
            defaultLogin = "root (no password on local console)",
            sourceLabel = "Official Alpine CDN (dl-cdn.alpinelinux.org)",
            verifiedOfficial = true,
            installNote = "Ultra-lightweight official Alpine ARM64 cloud .qcow2 auto-resolved from dl-cdn.alpinelinux.org/alpine/latest-stable/releases/cloud/."
        ),
        OsCatalogEntry(
            id = "ubuntu-2404-cloud-arm64-img",
            name = "Ubuntu 24.04 Cloud",
            family = OsFamily.LINUX,
            version = "24.04",
            architecture = "aarch64",
            isoFilename = "ubuntu-24.04-server-cloudimg-arm64.img",
            officialIsoUrl = "https://cloud-images.ubuntu.com/noble/current/noble-server-cloudimg-arm64.img",
            fallbackIsoUrls = listOf(
                "https://cloud-images.ubuntu.com/releases/24.04/release/ubuntu-24.04-server-cloudimg-arm64.img"
            ),
            minRamMb = 1024,
            recommendedRamMb = 2048,
            minDiskGb = 10,
            firmware = "UEFI",
            imageFormat = "img",
            defaultLogin = "Cloud-init required (moonvm / moonvm if seed attached)",
            sourceLabel = "Official Ubuntu Cloud (cloud-images.ubuntu.com)",
            verifiedOfficial = true,
            installNote = "Official Canonical Ubuntu 24.04 LTS ARM64 .img. Requires cloud-init seed ISO (auto-created by updated MoonVM server when xorriso/genisoimage/mkisofs is installed)."
        ),
        OsCatalogEntry(
            id = "debian-12-cloud-arm64-qcow2",
            name = "Debian 12 Generic Cloud",
            family = OsFamily.LINUX,
            version = "12",
            architecture = "aarch64",
            isoFilename = "debian-12-generic-arm64.qcow2",
            officialIsoUrl = "https://cloud.debian.org/images/cloud/bookworm/latest/debian-12-generic-arm64.qcow2",
            minRamMb = 512,
            recommendedRamMb = 1024,
            minDiskGb = 10,
            firmware = "UEFI",
            imageFormat = "qcow2",
            defaultLogin = "Cloud-init required (password locked without seed!)",
            sourceLabel = "Official Debian Cloud (cloud.debian.org)",
            verifiedOfficial = true,
            installNote = "NOTE: 'generic' locks root login unless a cloud-init seed ISO is attached. Prefer 'Debian 12 NoCloud' above to avoid Login incorrect!"
        ),

        // --- WINDOWS (NO FREE OFFICIAL PUBLIC QCOW2 — BYO OFFICIAL ISO) ---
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
            defaultLogin = "Set during Windows setup (no pre-built official image)",
            sourceLabel = "Microsoft Official Portal (microsoft.com)",
            verifiedOfficial = true,
            installNote = "No official free Windows .qcow2 exists — avoid untrusted third-party images. Import your official Microsoft ISO (very slow under TCG on ARM64 phones)."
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
            defaultLogin = "Set during Windows setup (no pre-built official image)",
            sourceLabel = "Microsoft Official Portal (microsoft.com)",
            verifiedOfficial = true,
            installNote = "No official free Windows .qcow2 exists. Supply your official Microsoft ARM64 ISO (>=4 GB free RAM & UEFI required)."
        ),

        // --- OPTIONAL .ISO INSTALLERS (NOT DEFAULT) ---
        OsCatalogEntry(
            id = "debian-12-arm64",
            name = "Debian 12 Installer ISO",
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
            defaultLogin = "Set during interactive installer",
            sourceLabel = "Official Debian CDImage (cdimage.debian.org)",
            verifiedOfficial = true,
            installNote = "Slow full installer ISO. Use 'Debian 12 NoCloud (.qcow2)' above for fast boot without waiting on setup."
        ),
        OsCatalogEntry(
            id = "debian-13-arm64",
            name = "Debian 13 Installer ISO",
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
            defaultLogin = "Set during interactive installer",
            sourceLabel = "Official Debian CDImage (cdimage.debian.org)",
            verifiedOfficial = true,
            installNote = "Interactive netinst ISO. Prefer 'Debian 13 NoCloud (.qcow2)' for instant boot."
        ),
        OsCatalogEntry(
            id = "alpine-321-arm64",
            name = "Alpine Linux 3.21 ISO",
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
            defaultLogin = "root (no password)",
            sourceLabel = "Official Alpine CDN (dl-cdn.alpinelinux.org)",
            verifiedOfficial = true,
            installNote = "Fast ~70 MB live ISO for low-RAM Termux devices."
        ),
        OsCatalogEntry(
            id = "ubuntu-2404-server-arm64",
            name = "Ubuntu Server 24.04 ISO",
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
            defaultLogin = "Set during interactive installer",
            sourceLabel = "Official Ubuntu Releases (cdimage.ubuntu.com)",
            verifiedOfficial = true,
            installNote = "Full Ubuntu live-server ISO. Prefer 'Ubuntu 24.04 Cloud (.img)' for faster setup."
        ),
        OsCatalogEntry(
            id = "ubuntu-2404-desktop-x64",
            name = "Ubuntu Desktop 24.04 ISO",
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
            defaultLogin = "Set during interactive installer",
            sourceLabel = "Official Ubuntu Releases (releases.ubuntu.com)",
            verifiedOfficial = true,
            installNote = "x86_64 emulated via TCG on ARM64 phones (slow). Recommended for x86_64 hosts."
        ),
        OsCatalogEntry(
            id = "fedora-41-arm64",
            name = "Fedora Server 41 ISO",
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
            defaultLogin = "Set during interactive installer",
            sourceLabel = "Official Fedora Project (download.fedoraproject.org)",
            verifiedOfficial = true,
            installNote = "Official Fedora ARM64 server installer ISO."
        ),
        OsCatalogEntry(
            id = "arch-linux-x64",
            name = "Arch Linux ISO (Latest)",
            family = OsFamily.LINUX,
            version = "Rolling",
            architecture = "x86_64",
            isoFilename = "archlinux-x86_64.iso",
            officialIsoUrl = "https://geo.mirror.pkgbuild.com/iso/latest/archlinux-x86_64.iso",
            minRamMb = 512,
            recommendedRamMb = 1536,
            minDiskGb = 12,
            firmware = "UEFI",
            defaultLogin = "root (no password)",
            sourceLabel = "Official Arch Mirror (geo.mirror.pkgbuild.com)",
            verifiedOfficial = true,
            installNote = "Runs under qemu-system-x86_64 TCG emulation on ARM64 devices."
        ),
        OsCatalogEntry(
            id = "kali-linux-arm64",
            name = "Kali Linux Installer ISO",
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
            defaultLogin = "Set during interactive installer",
            sourceLabel = "Official Kali Releases (cdimage.kali.org)",
            verifiedOfficial = true,
            installNote = "Official Kali ARM64 installer auto-resolved from cdimage.kali.org/current."
        )
    )

    fun defaultCloudImage(): OsCatalogEntry {
        return entries.firstOrNull { it.id == "debian-12-nocloud-arm64-qcow2" }
            ?: entries.firstOrNull { it.imageFormat.lowercase() != "iso" && !it.requiresUserSuppliedIso }
            ?: entries.first()
    }

    fun compatibleWith(hostArch: String, includeSlowEmulation: Boolean = true): List<OsCatalogEntry> {
        val isArmHost = hostArch.lowercase().contains("arm") || hostArch.lowercase().contains("aarch64")
        return entries.filter { entry ->
            if (includeSlowEmulation) true
            else if (isArmHost) entry.architecture == "aarch64"
            else entry.architecture == "x86_64"
        }
    }
}
