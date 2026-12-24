package com.example.moonvm.qemu

import com.example.moonvm.model.AdapterType
import com.example.moonvm.model.DiskFormat
import com.example.moonvm.model.FirmwareType
import com.example.moonvm.model.HostProfile
import com.example.moonvm.model.NetworkMode
import com.example.moonvm.model.VmConfig

/**
 * Common virtualization provider interface decoupling UI from Termux, Linux, and Docker hosts.
 */
interface EnvironmentAdapter {
    val type: AdapterType
    val displayName: String
    val supportsRootless: Boolean
    val supportsKvmProbe: Boolean
    val supportsBridgeNetworking: Boolean
    val defaultStorageRoot: String
    val defaultSshPort: Int
    val defaultQemuBinary: String
    val accelerationNote: String

    fun recommendedDisplayAdapter(arch: String): String
    fun buildSafeLaunchArgs(vm: VmConfig, host: HostProfile): List<String>
    fun buildStartCommand(vm: VmConfig, host: HostProfile): String
}

object QemuSanitizer {
    private val safeNameRegex = Regex("[^a-zA-Z0-9._\\-]")
    private val safePortForwardRegex = Regex("^\\d{2,5}:\\d{2,5}$")

    fun safeIdentifier(raw: String, fallback: String = "moonvm"): String =
        raw.trim().replace(safeNameRegex, "_").take(64).ifEmpty { fallback }

    fun safePath(raw: String): String {
        val cleaned = raw.trim().replace("\u0000", "").replace("\n", "").replace("\r", "")
        require(cleaned.isNotEmpty()) { "Path must not be empty" }
        require(!cleaned.contains("../") && !cleaned.endsWith("/..")) {
            "Directory traversal ('..') is not allowed"
        }
        return cleaned
    }

    fun parsePortForwards(raw: String?): List<Pair<Int, Int>> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(",", ";", " ")
            .map { it.trim() }
            .filter { safePortForwardRegex.matches(it) }
            .mapNotNull { entry ->
                val parts = entry.split(":")
                val hostPort = parts[0].toIntOrNull() ?: return@mapNotNull null
                val guestPort = parts[1].toIntOrNull() ?: return@mapNotNull null
                if (hostPort in 1024..65535 && guestPort in 1..65535) hostPort to guestPort else null
            }
    }

    fun shellQuote(arg: String): String =
        "'" + arg.replace("'", "'\"'\"'") + "'"

    /**
     * Quotes an argument for POSIX sh while preserving a leading `$PREFIX/` or `~/`
     * (including after `file=`) so Termux UEFI firmware paths and home-relative
     * disk/ISO paths expand properly even inside `-drive file=~/...,format=...`.
     */
    fun shellQuoteAllowPrefix(arg: String): String {
        return when {
            arg.startsWith("file=\$PREFIX/") -> {
                val rest = arg.removePrefix("file=\$PREFIX/").replace("'", "'\"'\"'")
                "file=\"\$PREFIX\"/'$rest'"
            }
            arg.startsWith("file=~/") -> {
                val rest = arg.removePrefix("file=~/").replace("'", "'\"'\"'")
                "file=\"\$HOME\"/'$rest'"
            }
            arg.startsWith("\$PREFIX/") -> {
                val rest = arg.removePrefix("\$PREFIX/").replace("'", "'\"'\"'")
                "\"\$PREFIX\"/'$rest'"
            }
            arg.startsWith("~/") -> {
                val rest = arg.removePrefix("~/").replace("'", "'\"'\"'")
                "\"\$HOME\"/'$rest'"
            }
            arg == "~" -> "\"\$HOME\""
            else -> shellQuote(arg)
        }
    }
}

abstract class BaseQemuAdapter : EnvironmentAdapter {

    protected open fun qemuBinaryFor(vm: VmConfig, host: HostProfile): String {
        val custom = host.qemuBinary?.trim()
        if (!custom.isNullOrEmpty() && custom.matches(Regex("^[a-zA-Z0-9_./\\-]+$"))) {
            return custom
        }
        return when (vm.architecture.lowercase()) {
            "x86_64", "amd64" -> "qemu-system-x86_64"
            "i386" -> "qemu-system-i386"
            "riscv64" -> "qemu-system-riscv64"
            else -> "qemu-system-aarch64"
        }
    }

