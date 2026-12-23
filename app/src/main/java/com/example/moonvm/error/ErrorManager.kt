package com.example.moonvm.error

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ErrorSeverity(val label: String) {
    WARNING("Warning"),
    ERROR("Error"),
    CRITICAL("Critical")
}

data class AppErrorRecord(
    val id: String,
    val title: String,
    val component: String,
    val code: String,
    val description: String,
    val possibleCause: String,
    val suggestedFix: String,
    val troubleshootingCmd: String? = null,
    val severity: ErrorSeverity = ErrorSeverity.ERROR,
    val recoverable: Boolean = true,
    val requiresConfirmation: Boolean = false,
    val timestamp: String,
    val relatedLogs: List<String> = emptyList(),
    val resolved: Boolean = false
)

/**
 * Centralized Error Center that classifies real runtime failures from QEMU, SSH, SFTP,
 * VNC, Storage, Automation, and Firestore with actionable causes and fix hints.
 */
class ErrorManager {

    private val _errors = MutableStateFlow<List<AppErrorRecord>>(emptyList())
    val errors: StateFlow<List<AppErrorRecord>> = _errors.asStateFlow()

    private val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun recordClassified(
        component: String,
        title: String,
        rawMessage: String,
        relatedLogs: List<String> = emptyList(),
        requiresConfirmation: Boolean = false
    ): AppErrorRecord {
        val lower = rawMessage.lowercase()
        val (code, cause, fix, cmd, severity) = when {
            lower.contains("connection refused") || lower.contains("econnrefused") -> ErrorMeta(
                code = "NET_CONN_REFUSED",
                cause = "The target SSH, VNC, or QMP daemon is not listening on the configured host/port.",
                fix = "Confirm the service is running on the host and firewall allows inbound TCP traffic.",
                cmd = "ss -ltnp | grep -E ':(22|8022|5900|4444) '",
                severity = ErrorSeverity.ERROR
            )
            lower.contains("auth fail") || lower.contains("permission denied") || lower.contains("publickey") -> ErrorMeta(
                code = "SSH_AUTH_FAILED",
                cause = "Username, password, or SSH private key was rejected by the server.",
                fix = "Update credentials in Host Manager / Settings (stored locally in Android Keystore).",
                cmd = "cat ~/.ssh/authorized_keys && ls -la ~/.ssh",
                severity = ErrorSeverity.ERROR
            )
            lower.contains("already running with pid") -> ErrorMeta(
                code = "QEMU_DUP_PID",
                cause = "A live QEMU process already owns this VM's PID file.",
                fix = "Wait for the running VM to stop cleanly before launching it again.",
                cmd = "ps -ef | grep '[q]emu-system'",
                severity = ErrorSeverity.WARNING
            )
            lower.contains("qemu exited early") || lower.contains("qemu-system") -> ErrorMeta(
                code = "QEMU_BOOT_FAIL",
                cause = "QEMU terminated immediately due to missing firmware, disk path error, invalid accel, or busy port.",
                fix = "Inspect the VM log file in the Troubleshooting Terminal and verify firmware/disk paths.",
                cmd = "tail -n 40 ~/MoonVM/logs/*.log",
                severity = ErrorSeverity.CRITICAL
            )
            lower.contains("in use") || lower.contains("attached") -> ErrorMeta(
                code = "DISK_IN_USE",
                cause = "One or more virtual machines currently reference this disk image.",
                fix = "Detach the disk or change the VM's disk path before deleting the record.",
                cmd = null,
                severity = ErrorSeverity.WARNING
            )
            lower.contains("no space left") || lower.contains("enospc") -> ErrorMeta(
                code = "STORAGE_FULL",
                cause = "Insufficient free disk space on the host or Android device.",
                fix = "Free unused ISOs, old snapshots, or temporary logs before retrying.",
                cmd = "df -h",
                severity = ErrorSeverity.CRITICAL
            )
            lower.contains("timeout") || lower.contains("timed out") -> ErrorMeta(
                code = "NET_TIMEOUT",
                cause = "The host did not respond within the configured timeout window.",
                fix = "Verify network reachability, VPN/LAN routing, or increase the SSH timeout.",
                cmd = "ip -brief addr && ss -ltn",
                severity = ErrorSeverity.WARNING
            )
            lower.contains("vnc") || lower.contains("rfb") -> ErrorMeta(
                code = "VNC_ERROR",
                cause = "VNC handshake failed, port is closed, or password does not match.",
                fix = "Ensure the VM is started with -vnc enabled (not headless) and verify the display port.",
                cmd = "ss -ltnp | grep ':590'",
                severity = ErrorSeverity.ERROR
            )
            lower.contains("missing_deps") || lower.contains("command not found") || lower.contains("missing") -> ErrorMeta(
                code = "ENV_MISSING_DEP",
                cause = "A required host utility (such as qemu-system, qemu-img, or nc) is not installed.",
                fix = "Run scripts/install.sh on Debian 12 or scripts/install-termux.sh on Android Termux.",
                cmd = "bash scripts/diagnostics.sh",
                severity = ErrorSeverity.WARNING
            )
            lower.contains("sftp") -> ErrorMeta(
                code = "SFTP_FAIL",
                cause = "Remote file operation failed due to missing path, permission error, or dropped session.",
                fix = "Confirm the remote directory exists and is writable by the SSH user, then retry.",
                cmd = "ls -la ~/MoonVM",
                severity = ErrorSeverity.ERROR
            )
            else -> ErrorMeta(
                code = "RUNTIME_ERR",
                cause = "An unexpected error occurred in $component.",
                fix = "Review related logs and run System Diagnostics or Troubleshooting Terminal.",
                cmd = "bash scripts/status.sh",
                severity = ErrorSeverity.ERROR
            )
        }

        val record = AppErrorRecord(
            id = UUID.randomUUID().toString(),
            title = title,
            component = component,
            code = code,
            description = rawMessage.ifBlank { "No additional details reported." },
            possibleCause = cause,
            suggestedFix = fix,
            troubleshootingCmd = cmd,
            severity = severity,
            recoverable = severity != ErrorSeverity.CRITICAL || cmd != null,
            requiresConfirmation = requiresConfirmation,
            timestamp = timeFmt.format(Date()),
            relatedLogs = relatedLogs.takeLast(12)
        )
        prepend(record)
        return record
    }

    fun markResolved(id: String) {
        _errors.value = _errors.value.map { if (it.id == id) it.copy(resolved = true) else it }
    }

    fun dismiss(id: String) {
        _errors.value = _errors.value.filterNot { it.id == id }
    }

    fun clearResolved() {
        _errors.value = _errors.value.filterNot { it.resolved }
    }

    fun clearAll() {
        _errors.value = emptyList()
    }

    @Synchronized
    private fun prepend(record: AppErrorRecord) {
        _errors.value = (listOf(record) + _errors.value).take(100)
    }

    private data class ErrorMeta(
        val code: String,
        val cause: String,
        val fix: String,
        val cmd: String?,
        val severity: ErrorSeverity
    )
}
