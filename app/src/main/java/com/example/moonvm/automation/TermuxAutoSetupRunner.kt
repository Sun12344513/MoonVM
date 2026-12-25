package com.example.moonvm.automation

import android.content.Context
import com.example.moonvm.localapi.OsCatalogEntry
import com.example.moonvm.qemu.QemuSanitizer
import com.example.moonvm.ssh.SshConnectionConfig
import com.example.moonvm.ssh.SshManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AutoStepStatus { IDLE, RUNNING, OK, ERROR }

data class AutoSetupStep(
    val id: String,
    val title: String,
    val status: AutoStepStatus = AutoStepStatus.IDLE,
    val detail: String = ""
)

data class AutoSetupUiState(
    val running: Boolean = false,
    val activeLabel: String = "",
    val outputLines: List<String> = emptyList(),
    val lastError: String? = null,
    val steps: List<AutoSetupStep> = defaultSteps()
) {
    companion object {
        fun defaultSteps(): List<AutoSetupStep> = listOf(
            AutoSetupStep("pkgs", "1. Install Termux Packages & Folders"),
            AutoSetupStep("deploy", "2. Create Scripts & Local API Server"),
            AutoSetupStep("start", "3. Start Server & Auto-Connect Token"),
            AutoSetupStep("os", "4. Download OS ISO, Create QCOW2 & VM")
        )
    }
}

/**
 * Executes real Termux commands over the connected Termux SSH session (and uploads bundled
 * server/script assets over SFTP) so the user never has to type setup commands manually.
 * Never simulates success — every step reflects actual shell exit codes and output.
 */