    override fun buildSafeLaunchArgs(vm: VmConfig, host: HostProfile): List<String> {
        val args = mutableListOf<String>()
        val arch = vm.architecture.lowercase()
        val isArm = arch.contains("aarch64") || arch.contains("arm64")

        args += qemuBinaryFor(vm, host)
        args += listOf("-name", QemuSanitizer.safeIdentifier(vm.name))

        if (isArm) {
            args += listOf("-machine", "virt")
            if (host.kvmAvailable && supportsKvmProbe) {
                args += listOf("-enable-kvm", "-cpu", "host")
            } else {
                args += listOf("-accel", "tcg,thread=multi", "-cpu", "cortex-a72")
            }
        } else {
            if (host.kvmAvailable && supportsKvmProbe) {
                args += listOf("-enable-kvm", "-cpu", "host")
            } else {
                args += listOf("-accel", "tcg,thread=multi", "-cpu", "max")
            }
        }

        val ram = vm.ramMb.coerceIn(64L, 65536L)
        args += listOf("-m", "${ram}M")
        args += listOf("-smp", vm.cpuCores.coerceIn(1L, 64L).toString())

        if (vm.firmwareEnum() == FirmwareType.UEFI) {
            val uefiHint = if (type == AdapterType.TERMUX) {
                "\$PREFIX/share/qemu/edk2-aarch64-code.fd"
            } else if (isArm) {
                "/usr/share/AAVMF/AAVMF_CODE.fd"
            } else {
                "/usr/share/OVMF/OVMF_CODE.fd"
            }
            args += listOf("-bios", uefiHint)
        }

        val diskPath = QemuSanitizer.safePath(vm.diskPath)
        val diskFmt = vm.diskFormatEnum().qemuFormat
        args += listOf("-drive", "file=$diskPath,format=$diskFmt,if=virtio,cache=writeback")

        val iso = vm.isoPath?.trim()
        if (!iso.isNullOrEmpty()) {
            args += listOf("-cdrom", QemuSanitizer.safePath(iso))
        }

        args += listOf("-boot", "order=${vm.bootOrder.filter { it in "acd" }.ifEmpty { "dc" }}")

        val networkMode = if (!supportsBridgeNetworking && vm.networkModeEnum() in listOf(NetworkMode.BRIDGE, NetworkMode.TAP)) {
            NetworkMode.USER
        } else {
            vm.networkModeEnum()
        }

        when (networkMode) {
            NetworkMode.USER -> {
                val forwards = QemuSanitizer.parsePortForwards(vm.portForwards)
                    .joinToString("") { (hp, gp) -> ",hostfwd=tcp::$hp-:$gp" }
                args += listOf("-nic", "user,model=virtio-net-pci$forwards")
            }
            NetworkMode.ISOLATED -> args += listOf("-nic", "none")
            NetworkMode.BRIDGE -> args += listOf("-nic", "bridge,model=virtio-net-pci")
            NetworkMode.TAP -> args += listOf("-nic", "tap,model=virtio-net-pci,script=no,downscript=no")
        }

        if (vm.headless) {
            args += listOf("-display", "none", "-nographic")
        } else {
            val vncDisplay = (vm.vncPort.toInt() - 5900).coerceAtLeast(0)
            args += listOf("-vnc", "127.0.0.1:$vncDisplay")
            args += listOf("-device", vm.displayAdapter.ifBlank { recommendedDisplayAdapter(arch) })
            if (isArm) {
                args += listOf("-device", "qemu-xhci", "-device", "usb-kbd")
                if (vm.usbTablet) {
                    args += listOf("-device", "usb-tablet")
                }
            } else {
                args += listOf("-usb", "-device", "usb-kbd")
                if (vm.usbTablet) {
                    args += listOf("-device", "usb-tablet")
                }
            }
        }

        if (vm.audioEnabled) {
            args += listOf(
                "-audiodev", "pa,id=snd0,server=tcp:127.0.0.1:4713",
                "-device", "ich9-intel-hda",
                "-device", "hda-duplex,audiodev=snd0"
            )
        }

        if (vm.qmpPort in 1024..65535) {
            args += listOf("-qmp", "tcp:127.0.0.1:${vm.qmpPort},server,nowait")
        }

        args += listOf("-daemonize")
        val pidFile = "${host.storageRoot?.trimEnd('/') ?: defaultStorageRoot}/logs/${QemuSanitizer.safeIdentifier(vm.name)}.pid"
        args += listOf("-pidfile", pidFile)
        return args
    }

