package com.example.moonvm.monitor

import android.app.ActivityManager
import android.content.Context
import android.net.TrafficStats
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import com.example.moonvm.model.DiagnosticCheck
import com.example.moonvm.model.HostTelemetry
import com.example.moonvm.model.ManagedProcess
import java.io.File

object DeviceTelemetry {

    fun collectLocalAndroid(context: Context, lowMemoryWarnMb: Long = 768L): HostTelemetry {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)

        val statFs = try {
            StatFs(Environment.getDataDirectory().path)
        } catch (_: Exception) {
            null
        }

        val totalStorage = statFs?.let { it.blockCountLong * it.blockSizeLong }
        val freeStorage = statFs?.let { it.availableBlocksLong * it.blockSizeLong }

        val rxBytes = TrafficStats.getTotalRxBytes().takeIf { it != TrafficStats.UNSUPPORTED.toLong() }
        val txBytes = TrafficStats.getTotalTxBytes().takeIf { it != TrafficStats.UNSUPPORTED.toLong() }

        val termuxExists = try {
            File("/data/data/com.termux/files/home").exists() ||
                context.packageManager.getLaunchIntentForPackage("com.termux") != null
        } catch (_: Exception) {
            false
        }

        val uptimeSec = SystemClock.elapsedRealtime() / 1000L
        val uptimeHours = uptimeSec / 3600L
        val uptimeMins = (uptimeSec % 3600L) / 60L