class TermuxAutoSetupRunner(
    private val context: Context,
    private val sshManager: SshManager
) {
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _state = MutableStateFlow(AutoSetupUiState())
    val state: StateFlow<AutoSetupUiState> = _state.asStateFlow()

    fun clearOutput() {
        _state.value = _state.value.copy(outputLines = emptyList(), lastError = null)
    }

    private fun log(line: String) {
        val ts = timeFmt.format(Date())
        val cur = _state.value.outputLines
        val next = (cur + "[$ts] $line").takeLast(400)
        _state.value = _state.value.copy(outputLines = next)
    }

    private fun setStep(id: String, status: AutoStepStatus, detail: String = "") {
        _state.value = _state.value.copy(
            steps = _state.value.steps.map {
                if (it.id == id) it.copy(status = status, detail = detail) else it
            }
        )
    }

    private fun setRunning(running: Boolean, label: String = "", error: String? = null) {
        _state.value = _state.value.copy(running = running, activeLabel = label, lastError = error)
    }

    /** Step 1: Install required Termux packages and initialize ~/MoonVM directories. */
    suspend fun installPackages(cfg: SshConnectionConfig): Result<Unit> {
        setRunning(true, "Installing Termux packages...")
        setStep("pkgs", AutoStepStatus.RUNNING, "Running pkg update & install...")
        log("$ Running Termux package setup & directory init")

        val cmd = buildString {
            append("set -e; ")
            append("mkdir -p \"\$HOME/MoonVM\"/{VirtualDisks,ISOs,Snapshots,Backups,logs,config,server,scripts}; ")
            append("echo \"[INFO] Arch: \$(uname -m) | Free RAM: \$(awk '/MemAvailable/{print int(\$2/1024)}' /proc/meminfo 2>/dev/null || echo 0) MB\"; ")
            append("if command -v pkg >/dev/null 2>&1; then ")
            append("echo \"[INFO] Updating Termux repositories...\"; ")
            append("pkg update -y || echo \"[WARN] pkg update returned non-zero, continuing...\"; ")
            append("for p in nodejs-lts curl qemu-utils qemu-common qemu-system-aarch64-headless qemu-system-x86-64-headless netcat-openbsd openssh; do ")
            append("if pkg list-all 2>/dev/null | grep -q \"^\${p}/\"; then ")
            append("echo \"[INSTALL] \$p\"; pkg install -y \"\$p\" || echo \"[WARN] Failed installing \$p\"; ")
            append("else echo \"[SKIP] \$p unavailable\"; fi; ")
            append("done; ")
            append("else echo \"[INFO] Non-Termux host detected; skipping pkg install.\"; fi; ")
            append("echo \"[CHECK] node=\$(command -v node || echo MISSING) qemu-img=\$(command -v qemu-img || echo MISSING) qemu-aarch64=\$(command -v qemu-system-aarch64 || echo MISSING) curl=\$(command -v curl || echo MISSING)\"; ")
            append("if ! command -v qemu-img >/dev/null 2>&1 || ! command -v node >/dev/null 2>&1; then ")
            append("echo \"[ERROR] Required binaries (node or qemu-img) are still missing.\"; exit 1; fi; ")
            append("echo \"[OK] Packages & ~/MoonVM folders ready.\"")
        }

        val res = sshManager.execCommandStreaming(cfg, cmd) { log(it) }
        return res.fold(
            onSuccess = {
                setStep("pkgs", AutoStepStatus.OK, "node, curl & QEMU ready")
                setRunning(false)
                Result.success(Unit)
            },
            onFailure = { err ->
                val msg = err.message ?: "Package install failed"
                log("[FAILED] $msg")
                setStep("pkgs", AutoStepStatus.ERROR, msg.take(120))
                setRunning(false, error = msg)
                Result.failure(err)
            }
        )
    }

    /** Step 2: Upload bundled moonvm-server.mjs & Termux scripts directly from app assets via SFTP. */
    suspend fun deployScriptsAndServer(cfg: SshConnectionConfig): Result<Unit> {
        setRunning(true, "Deploying scripts & Local API server...")
        setStep("deploy", AutoStepStatus.RUNNING, "Uploading assets via SFTP...")
        log("$ Deploying bundled MoonVM server & Termux scripts to ~/MoonVM/")

        val files = listOf(
            "moonvm/moonvm-server.mjs" to "~/MoonVM/server/moonvm-server.mjs",
            "moonvm/setup-termux-server.sh" to "~/MoonVM/scripts/setup-termux-server.sh",
            "moonvm/setup-desktop-xfce.sh" to "~/MoonVM/scripts/setup-desktop-xfce.sh",
            "moonvm/start-termux.sh" to "~/MoonVM/scripts/start-termux.sh",
            "moonvm/stop-termux.sh" to "~/MoonVM/scripts/stop-termux.sh",
            "moonvm/status.sh" to "~/MoonVM/scripts/status.sh"
        )

        for ((assetPath, remotePath) in files) {
            val bytes = try {
                context.assets.open(assetPath).use { it.readBytes() }
            } catch (e: Exception) {
                val msg = "Missing bundled asset '$assetPath': ${e.message}"
                log("[FAILED] $msg")
                setStep("deploy", AutoStepStatus.ERROR, msg)
                setRunning(false, error = msg)
                return Result.failure(IllegalStateException(msg))
            }
            val uploadRes = sshManager.sftpUploadBytes(cfg, remotePath, bytes)
            if (uploadRes.isFailure) {
                val msg = "SFTP upload failed for $remotePath: ${uploadRes.exceptionOrNull()?.message}"
                log("[FAILED] $msg")
                setStep("deploy", AutoStepStatus.ERROR, msg.take(120))
                setRunning(false, error = msg)
                return Result.failure(IllegalStateException(msg))
            }
            log("[UPLOADED] ${uploadRes.getOrNull()} (${bytes.size} bytes)")
        }

        val chmodRes = sshManager.execCommandStreaming(
            cfg,
            "chmod +x \"\$HOME/MoonVM/scripts/\"*.sh && chmod 644 \"\$HOME/MoonVM/server/moonvm-server.mjs\" && ls -lh \"\$HOME/MoonVM/scripts/\" \"\$HOME/MoonVM/server/\""
        ) { log(it) }

        return chmodRes.fold(
            onSuccess = {
                setStep("deploy", AutoStepStatus.OK, "Server & 4 scripts installed")
                setRunning(false)
                Result.success(Unit)
            },
            onFailure = { err ->
                val msg = err.message ?: "chmod failed"
                log("[FAILED] $msg")
                setStep("deploy", AutoStepStatus.ERROR, msg.take(120))
                setRunning(false, error = msg)
                Result.failure(err)
            }
        )
    }

    /** Step 3: Start moonvm-server.mjs on 127.0.0.1:7788 and read back the real Bearer token. */
    suspend fun startServerAndReadToken(cfg: SshConnectionConfig): Result<String> {
        setRunning(true, "Starting Local Automation Server...")
        setStep("start", AutoStepStatus.RUNNING, "Launching ~/MoonVM/scripts/start-termux.sh...")
        log("$ bash ~/MoonVM/scripts/start-termux.sh")

        val startCmd = buildString {
            append("if [ -f \"\$HOME/MoonVM/scripts/start-termux.sh\" ]; then ")
            append("bash \"\$HOME/MoonVM/scripts/start-termux.sh\"; ")
            append("else echo \"[ERROR] start-termux.sh missing. Run step 2 first.\"; exit 1; fi; ")
            append("for i in 1 2 3 4 5 6 7 8 9 10; do ")
            append("curl -fsS http://127.0.0.1:7788/api/health >/dev/null 2>&1 && break; sleep 0.5; done; ")
            append("if ! curl -fsS http://127.0.0.1:7788/api/health; then ")
            append("echo \"\"; echo \"[ERROR] Server failed health check on 127.0.0.1:7788\"; ")
            append("tail -n 20 \"\$HOME/MoonVM/logs/automation-server.log\" 2>/dev/null || true; exit 1; fi; ")
            append("echo \"\"; ")
            append("TOKEN_FILE=\"\$HOME/MoonVM/config/server.token\"; ")
            append("if [ -f \"\$TOKEN_FILE\" ]; then echo \"MOONVM_TOKEN=\$(cat \"\$TOKEN_FILE\")\"; else exit 2; fi")
        }

        var capturedToken = ""
        val res = sshManager.execCommandStreaming(cfg, startCmd) { line ->
            if (line.startsWith("MOONVM_TOKEN=")) {
                capturedToken = line.removePrefix("MOONVM_TOKEN=").trim()
                log("[OK] Bearer token retrieved automatically (length ${capturedToken.length})")
            } else {
                log(line)
            }
        }

        return if (res.isSuccess && capturedToken.isNotBlank()) {
            setStep("start", AutoStepStatus.OK, "Online at 127.0.0.1:7788")
            setRunning(false)
            Result.success(capturedToken)
        } else {
            val msg = res.exceptionOrNull()?.message ?: "Server started but token file was missing"
            log("[FAILED] $msg")
            setStep("start", AutoStepStatus.ERROR, msg.take(120))
            setRunning(false, error = msg)
            Result.failure(IllegalStateException(msg))
        }
    }

    /** Force-restart moonvm-server.mjs (replacing stale versions) and read back the Bearer token. */
    suspend fun restartServerAndReadToken(cfg: SshConnectionConfig): Result<String> {
        setRunning(true, "Upgrading & restarting Local Automation Server...")
        setStep("start", AutoStepStatus.RUNNING, "Restarting ~/MoonVM/scripts/start-termux.sh --restart...")
        log("$ bash ~/MoonVM/scripts/start-termux.sh --restart")

        val restartCmd = buildString {
            append("if [ -f \"\$HOME/MoonVM/scripts/start-termux.sh\" ]; then ")
            append("bash \"\$HOME/MoonVM/scripts/start-termux.sh\" --restart; ")
            append("else echo \"[ERROR] start-termux.sh missing. Run step 2 first.\"; exit 1; fi; ")
            append("for i in 1 2 3 4 5 6 7 8 9 10; do ")
            append("curl -fsS http://127.0.0.1:7788/api/health >/dev/null 2>&1 && break; sleep 0.5; done; ")
            append("if ! curl -fsS http://127.0.0.1:7788/api/health; then ")
            append("echo \"\"; echo \"[ERROR] Server failed health check on 127.0.0.1:7788\"; ")
            append("tail -n 20 \"\$HOME/MoonVM/logs/automation-server.log\" 2>/dev/null || true; exit 1; fi; ")
            append("echo \"\"; ")
            append("TOKEN_FILE=\"\$HOME/MoonVM/config/server.token\"; ")
            append("if [ -f \"\$TOKEN_FILE\" ]; then echo \"MOONVM_TOKEN=\$(cat \"\$TOKEN_FILE\")\"; else exit 2; fi")
        }

        var capturedToken = ""
        val res = sshManager.execCommandStreaming(cfg, restartCmd) { line ->
            if (line.startsWith("MOONVM_TOKEN=")) {
                capturedToken = line.removePrefix("MOONVM_TOKEN=").trim()
                log("[OK] Bearer token retrieved after restart (length ${capturedToken.length})")
            } else {
                log(line)
            }
        }

        return if (res.isSuccess && capturedToken.isNotBlank()) {
            setStep("start", AutoStepStatus.OK, "Upgraded & online at 127.0.0.1:7788")
            setRunning(false)
            Result.success(capturedToken)
        } else {
            val msg = res.exceptionOrNull()?.message ?: "Server restarted but token file was missing"
            log("[FAILED] $msg")
            setStep("start", AutoStepStatus.ERROR, msg.take(120))
            setRunning(false, error = msg)
            Result.failure(IllegalStateException(msg))
        }
    }

    /** Stop the Local Automation Server cleanly without killing running VMs. */
    suspend fun stopServer(cfg: SshConnectionConfig): Result<Unit> {
        setRunning(true, "Stopping Automation Server...")
        log("$ bash ~/MoonVM/scripts/stop-termux.sh")
        val res = sshManager.execCommandStreaming(
            cfg,
            "if [ -f \"\$HOME/MoonVM/scripts/stop-termux.sh\" ]; then bash \"\$HOME/MoonVM/scripts/stop-termux.sh\"; else echo \"[WARN] stop-termux.sh not deployed yet.\"; fi"
        ) { log(it) }
        setRunning(false, error = res.exceptionOrNull()?.message)
        return res.map { }
    }

    /** Step 4: Download official Cloud .qcow2/.img (default) or .iso installer and prepare a bootable QCOW2 disk. */
    suspend fun downloadOsAndCreateDisk(
        cfg: SshConnectionConfig,
        entry: OsCatalogEntry,
        diskGb: Int,
        vmName: String
    ): Result<Pair<String, String>> {
        val isDiskImage = entry.imageFormat.lowercase() != "iso"
        val primaryUrl = entry.officialIsoUrl
        if (primaryUrl == null && (entry.isoIndexUrl.isNullOrBlank() || entry.isoFilenameRegex.isNullOrBlank())) {
            return Result.failure(IllegalStateException("${entry.name} requires a user-supplied official image."))
        }
        val clampedGb = diskGb.coerceIn(2, 256)
        val candidates = listOfNotNull(primaryUrl) + entry.fallbackIsoUrls
        val quotedCandidates = candidates.distinct().joinToString(" ") { QemuSanitizer.shellQuote(it) }

        if (isDiskImage) {
            val isOverlay = entry.usesOverlayDisk && !entry.overlaySubdir.isNullOrBlank()
            val subdir = if (isOverlay) "${entry.overlaySubdir}/" else ""
            val safeFile = if (isOverlay) {
                val archTag = if (entry.architecture.contains("x86") || entry.architecture.contains("amd64")) "amd64" else "arm64"
                "base-$archTag.qcow2"
            } else {
                QemuSanitizer.safeIdentifier(entry.isoFilename, "cloud.qcow2")
            }
            val safeOverlayName = QemuSanitizer.safeIdentifier(vmName.lowercase().replace(" ", "_"), "debian12") + ".qcow2"
            val baseDiskPath = "~/MoonVM/VirtualDisks/$subdir$safeFile"
            val outDiskPath = if (isOverlay) "~/MoonVM/VirtualDisks/$subdir$safeOverlayName" else baseDiskPath
            setRunning(true, "Downloading ${entry.name} (${entry.imageFormat.uppercase()})...")
            setStep("os", AutoStepStatus.RUNNING, "Resolving official cloud mirror for ${entry.isoFilename}...")
            log("$ Provisioning ${entry.name} (No Root / No ADB): Base=$baseDiskPath | Disk=$outDiskPath (${clampedGb}G)")
            entry.defaultLogin?.let { log("[LOGIN] Default login: $it") }

            val cmd = buildString {
                append("set -e; ")
                append("mkdir -p \"\$HOME/MoonVM/VirtualDisks/$subdir\"; ")
                append("BASE=\"\$HOME/MoonVM/VirtualDisks/$subdir$safeFile\"; ")
                append("DISK=\"\$HOME/MoonVM/VirtualDisks/$subdir${if (isOverlay) safeOverlayName else safeFile}\"; ")
                append("if [ -s \"\$BASE\" ]; then ")
                append("echo \"[OK] Base image already downloaded: \$BASE (\$(du -h \"\$BASE\" | awk '{print \$1}'))\"; ")
                append("else ")
                append("RESOLVED_URL=\"\"; ")
                if (quotedCandidates.isNotBlank()) {
                    append("for u in $quotedCandidates; do ")
                    append("if curl -fsLI --max-time 12 \"\$u\" >/dev/null 2>&1; then RESOLVED_URL=\"\$u\"; break; fi; ")
                    append("echo \"[MISS] \$u (skipping)\"; ")
                    append("done; ")
                }
                if (!entry.isoIndexUrl.isNullOrBlank() && !entry.isoFilenameRegex.isNullOrBlank()) {
                    val qIndex = QemuSanitizer.shellQuote(entry.isoIndexUrl)
                    val qRegex = QemuSanitizer.shellQuote(entry.isoFilenameRegex)
                    append("if [ -z \"\$RESOLVED_URL\" ]; then ")
                    append("echo \"[RESOLVE] Checking live mirror index: $qIndex\"; ")
                    append("FILE=\$(curl -fsL --max-time 15 $qIndex | grep -oE $qRegex | sort -Vu | tail -n 1 || true); ")
                    append("if [ -n \"\$FILE\" ]; then BASE_IDX=$qIndex; RESOLVED_URL=\"\${BASE_IDX%/}/\${FILE}\"; fi; ")
                    append("fi; ")
                }
                append("if [ -z \"\$RESOLVED_URL\" ]; then ")
                append("echo \"[ERROR] No reachable official cloud mirror found for ${entry.name}. Check internet connection.\"; exit 22; fi; ")
                append("echo \"[RESOLVED] \$RESOLVED_URL\"; ")
                append("echo \"[DOWNLOAD] Fetching verified cloud image (resumable)...\"; ")
                append("curl -fL --retry 3 --connect-timeout 20 -C - --progress-bar -o \"\${BASE}.part\" \"\$RESOLVED_URL\"; ")
                append("mv \"\${BASE}.part\" \"\$BASE\"; ")
                append("echo \"[OK] Saved base image: \$BASE (\$(du -h \"\$BASE\" | awk '{print \$1}'))\"; ")
                append("fi; ")
                if (isOverlay) {
                    append("if [ ! -f \"\$DISK\" ]; then ")
                    append("echo \"[OVERLAY] Creating writable QCOW2 overlay (${clampedGb}G) backed by read-only base...\"; ")
                    append("qemu-img create -f qcow2 -F qcow2 -b \"\$BASE\" \"\$DISK\" ${clampedGb}G; ")
                    append("else echo \"[OK] Overlay disk preserved: \$DISK\"; fi; ")
                } else if (entry.imageFormat.lowercase() == "qcow2") {
                    append("qemu-img resize \"\$DISK\" ${clampedGb}G >/dev/null 2>&1 || true; ")
                }
                append("qemu-img info --output=human \"\$DISK\" | head -n 8; ")
                entry.defaultLogin?.let { login ->
                    append("echo \"[LOGIN] ${login.replace("\"", "'")}\"; ")
                }
            }

            val res = sshManager.execCommandStreaming(cfg, cmd) { log(it) }
            return res.fold(
                onSuccess = {
                    setStep("os", AutoStepStatus.OK, if (isOverlay) "Overlay ready: $safeOverlayName" else "Ready: $safeFile")
                    setRunning(false)
                    Result.success(outDiskPath to "")
                },
                onFailure = { err ->
                    val msg = err.message ?: "Cloud image download failed"
                    log("[FAILED] $msg")
                    setStep("os", AutoStepStatus.ERROR, msg.take(120))
                    setRunning(false, error = msg)
                    Result.failure(err)
                }
            )
        }

        val safeIso = QemuSanitizer.safeIdentifier(entry.isoFilename, "os.iso")
        val safeDisk = QemuSanitizer.safeIdentifier(vmName.lowercase().replace(" ", "_"), "vm") + ".qcow2"
        val diskPath = "~/MoonVM/VirtualDisks/$safeDisk"
        val isoPath = "~/MoonVM/ISOs/$safeIso"

        setRunning(true, "Downloading ${entry.name} & creating QCOW2...")
        setStep("os", AutoStepStatus.RUNNING, "Resolving official mirror for $safeIso...")
        log("$ Provisioning ${entry.name} (No Root / No ADB): ISO=$isoPath | Disk=$diskPath (${clampedGb}G)")

        val cmd = buildString {
            append("set -e; ")
            append("mkdir -p \"\$HOME/MoonVM/ISOs\" \"\$HOME/MoonVM/VirtualDisks\"; ")
            append("ISO=\"\$HOME/MoonVM/ISOs/$safeIso\"; ")
            append("DISK=\"\$HOME/MoonVM/VirtualDisks/$safeDisk\"; ")
            append("if [ -s \"\$ISO\" ]; then ")
            append("echo \"[OK] ISO already downloaded: \$ISO (\$(du -h \"\$ISO\" | awk '{print \$1}'))\"; ")
            append("else ")
            append("RESOLVED_URL=\"\"; ")
            if (quotedCandidates.isNotBlank()) {
                append("for u in $quotedCandidates; do ")
                append("if curl -fsLI --max-time 12 \"\$u\" >/dev/null 2>&1; then RESOLVED_URL=\"\$u\"; break; fi; ")
                append("echo \"[MISS] \$u (skipping)\"; ")
                append("done; ")
            }
            if (!entry.isoIndexUrl.isNullOrBlank() && !entry.isoFilenameRegex.isNullOrBlank()) {
                val qIndex = QemuSanitizer.shellQuote(entry.isoIndexUrl)
                val qRegex = QemuSanitizer.shellQuote(entry.isoFilenameRegex)
                append("if [ -z \"\$RESOLVED_URL\" ]; then ")
                append("echo \"[RESOLVE] Checking live mirror index: $qIndex\"; ")
                if (entry.id == "debian-12-arm64") {
                    append("LATEST_VER=\$(curl -fsL --max-time 15 $qIndex | grep -oE '12\\.[0-9]+\\.0/' | tr -d '/' | sort -Vu | tail -n 1 || true); ")
                    append("if [ -n \"\$LATEST_VER\" ]; then ")
                    append("DIR_URL=\"https://cdimage.debian.org/cdimage/archive/\${LATEST_VER}/arm64/iso-cd/\"; ")
                    append("FILE=\$(curl -fsL --max-time 15 \"\$DIR_URL\" | grep -oE $qRegex | sort -Vu | tail -n 1 || true); ")
                    append("if [ -n \"\$FILE\" ]; then RESOLVED_URL=\"\${DIR_URL}\${FILE}\"; fi; ")
                    append("fi; ")
                } else {
                    append("FILE=\$(curl -fsL --max-time 15 $qIndex | grep -oE $qRegex | sort -Vu | tail -n 1 || true); ")
                    append("if [ -n \"\$FILE\" ]; then ")
                    append("BASE=$qIndex; ")
                    append("RESOLVED_URL=\"\${BASE%/}/\${FILE}\"; ")
                    append("fi; ")
                }
                append("fi; ")
            }
            append("if [ -z \"\$RESOLVED_URL\" ]; then ")
            append("echo \"[ERROR] No reachable official ISO mirror found for ${entry.name}. Try Debian 12 NoCloud (.qcow2) instead.\"; exit 22; fi; ")
            append("echo \"[RESOLVED] \$RESOLVED_URL\"; ")
            append("echo \"[DOWNLOAD] Fetching official ISO (resumable)...\"; ")
            append("curl -fL --retry 3 --connect-timeout 20 -C - --progress-bar -o \"\${ISO}.part\" \"\$RESOLVED_URL\"; ")
            append("mv \"\${ISO}.part\" \"\$ISO\"; ")
            append("echo \"[OK] Saved ISO: \$ISO (\$(du -h \"\$ISO\" | awk '{print \$1}'))\"; ")
            append("fi; ")
            append("if [ -f \"\$DISK\" ]; then ")
            append("echo \"[OK] Disk already exists: \$DISK\"; ")
            append("else ")
            append("echo \"[DISK] Creating ${clampedGb}G QCOW2 image...\"; ")
            append("qemu-img create -f qcow2 \"\$DISK\" ${clampedGb}G; ")
            append("fi; ")
            append("qemu-img info --output=human \"\$DISK\" | head -n 6")
        }

        val res = sshManager.execCommandStreaming(cfg, cmd) { log(it) }
        return res.fold(
            onSuccess = {
                setStep("os", AutoStepStatus.OK, "$safeDisk + $safeIso ready")
                setRunning(false)
                Result.success(diskPath to isoPath)
            },
            onFailure = { err ->
                val msg = err.message ?: "OS download / disk creation failed"
                log("[FAILED] $msg")
                setStep("os", AutoStepStatus.ERROR, msg.take(120))
                setRunning(false, error = msg)
                Result.failure(err)
            }
        )
    }

    /** Installs Full XFCE4 Desktop (Chromium, Terminal F4, Text Editor, Image Viewer, Task Manager, etc. — NO noVNC). */
    suspend fun installFullXfceDesktop(cfg: SshConnectionConfig): Result<Unit> {
        setRunning(true, "Installing Full XFCE4 Desktop (No noVNC)...")
        log("$ bash ~/MoonVM/scripts/setup-desktop-xfce.sh")
        val cmd = """
            if [ -f "${'$'}HOME/MoonVM/scripts/setup-desktop-xfce.sh" ]; then
              bash "${'$'}HOME/MoonVM/scripts/setup-desktop-xfce.sh"
            else
              echo "[ERROR] setup-desktop-xfce.sh not deployed yet. Run Step 2 (Create Scripts) first."
              exit 1
            fi
        """.trimIndent()
        val res = sshManager.execCommandStreaming(cfg, cmd) { log(it) }
        res.onFailure { log("[FAILED] ${it.message}") }
        setRunning(false, error = res.exceptionOrNull()?.message)
        return res.map { }
    }

    /** Starts PulseAudio TCP output on Termux so QEMU VM audio streams live to Android AudioTrack (:4714). */
    suspend fun startPulseAudioTcp(cfg: SshConnectionConfig): Result<Unit> {
        setRunning(true, "Starting VM Audio (PulseAudio TCP)...")
        log("$ Starting PulseAudio TCP (4713 QEMU / 4714 Android Speaker)")
        val cmd = """
            if ! command -v pulseaudio >/dev/null 2>&1; then
              if command -v pkg >/dev/null 2>&1; then pkg install -y pulseaudio; fi
            fi
            pulseaudio --kill >/dev/null 2>&1 || true
            pulseaudio --start --exit-idle-time=-1 \
              --load="module-null-sink sink_name=auto_null sink_properties=device.description=MoonVM_Speaker" \
              --load="module-native-protocol-tcp auth-ip-acl=127.0.0.1 auth-anonymous=1 port=4713" \
              --load="module-simple-protocol-tcp rate=44100 format=s16le channels=2 source=auto_null.monitor record=true port=4714 listen=127.0.0.1"
            echo "[OK] PulseAudio TCP ready on 127.0.0.1:4713 (QEMU) and :4714 (Android speakers)."
        """.trimIndent()
        val res = sshManager.execCommandStreaming(cfg, cmd) { log(it) }
        res.onFailure { log("[FAILED] ${it.message}") }
        setRunning(false, error = res.exceptionOrNull()?.message)
        return res.map { }
    }

    /** Stops all MoonVM/QEMU/PulseAudio/Automation processes cleanly on Termux. */
    suspend fun killAllRemote(cfg: SshConnectionConfig): Result<Unit> {
        setRunning(true, "Stopping all VM & server processes...")
        log("$ Kill All (QEMU + PulseAudio + Automation Server)")
        val cmd = """
            pkill -TERM -f qemu-system 2>/dev/null || true
            pkill -TERM -f moonvm-server.mjs 2>/dev/null || true
            pulseaudio --kill 2>/dev/null || true
            rm -f "${'$'}HOME/MoonVM/logs/"*.pid 2>/dev/null || true
            echo "[OK] Stopped MoonVM processes on host."
        """.trimIndent()
        val res = sshManager.execCommandStreaming(cfg, cmd) { log(it) }
        setRunning(false, error = res.exceptionOrNull()?.message)
        return res.map { }
    }

    /** Runs an arbitrary Termux shell command directly over SSH with live streaming output. */
    suspend fun runCustomCommand(cfg: SshConnectionConfig, command: String): Result<String> {
        val clean = command.trim()
        if (clean.isEmpty()) return Result.failure(IllegalStateException("Command is empty"))
        setRunning(true, "Running custom Termux command...")
        log("$ $clean")
        val res = sshManager.execCommandStreaming(cfg, clean) { log(it) }
        res.onFailure { log("[FAILED] ${it.message}") }
        setRunning(false, error = res.exceptionOrNull()?.message)
        return res
    }

    /**
     * Automatically provisions a real root Linux environment inside Termux over SSH:
     * - Installs git, curl, nodejs-lts, python, proot-distro (plus QEMU tools if requested)
     * - Installs Debian rootfs via proot-distro for fast userspace root (Node/Python/Static)
     * - Attempts to install cloudflared inside Termux / Debian for TryCloudflare & Token tunnels
     */
    suspend fun provisionDeployRootEnv(
        cfg: SshConnectionConfig,
        installDebianRootfs: Boolean = true,
        installQemuTools: Boolean = false
    ): Result<Unit> {
        setRunning(true, "Provisioning real Linux root environment...")
        log("$ Auto-provisioning Termux deploy root environment")
        val cmd = buildString {
            append("set -e; ")
            append("if command -v pkg >/dev/null 2>&1; then ")
            append("pkg update -y || true; ")
            append("for p in git curl nodejs-lts python proot-distro openssh; do ")
            append("pkg install -y \"\$p\" || echo \"[WARN] Failed installing \$p\"; done; ")
            if (installQemuTools) {
                append("for p in qemu-utils qemu-common qemu-system-aarch64-headless qemu-system-x86-64-headless xorriso; do ")
                append("pkg install -y \"\$p\" || echo \"[WARN] Optional QEMU pkg \$p skipped\"; done; ")
            }
            append("pkg install -y cloudflared 2>/dev/null || echo \"[INFO] cloudflared pkg unavailable in Termux repo\"; ")
            append("fi; ")
            if (installDebianRootfs) {
                append("if command -v proot-distro >/dev/null 2>&1; then ")
                append("if [ ! -d \"\$PREFIX/var/lib/proot-distro/installed-rootfs/debian\" ]; then ")
                append("echo \"[INFO] Installing Debian rootfs via proot-distro...\"; ")
                append("proot-distro install debian || echo \"[WARN] proot-distro install debian returned non-zero\"; ")
                append("else echo \"[OK] Debian rootfs already installed.\"; fi; ")
                append("if [ -d \"\$PREFIX/var/lib/proot-distro/installed-rootfs/debian\" ]; then ")
                append("echo \"[INFO] Configuring root tools inside Debian (git, curl, nodejs, npm, python3, pip)...\"; ")
                append("proot-distro login debian -- /bin/bash -lc \"apt-get update -y && DEBIAN_FRONTEND=noninteractive apt-get install -y git curl ca-certificates nodejs npm python3 python3-pip\" || echo \"[WARN] Debian apt setup returned non-zero\"; ")
                append("fi; fi; ")
            }
            append("echo \"[OK] Deploy root environment check complete.\"")
        }
        val res = sshManager.execCommandStreaming(cfg, cmd) { log(it) }
        res.onFailure { log("[FAILED] ${it.message}") }
        setRunning(false, error = res.exceptionOrNull()?.message)
        return res.map { }
    }
}