    override fun buildStartCommand(vm: VmConfig, host: HostProfile): String {
        val root = host.storageRoot?.trimEnd('/') ?: defaultStorageRoot
        val safeName = QemuSanitizer.safeIdentifier(vm.name)
        val logsDir = "$root/logs"
        val pidFile = "$logsDir/$safeName.pid"
        val logFile = "$logsDir/$safeName.log"
        val qemuBin = qemuBinaryFor(vm, host)
        val diskPath = QemuSanitizer.safePath(vm.diskPath)
        val isoPath = vm.isoPath?.trim()?.takeIf { it.isNotEmpty() }?.let { QemuSanitizer.safePath(it) }
        val arch = vm.architecture.lowercase()
        val isArm = arch.contains("aarch64") || arch.contains("arm64")
        val uefiHint = if (vm.firmwareEnum() == FirmwareType.UEFI) {
            if (type == AdapterType.TERMUX) "\$PREFIX/share/qemu/edk2-aarch64-code.fd"
            else if (isArm) "/usr/share/AAVMF/AAVMF_CODE.fd"
            else "/usr/share/OVMF/OVMF_CODE.fd"
        } else null

        val argsQuoted = buildSafeLaunchArgs(vm, host).joinToString(" ") { QemuSanitizer.shellQuoteAllowPrefix(it) }
        val qLogs = QemuSanitizer.shellQuoteAllowPrefix(logsDir)
        val qPid = QemuSanitizer.shellQuoteAllowPrefix(pidFile)
        val qLog = QemuSanitizer.shellQuoteAllowPrefix(logFile)
        val qDisk = QemuSanitizer.shellQuoteAllowPrefix(diskPath)
        val qIso = isoPath?.let { QemuSanitizer.shellQuoteAllowPrefix(it) }
        val qBios = uefiHint?.let { QemuSanitizer.shellQuoteAllowPrefix(it) }

        return buildString {
            append("mkdir -p ").append(qLogs).append(" && ")
            append("if ! command -v ").append(QemuSanitizer.shellQuote(qemuBin)).append(" >/dev/null 2>&1; then ")
            append("echo \"ERROR: QEMU binary '$qemuBin' not found. Install it first (Termux: pkg install qemu-system-aarch64-headless qemu-utils).\"; exit 10; fi && ")
            append("if [ ! -f ").append(qDisk).append(" ]; then ")
            append("echo \"ERROR: Virtual disk not found: $diskPath. Create a QCOW2 disk in Storage tab first.\"; exit 13; fi && ")
            if (qIso != null) {
                append("if [ -d ").append(qIso).append(" ]; then ")
                append("echo \"ERROR: ISO path is a directory ($isoPath). Specify a .iso file path or clear the ISO field.\"; exit 14; fi && ")
                append("if [ ! -f ").append(qIso).append(" ]; then ")
                append("echo \"ERROR: ISO file not found: $isoPath. Clear ISO path or verify the file exists.\"; exit 15; fi && ")
            }
            if (qBios != null) {
                append("if [ ! -f ").append(qBios).append(" ]; then ")
                append("echo \"ERROR: UEFI firmware missing ($uefiHint). Install edk2/ovmf firmware or switch VM firmware to BIOS.\"; exit 16; fi && ")
            }
            append("if [ -f ").append(qPid).append(" ]; then ")
            append("OLD_PID=\$(cat ").append(qPid).append(" 2>/dev/null); ")
            append("if [ -n \"\$OLD_PID\" ] && kill -0 \"\$OLD_PID\" 2>/dev/null; then ")
            append("echo \"ERROR: VM '$safeName' is already running with PID \$OLD_PID\"; exit 11; ")
            append("else rm -f ").append(qPid).append("; fi; fi; ")
            append(": > ").append(qLog).append("; ")
            append(argsQuoted).append(" >> ").append(qLog).append(" 2>&1; ")
            append("RC=\$?; ")
            append("if [ \$RC -ne 0 ]; then ")
            append("echo \"ERROR: QEMU exited with code \$RC\"; tail -n 25 ").append(qLog).append(" 2>/dev/null; exit \$RC; fi; ")
            append("sleep 1; ")
            append("if [ -f ").append(qPid).append(" ] && kill -0 \$(cat ").append(qPid).append(" 2>/dev/null) 2>/dev/null; then ")
            append("echo \"OK:PID=\$(cat ").append(qPid).append(")\"; ")
            append("else echo \"ERROR: QEMU exited early. Check log: $logFile\"; tail -n 25 ").append(qLog).append(" 2>/dev/null; exit 12; fi")
        }
    }
}