        val availMb = memInfo.availMem / (1024L * 1024L)
        return HostTelemetry(
            sourceLabel = "This Android Device",
            hostname = Build.MODEL ?: "N/A",
            arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "N/A",
            osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            kernelVersion = System.getProperty("os.version") ?: "N/A",
            cpuModel = Build.HARDWARE ?: "N/A",
            cpuCores = Runtime.getRuntime().availableProcessors(),
            cpuUsagePct = null, // Android restricts /proc/stat on API 26+ — never fabricate
            ramTotalBytes = memInfo.totalMem.takeIf { it > 0L },
            ramAvailableBytes = memInfo.availMem.takeIf { it > 0L },
            storageTotalBytes = totalStorage,
            storageFreeBytes = freeStorage,
            netRxBytes = rxBytes,
            netTxBytes = txBytes,
            qemuVersion = if (termuxExists) "Detected Termux (probe via SSH)" else "N/A (connect host via SSH)",
            kvmAvailable = false,
            hasRoot = false,
            hasSudo = false,
            hasSystemd = false,
            hasDocker = false,
            vncAvailable = true,
            sshAvailable = true,
            termuxDetected = termuxExists,
            uptimeText = "${uptimeHours}h ${uptimeMins}m",
            lowMemoryWarning = memInfo.lowMemory || availMb < lowMemoryWarnMb
        )
    }

    fun parseRemoteProbe(output: String, hostLabel: String, lowMemoryWarnMb: Long = 768L): HostTelemetry {
        val map = mutableMapOf<String, String>()
        output.lines().forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) {
                map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
        }
        val memTotalBytes = map["MEMTOTAL"]?.toLongOrNull()?.takeIf { it > 0L }?.times(1024L)
        val memAvailBytes = map["MEMAVAIL"]?.toLongOrNull()?.takeIf { it > 0L }?.times(1024L)
        val cores = map["CORES"]?.toIntOrNull()?.takeIf { it > 0 }
        val load1 = map["LOAD"]?.toFloatOrNull()
        val cpuPct = if (load1 != null && cores != null && cores > 0) {
            ((load1 / cores) * 100f).coerceIn(0f, 100f)
        } else null

        val diskParts = map["DISK"]?.split(":")
        val diskTotal = diskParts?.getOrNull(0)?.toLongOrNull()?.takeIf { it > 0L }
        val diskFree = diskParts?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }

        val netParts = map["NET"]?.split(":")
        val netRx = netParts?.getOrNull(0)?.toLongOrNull()?.takeIf { it >= 0L }
        val netTx = netParts?.getOrNull(1)?.toLongOrNull()?.takeIf { it >= 0L }

        val availMb = memAvailBytes?.div(1024L * 1024L)
        val osLabel = map["OS_NAME"]?.takeIf { it.isNotBlank() && it != "N/A" }
            ?: if (map["TERMUX"] == "yes") "Android Termux" else (map["UNAME"]?.ifBlank { "N/A" } ?: "N/A")
        val ifaces = map["IFACES"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() && it != "N/A" } ?: emptyList()
        val machines = map["QEMU_MACHINES"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() && it != "N/A" } ?: emptyList()
        val accels = map["QEMU_ACCELS"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() && it != "N/A" } ?: emptyList()
        val missingDeps = map["MISSING_DEPS"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val busyPorts = map["BUSY_PORTS"]?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()
        return HostTelemetry(
            sourceLabel = hostLabel,
            hostname = map["HOSTNAME"]?.ifBlank { "N/A" } ?: "N/A",
            arch = map["UNAME"]?.ifBlank { "N/A" } ?: "N/A",
            osVersion = osLabel,
            kernelVersion = map["KERNEL"]?.ifBlank { "N/A" } ?: "N/A",
            cpuModel = map["CPUMODEL"]?.ifBlank { "N/A" } ?: "N/A",
            cpuCores = cores,
            cpuUsagePct = cpuPct,
            ramTotalBytes = memTotalBytes,
            ramAvailableBytes = memAvailBytes,
            storageTotalBytes = diskTotal,
            storageFreeBytes = diskFree,
            netRxBytes = netRx,
            netTxBytes = netTx,
            networkInterfaces = ifaces,
            qemuVersion = map["QEMU_VER"]?.ifBlank { "N/A" },
            qemuBinaryPath = map["QEMU"]?.takeIf { it.isNotBlank() && it != "missing" },
            qemuMachineTypes = machines,
            qemuAccelerators = accels,
            kvmAvailable = map["KVM"] == "yes",
            hasRoot = map["ROOT"] == "yes",
            hasSudo = map["SUDO"] == "yes",
            hasSystemd = map["SYSTEMD"] == "yes",
            hasDocker = map["DOCKER"] == "yes",
            storageWritable = map["STORAGE_WRITABLE"]?.let { it == "yes" },
            busyPorts = busyPorts,
            vncAvailable = map["VNC"] != null,
            sshAvailable = map["SSH"] != "missing",
            termuxDetected = map["TERMUX"] == "yes",
            uptimeText = map["UPTIME"]?.ifBlank { "N/A" },
            missingDependencies = missingDeps,
            lowMemoryWarning = availMb != null && availMb < lowMemoryWarnMb
        )
    }

    fun parseProcessList(output: String): List<ManagedProcess> {
        return output.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split(Regex("\\s+"), limit = 5)
                if (parts.size < 5) return@mapNotNull null
                val pid = parts[0]
                if (pid.toIntOrNull() == null) return@mapNotNull null
                val cmd = parts[4]
                val kind = when {
                    cmd.contains("qemu-system") -> "QEMU VM"
                    cmd.contains("sshd") -> "SSH"
                    cmd.contains("vnc") || cmd.contains("websockify") -> "VNC"
                    else -> "Service"
                }
                ManagedProcess(
                    pid = pid,
                    name = parts[3],
                    command = cmd.take(180),
                    cpuPct = "${parts[1]}%",
                    memPct = "${parts[2]}%",
                    kind = kind
                )
            }
    }

    fun buildDiagnosticChecks(local: HostTelemetry, remote: HostTelemetry?, hostCount: Int): List<DiagnosticCheck> {
        val ramFreeMb = (local.ramAvailableBytes ?: 0L) / (1024L * 1024L)
        val diskFreeGb = (local.storageFreeBytes ?: 0L) / (1024L * 1024L * 1024L)
        val checks = mutableListOf(
            DiagnosticCheck(
                name = "CPU Architecture",
                status = local.arch,
                detail = "${local.cpuCores ?: 0} logical cores detected (${local.cpuModel})",
                ok = local.arch != "N/A"
            ),
            DiagnosticCheck(
                name = "Device Memory",
                status = if (local.ramAvailableBytes != null) "$ramFreeMb MB free" else "N/A",
                detail = if (local.lowMemoryWarning) "Low memory headroom: enable low-memory mode for VMs" else "Sufficient RAM headroom for mobile VMs",
                ok = !local.lowMemoryWarning
            ),
            DiagnosticCheck(
                name = "Device Storage",
                status = if (local.storageFreeBytes != null) "$diskFreeGb GB free" else "N/A",
                detail = "Uses Android SAF folder picker (no broad storage permissions)",
                ok = diskFreeGb >= 2L
            ),
            DiagnosticCheck(
                name = "Built-in SSH2 / SFTP Engine",
                status = "Ready",
                detail = "JSch 0.2.21 with Ed25519/RSA-SHA2 & Keystore AES-GCM vault",
                ok = true
            ),
            DiagnosticCheck(
                name = "Built-in RFB/VNC Client",
                status = "Ready",
                detail = "Native TCP RFB 3.3/3.8 renderer with scaled tap/long-press coordinates",
                ok = true
            ),
            DiagnosticCheck(
                name = "Configured Hosts",
                status = "$hostCount host(s)",
                detail = if (hostCount == 0) "Add your Termux (127.0.0.1:8022) or Debian 12 server" else "Synced securely via Firebase Firestore",
                ok = hostCount > 0
            )
        )
        if (remote != null) {
            val qemuOk = !remote.qemuVersion.isNullOrBlank() && remote.qemuVersion != "N/A" && remote.qemuVersion != "Unavailable"
            checks += DiagnosticCheck(
                name = "Host OS & Kernel",
                status = remote.osVersion,
                detail = "Host: ${remote.hostname} • Kernel: ${remote.kernelVersion}",
                ok = remote.osVersion != "N/A"
            )
            checks += DiagnosticCheck(
                name = "Remote QEMU Installation",
                status = if (qemuOk) remote.qemuVersion.orEmpty() else "Missing",
                detail = if (qemuOk) {
                    "Binary: ${remote.qemuBinaryPath ?: "N/A"} • Accels: ${remote.qemuAccelerators.joinToString(", ").ifEmpty { "N/A" }}"
                } else "Run scripts/install.sh (Debian 12) or scripts/install-termux.sh (Termux)",
                ok = qemuOk
            )
            checks += DiagnosticCheck(
                name = "Hardware Acceleration (KVM)",
                status = if (remote.kvmAvailable == true) "Available" else "TCG Fallback",
                detail = if (remote.kvmAvailable == true) "/dev/kvm is readable and writable" else "No /dev/kvm access; QEMU uses multi-threaded TCG software emulation",
                ok = true
            )
            checks += DiagnosticCheck(
                name = "Privileges & Init System",
                status = buildString {
                    append(if (remote.hasRoot == true) "root" else "non-root")
                    if (remote.hasSudo == true) append(" + sudo")
                    if (remote.hasSystemd == true) append(" + systemd")
                    if (remote.hasDocker == true) append(" + docker")
                },
                detail = "MoonVM adapts automatically without requiring systemd, sudo, or Docker",
                ok = true
            )
            checks += DiagnosticCheck(
                name = "Storage Directory Writable",
                status = when (remote.storageWritable) {
                    true -> "Writable"
                    false -> "Read-Only / Missing"
                    null -> "N/A"
                },
                detail = if (remote.storageWritable == false) "Run Automation > Initialize Storage Directories" else "Ready for disks, ISOs, snapshots, and logs",
                ok = remote.storageWritable != false
            )
            checks += DiagnosticCheck(
                name = "Host Dependencies",
                status = if (remote.missingDependencies.isEmpty()) "Complete" else "${remote.missingDependencies.size} missing",
                detail = if (remote.missingDependencies.isEmpty()) "qemu-img, nc, curl, openssl, ss verified" else "Missing: ${remote.missingDependencies.joinToString(", ")}",
                ok = remote.missingDependencies.isEmpty()
            )
            if (remote.busyPorts.isNotEmpty()) {
                checks += DiagnosticCheck(
                    name = "Port Conflicts",
                    status = "${remote.busyPorts.size} busy",
                    detail = "Already listening: ${remote.busyPorts.joinToString(", ")}",
                    ok = false
                )
            }
        } else {
            checks += DiagnosticCheck(
                name = "Remote QEMU Probe",
                status = "Not probed",
                detail = "Run Environment Probe in Dashboard or Automation Center via SSH",
                ok = false
            )
        }
        return checks
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes < 0L) return "N/A"
        return when {
            bytes >= 1_073_741_824L -> "%.2f GB".format(bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
            bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    fun formatEta(bytesRemaining: Long, speedBytesPerSec: Long): String {
        if (speedBytesPerSec <= 0L || bytesRemaining <= 0L) return "N/A"
        val sec = bytesRemaining / speedBytesPerSec
        return when {
            sec >= 3600L -> "${sec / 3600}h ${(sec % 3600) / 60}m"
            sec >= 60L -> "${sec / 60}m ${sec % 60}s"
            else -> "${sec}s"
        }
    }
}