object TermuxAdapter : BaseQemuAdapter() {
    override val type = AdapterType.TERMUX
    override val displayName = "Android Termux (Rootless)"
    override val supportsRootless = true
    override val supportsKvmProbe = false
    override val supportsBridgeNetworking = false
    override val defaultStorageRoot = "~/MoonVM"
    override val defaultSshPort = 8022
    override val defaultQemuBinary = "qemu-system-aarch64"
    override val accelerationNote = "Uses TCG multi-thread software emulation (rootless, no KVM/sudo/systemd required)."

    override fun recommendedDisplayAdapter(arch: String): String = "virtio-gpu-pci"
}

object LinuxAdapter : BaseQemuAdapter() {
    override val type = AdapterType.LINUX
    override val displayName = "Debian 12+ / Ubuntu LTS"
    override val supportsRootless = false
    override val supportsKvmProbe = true
    override val supportsBridgeNetworking = true
    override val defaultStorageRoot = "~/MoonVM"
    override val defaultSshPort = 22
    override val defaultQemuBinary = "qemu-system-x86_64"
    override val accelerationNote = "Auto-detects /dev/kvm hardware acceleration; falls back cleanly to TCG software emulation."

    override fun recommendedDisplayAdapter(arch: String): String =
        if (arch.contains("aarch64") || arch.contains("arm64")) "virtio-gpu-pci" else "virtio-vga"
}

object DockerAdapter : BaseQemuAdapter() {
    override val type = AdapterType.DOCKER
    override val displayName = "Docker Compose Host"
    override val supportsRootless = true
    override val supportsKvmProbe = true
    override val supportsBridgeNetworking = false
    override val defaultStorageRoot = "/data/moonvm"
    override val defaultSshPort = 2222
    override val defaultQemuBinary = "qemu-system-x86_64"
    override val accelerationNote = "Runs inside container when /dev/kvm is passed through, otherwise TCG emulation."

    override fun recommendedDisplayAdapter(arch: String): String = "virtio-gpu-pci"
}

object QemuCommands {
    fun adapterFor(type: AdapterType): EnvironmentAdapter = when (type) {
        AdapterType.TERMUX -> TermuxAdapter
        AdapterType.LINUX -> LinuxAdapter
        AdapterType.DOCKER -> DockerAdapter
    }

    fun buildCreateDisk(path: String, format: DiskFormat, capacityGb: Int): String {
        val safeP = QemuSanitizer.shellQuoteAllowPrefix(QemuSanitizer.safePath(path))
        val cap = capacityGb.coerceIn(1, 4096)
        return "mkdir -p \$(dirname $safeP) && qemu-img create -f ${format.qemuFormat} $safeP ${cap}G"
    }

    fun buildInspectDisk(path: String): String =
        "qemu-img info --output=human ${QemuSanitizer.shellQuoteAllowPrefix(QemuSanitizer.safePath(path))}"

    fun buildResizeDisk(path: String, deltaOrTargetGb: Int): String {
        val safeP = QemuSanitizer.shellQuoteAllowPrefix(QemuSanitizer.safePath(path))
        val target = deltaOrTargetGb.coerceIn(1, 4096)
        return "qemu-img resize $safeP ${target}G"
    }

    fun buildCloneDisk(srcPath: String, destPath: String, format: DiskFormat): String =
        "qemu-img convert -O ${format.qemuFormat} ${QemuSanitizer.shellQuoteAllowPrefix(QemuSanitizer.safePath(srcPath))} ${QemuSanitizer.shellQuoteAllowPrefix(QemuSanitizer.safePath(destPath))}"

    fun buildCreateSnapshot(diskPath: String, snapName: String): String =
        "qemu-img snapshot -c ${QemuSanitizer.shellQuote(QemuSanitizer.safeIdentifier(snapName))} ${QemuSanitizer.shellQuoteAllowPrefix(QemuSanitizer.safePath(diskPath))}"

    fun buildApplySnapshot(diskPath: String, snapName: String): String =
        "qemu-img snapshot -a ${QemuSanitizer.shellQuote(QemuSanitizer.safeIdentifier(snapName))} ${QemuSanitizer.shellQuoteAllowPrefix(QemuSanitizer.safePath(diskPath))}"

    fun buildDeleteSnapshot(diskPath: String, snapName: String): String =
        "qemu-img snapshot -d ${QemuSanitizer.shellQuote(QemuSanitizer.safeIdentifier(snapName))} ${QemuSanitizer.shellQuoteAllowPrefix(QemuSanitizer.safePath(diskPath))}"

    fun buildListSnapshots(diskPath: String): String =
        "qemu-img snapshot -l ${QemuSanitizer.shellQuoteAllowPrefix(QemuSanitizer.safePath(diskPath))}"

    fun buildGracefulStop(vmName: String, storageRoot: String): String {
        val pidFile = QemuSanitizer.shellQuoteAllowPrefix("${storageRoot.trimEnd('/')}/logs/${QemuSanitizer.safeIdentifier(vmName)}.pid")
        return "if [ -f $pidFile ]; then PID=\$(cat $pidFile); kill -TERM \"\$PID\" 2>/dev/null || true; fi"
    }

    fun buildForceStop(vmName: String, storageRoot: String): String {
        val pidFile = QemuSanitizer.shellQuoteAllowPrefix("${storageRoot.trimEnd('/')}/logs/${QemuSanitizer.safeIdentifier(vmName)}.pid")
        return "if [ -f $pidFile ]; then PID=\$(cat $pidFile); kill -KILL \"\$PID\" 2>/dev/null || true; rm -f $pidFile; fi"
    }

    fun buildPauseOrResume(qmpPort: Int, pause: Boolean): String {
        val cmd = if (pause) "stop" else "cont"
        return "printf '{\"execute\":\"qmp_capabilities\"}\\n{\"execute\":\"$cmd\"}\\n' | nc -w 2 127.0.0.1 $qmpPort"
    }

    fun buildQmpRestart(qmpPort: Int): String =
        "printf '{\"execute\":\"qmp_capabilities\"}\\n{\"execute\":\"system_reset\"}\\n' | nc -w 2 127.0.0.1 $qmpPort"

    fun buildListQemuProcesses(): String =
        "ps -eo pid,pcpu,pmem,comm,args 2>/dev/null | grep -E '[q]emu-system|[s]shd|[w]ebsockify|[v]nc' || true"

    fun buildCheckPidAlive(vmName: String, storageRoot: String): String {
        val pidFile = "${storageRoot.trimEnd('/')}/logs/${QemuSanitizer.safeIdentifier(vmName)}.pid"
        val qPid = QemuSanitizer.shellQuoteAllowPrefix(pidFile)
        return "if [ -f $qPid ] && kill -0 \$(cat $qPid 2>/dev/null) 2>/dev/null; then echo \"ALIVE:\$(cat $qPid)\"; else echo \"DEAD\"; fi"
    }

    fun buildInitializeStorage(storageRoot: String): String {
        val root = storageRoot.trimEnd('/')
        val dirs = listOf(root, "$root/VirtualDisks", "$root/ISOs", "$root/Snapshots", "$root/logs", "$root/config", "$root/backups")
        return dirs.joinToString(" && ") { dir -> "mkdir -p ${QemuSanitizer.shellQuoteAllowPrefix(dir)}" } +
            " && test -w ${QemuSanitizer.shellQuoteAllowPrefix(root)} && echo \"STORAGE_INIT_OK\""
    }

    fun buildCheckPortConflicts(ports: List<Int>): String {
        val valid = ports.filter { it in 1..65535 }.distinct()
        if (valid.isEmpty()) return "echo \"BUSY_PORTS=\""
        val checks = valid.joinToString(" ") { p ->
            "(ss -ltn 2>/dev/null | grep -q ':$p ' || netstat -ltn 2>/dev/null | grep -q ':$p ') && printf '$p,' || true"
        }
        return "OUT=\$($checks); echo \"BUSY_PORTS=\${OUT%,}\""
    }

    fun buildProbeEnvironment(storageRoot: String = "~/MoonVM"): String {
        val qRoot = QemuSanitizer.shellQuoteAllowPrefix(storageRoot.trimEnd('/'))
        return """
        echo "HOSTNAME=$(hostname 2>/dev/null || echo N/A)"
        echo "UNAME=$(uname -sm 2>/dev/null || echo N/A)"
        echo "KERNEL=$(uname -r 2>/dev/null || echo N/A)"
        echo "OS_NAME=$(. /etc/os-release 2>/dev/null && printf '%s' "${'$'}{PRETTY_NAME:-${'$'}NAME}" || uname -s 2>/dev/null || echo N/A)"
        echo "CPUMODEL=$(awk -F: '/model name|Hardware|Processor/{sub(/^[ \t]+/,"",${'$'}2); print ${'$'}2; exit}' /proc/cpuinfo 2>/dev/null || echo N/A)"
        echo "TERMUX=${'$'}{TERMUX_VERSION:+yes}"
        echo "ROOT=$([ "${'$'}(id -u 2>/dev/null)" = "0" ] && echo yes || echo no)"
        echo "SUDO=$(command -v sudo >/dev/null 2>&1 && echo yes || echo no)"
        echo "SYSTEMD=$([ -d /run/systemd/system ] && command -v systemctl >/dev/null 2>&1 && echo yes || echo no)"
        echo "DOCKER=$(command -v docker >/dev/null 2>&1 && echo yes || echo no)"
        QEMU_BIN=$(command -v qemu-system-x86_64 || command -v qemu-system-aarch64 || echo missing)
        echo "QEMU=${'$'}QEMU_BIN"
        echo "QEMU_VER=$([ "${'$'}QEMU_BIN" != "missing" ] && "${'$'}QEMU_BIN" --version 2>/dev/null | head -n1 || echo N/A)"
        echo "QEMU_MACHINES=$([ "${'$'}QEMU_BIN" != "missing" ] && "${'$'}QEMU_BIN" -machine help 2>/dev/null | awk 'NR>1{print ${'$'}1}' | head -n 12 | paste -sd, - || echo N/A)"
        echo "QEMU_ACCELS=$([ "${'$'}QEMU_BIN" != "missing" ] && "${'$'}QEMU_BIN" -accel help 2>/dev/null | awk 'NR>1{print ${'$'}1}' | paste -sd, - || echo N/A)"
        echo "KVM=$([ -r /dev/kvm ] && [ -w /dev/kvm ] && echo yes || echo no)"
        echo "VNC=$(command -v Xvnc || command -v vncserver || echo integrated)"
        echo "SSH=$(command -v sshd || command -v ssh || echo missing)"
        echo "MEMTOTAL=$(awk '/MemTotal/{print ${'$'}2}' /proc/meminfo 2>/dev/null || echo 0)"
        echo "MEMAVAIL=$(awk '/MemAvailable/{print ${'$'}2}' /proc/meminfo 2>/dev/null || echo 0)"
        echo "CORES=$(nproc 2>/dev/null || echo 0)"
        echo "UPTIME=$(uptime -p 2>/dev/null || echo N/A)"
        echo "DISK=$(df -B1 "${'$'}HOME" 2>/dev/null | tail -n1 | awk '{print ${'$'}2":"${'$'}4}' || echo 0:0)"
        echo "STORAGE_WRITABLE=$([ -w $qRoot ] && echo yes || (mkdir -p $qRoot 2>/dev/null && [ -w $qRoot ] && echo yes || echo no))"
        echo "LOAD=$(awk '{print ${'$'}1}' /proc/loadavg 2>/dev/null || echo N/A)"
        echo "NET=$(awk 'NR>2{rx+=${'$'}2; tx+=${'$'}10} END{print rx+0":"tx+0}' /proc/net/dev 2>/dev/null || echo 0:0)"
        echo "IFACES=$(ip -brief addr 2>/dev/null | awk '{print ${'$'}1":"${'$'}3}' | head -n 8 | paste -sd, - || echo N/A)"
        MISSING=""
        for cmd in qemu-img nc curl openssl ss; do
          command -v "${'$'}cmd" >/dev/null 2>&1 || MISSING="${'$'}MISSING${'$'}cmd,"
        done
        echo "MISSING_DEPS=${'$'}{MISSING%,}"
        """.trimIndent()
    }
}
