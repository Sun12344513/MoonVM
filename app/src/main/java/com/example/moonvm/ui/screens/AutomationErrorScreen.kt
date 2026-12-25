package com.example.moonvm.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.automation.AutomationTask
import com.example.moonvm.automation.AutomationTaskStatus
import com.example.moonvm.backend.DebianPrepState
import com.example.moonvm.backend.NativeQemuRuntimeProbe
import com.example.moonvm.error.ErrorSeverity
import com.example.moonvm.model.UiState
import com.example.moonvm.monitor.DeviceTelemetry
import com.example.moonvm.ui.components.EmptyWorkstationState
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.SectionHeader
import com.example.moonvm.ui.components.StatusPill
import com.example.moonvm.ui.components.copyToClipboard
import com.example.moonvm.ui.components.shareText
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusStopped
import com.example.ui.theme.StatusStoppedContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun AutomationCenterScreen(
    viewModel: MoonVmViewModel,
    onNavigate: (String) -> Unit
) {
    val tasks by viewModel.automationTasks.collectAsStateWithLifecycle()
    val localTasks by viewModel.localTasks.collectAsStateWithLifecycle()
    val localWsEvents by viewModel.localWsEvents.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val selectedHostId by viewModel.selectedHostId.collectAsStateWithLifecycle()
    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val activeHost = hosts.firstOrNull { it.id == selectedHostId } ?: hosts.firstOrNull()

    var expandedTaskId by remember { mutableStateOf<String?>(null) }
    var confirmInitStorage by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Automation Center",
                subtitle = "Task Engine with real step-based progress & live logs",
                trailing = {
                    if (tasks.isNotEmpty()) {
                        IconButton(onClick = { viewModel.automationEngine.clearFinished() }) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear finished tasks", tint = TextSecondary)
                        }
                    }
                }
            )
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (activeHost != null) "Target Host: ${activeHost.name} (${activeHost.address}:${activeHost.sshPort})"
                    else "No host configured yet",
                    style = MaterialTheme.typography.titleSmall,
                    color = LuminousCyan
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = activeHost != null,
                        onClick = { activeHost?.let { viewModel.probeRemoteHost(it) } },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.HealthAndSafety, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run Env Audit")
                    }
                    OutlinedButton(
                        enabled = activeHost != null,
                        onClick = { activeHost?.let { viewModel.runPortConflictScanTask(it) } },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.NetworkCheck, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Ports")
                    }
                    OutlinedButton(
                        enabled = activeHost != null,
                        onClick = { confirmInitStorage = true },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.FolderCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Init Storage")
                    }
                    OutlinedButton(
                        onClick = { onNavigate("diagnostics") },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Diagnostics")
                    }
                }
            }
        }

        if (localTasks.isNotEmpty()) {
            item {
                Text("Termux Server Tasks (${localTasks.size})", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
            }
            items(localTasks, key = { "lt_${it.id}" }) { lt ->
                val isRunning = lt.status.equals("RUNNING", ignoreCase = true)
                val accent = when (lt.status.uppercase()) {
                    "COMPLETED", "DONE" -> StatusRunning
                    "FAILED", "ERROR" -> StatusError
                    "CANCELLED" -> StatusStopped
                    else -> LuminousCyan
                }
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(lt.title, style = MaterialTheme.typography.titleSmall)
                            Text("${lt.type} • ${lt.status}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        if (isRunning) {
                            IconButton(onClick = { viewModel.cancelLocalTask(lt.id) }) {
                                Icon(Icons.Outlined.Cancel, contentDescription = "Cancel server task", tint = StatusError)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (lt.progressPct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(5.dp),
                        color = accent
                    )
                    Spacer(Modifier.height(4.dp))
                    val speedText = if (lt.speedBps > 0) "${DeviceTelemetry.formatBytes(lt.speedBps)}/s" else ""
                    val etaText = lt.etaSec?.let { sec ->
                        val fmt = when {
                            sec >= 3600L -> "${sec / 3600}h ${(sec % 3600) / 60}m"
                            sec >= 60L -> "${sec / 60}m ${sec % 60}s"
                            else -> "${sec}s"
                        }
                        " • ETA $fmt"
                    } ?: ""
                    Text(
                        "${lt.progressPct}% ${if (speedText.isNotBlank()) "• $speedText" else ""}$etaText — ${lt.message}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = TextMuted
                    )
                    if (!lt.error.isNullOrBlank()) {
                        Text(lt.error, style = MaterialTheme.typography.labelSmall, color = StatusError)
                    }
                }
            }
        }

        if (localWsEvents.isNotEmpty()) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Live Server Events (/ws)", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                    Spacer(Modifier.height(6.dp))
                    localWsEvents.take(10).forEach { ev ->
                        Text(
                            ev,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = TextSecondary,
                            maxLines = 2
                        )
                    }
                }
            }
        }

        if (tasks.isEmpty() && localTasks.isEmpty()) {
            item {
                EmptyWorkstationState(
                    icon = Icons.Outlined.AutoMode,
                    title = "No Automation Tasks Yet",
                    description = "Run an Environment Audit, Port Scan, Storage Initialization, or VM lifecycle action to monitor real execution progress here."
                )
            }
        } else {
            items(tasks, key = { it.id }) { task ->
                TaskCard(
                    task = task,
                    expanded = expandedTaskId == task.id,
                    onToggleExpand = {
                        expandedTaskId = if (expandedTaskId == task.id) null else task.id
                    },
                    onCancel = { viewModel.automationEngine.cancelTask(task.id) }
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (confirmInitStorage && activeHost != null) {
        AlertDialog(
            onDismissRequest = { confirmInitStorage = false },
            title = { Text("Initialize Storage Directories?") },
            text = {
                Text("Creates MoonVM folders (VirtualDisks, ISOs, Snapshots, logs, config, backups) under ${activeHost.storageRoot ?: "~/MoonVM"} on '${activeHost.name}'. Existing files are preserved.")
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.runInitStorageTask(activeHost)
                    confirmInitStorage = false
                }) { Text("Initialize") }
            },
            dismissButton = {
                TextButton(onClick = { confirmInitStorage = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun TaskCard(
    task: AutomationTask,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onCancel: () -> Unit
) {
    val (dot, bg) = when (task.status) {
        AutomationTaskStatus.COMPLETED -> StatusRunning to StatusRunningContainer
        AutomationTaskStatus.RUNNING -> LuminousCyan to ElectricBlue.copy(alpha = 0.2f)
        AutomationTaskStatus.PENDING -> StatusWarning to StatusWarningContainer
        AutomationTaskStatus.FAILED -> StatusError to StatusErrorContainer
        AutomationTaskStatus.CANCELLED -> StatusStopped to StatusStoppedContainer
    }
    GlassCard(modifier = Modifier.fillMaxWidth(), onClick = onToggleExpand) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(task.title, style = MaterialTheme.typography.titleSmall)
                Text("${task.type.label} • ${task.target}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(task.status.label.uppercase(), dot, bg)
                if (task.status == AutomationTaskStatus.RUNNING) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Outlined.Cancel, contentDescription = "Cancel task", tint = StatusError)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { task.progressFraction },
            modifier = Modifier.fillMaxWidth().height(5.dp),
            color = dot
        )
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "Step ${task.completedSteps}/${task.totalSteps}: ${task.currentStepLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                modifier = Modifier.weight(1f),
                maxLines = 1
            )
            Text(
                "${task.startedAt} → ${task.finishedAt}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = TextMuted
            )
        }
        if (!task.errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(task.errorMessage, style = MaterialTheme.typography.bodySmall, color = StatusError)
        }
        if (expanded && task.logs.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = TerminalBackground,
                border = BorderStroke(1.dp, GlassBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = task.logs.joinToString("\n"),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = LuminousCyan,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
fun ErrorCenterScreen(
    viewModel: MoonVmViewModel,
    onNavigate: (String) -> Unit
) {
    val context = LocalContext.current
    val errors by viewModel.errorRecords.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf("ACTIVE") }

    val shown = when (filter) {
        "ACTIVE" -> errors.filterNot { it.resolved }
        "RESOLVED" -> errors.filter { it.resolved }
        else -> errors
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Error Center",
                subtitle = "Classified failures with possible causes, suggested fixes & Terminal hints",
                trailing = {
                    if (errors.isNotEmpty()) {
                        IconButton(onClick = { viewModel.errorManager.clearResolved() }) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear resolved", tint = TextSecondary)
                        }
                    }
                }
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filter == "ACTIVE", onClick = { filter = "ACTIVE" }, label = { Text("Active (${errors.count { !it.resolved }})") })
                FilterChip(selected = filter == "RESOLVED", onClick = { filter = "RESOLVED" }, label = { Text("Resolved (${errors.count { it.resolved }})") })
                FilterChip(selected = filter == "ALL", onClick = { filter = "ALL" }, label = { Text("All (${errors.size})") })
            }
        }

        if (shown.isEmpty()) {
            item {
                EmptyWorkstationState(
                    icon = Icons.Outlined.CheckCircleOutline,
                    title = if (filter == "ACTIVE") "No Active Errors" else "No Records Here",
                    description = "All runtime operations are clear. Any SSH, QEMU, VNC, SFTP, or dependency errors will appear here with fix guidance."
                )
            }
        } else {
            items(shown, key = { it.id }) { err ->
                val (dot, bg) = when {
                    err.resolved -> StatusRunning to StatusRunningContainer
                    err.severity == ErrorSeverity.CRITICAL -> StatusError to StatusErrorContainer
                    err.severity == ErrorSeverity.WARNING -> StatusWarning to StatusWarningContainer
                    else -> StatusError to StatusErrorContainer
                }
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                            Icon(
                                if (err.severity == ErrorSeverity.WARNING) Icons.Outlined.WarningAmber else Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = dot,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(err.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                        }
                        StatusPill(if (err.resolved) "RESOLVED" else err.code, dot, bg)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("${err.component} • ${err.timestamp}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.height(6.dp))
                    Text(err.description, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    Text("Possible Cause: ${err.possibleCause}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Text("Suggested Fix: ${err.suggestedFix}", style = MaterialTheme.typography.bodySmall, color = LuminousCyan)

                    if (!err.troubleshootingCmd.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = TerminalBackground,
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    err.troubleshootingCmd,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = LuminousCyan,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = {
                                    copyToClipboard(context, "Fix Command", err.troubleshootingCmd)
                                    viewModel.notify("Copied troubleshooting command")
                                }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy command", tint = LuminousCyan, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    if (err.relatedLogs.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Related logs:\n" + err.relatedLogs.takeLast(4).joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = TextMuted
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!err.resolved) {
                            OutlinedButton(onClick = { viewModel.errorManager.markResolved(err.id) }, modifier = Modifier.height(48.dp)) {
                                Text("Mark Resolved")
                            }
                        }
                        OutlinedButton(onClick = { onNavigate("ssh") }, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Outlined.Terminal, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Terminal")
                        }
                        TextButton(onClick = { viewModel.errorManager.dismiss(err.id) }, modifier = Modifier.height(48.dp)) {
                            Text("Dismiss", color = TextSecondary)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
fun DiagnosticsScreen(viewModel: MoonVmViewModel) {
    val context = LocalContext.current
    val localTel by viewModel.localTelemetry.collectAsStateWithLifecycle()
    val nativeRuntime by viewModel.nativeRuntimeReport.collectAsStateWithLifecycle()
    val localVms by viewModel.localVms.collectAsStateWithLifecycle()
    val remoteTel by viewModel.remoteTelemetry.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val selectedHostId by viewModel.selectedHostId.collectAsStateWithLifecycle()
    val isProbing by viewModel.isProbing.collectAsStateWithLifecycle()

    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val activeHost = hosts.firstOrNull { it.id == selectedHostId } ?: hosts.firstOrNull()
    val checks = DeviceTelemetry.buildDiagnosticChecks(localTel, remoteTel, hosts.size)
    val debianVm = localVms.firstOrNull { it.desktopPreset || it.osId?.startsWith("debian-12-desktop") == true }
    val debianState = DebianPrepState.fromRaw(debianVm?.desktopStatus)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "System Diagnostics",
                subtitle = "Real host detection: OS, arch, CPU, RAM, storage, root, KVM & ports",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = {
                            viewModel.refreshLocalTelemetry()
                            activeHost?.let { viewModel.probeRemoteHost(it) }
                        }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Re-run diagnostics", tint = LuminousCyan)
                        }
                        IconButton(onClick = {
                            shareText(context, "MoonVM Diagnostics", viewModel.buildDiagnosticReport())
                        }) {
                            Icon(Icons.Outlined.Share, contentDescription = "Export report", tint = LuminousCyan)
                        }
                    }
                }
            )
        }

        if (activeHost != null) {
            item {
                Button(
                    enabled = !isProbing,
                    onClick = { viewModel.probeRemoteHost(activeHost) },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isProbing) "Probing ${activeHost.name}..." else "Run Full Environment Probe on ${activeHost.name}")
                }
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Native Android QEMU Runtime",
                        style = MaterialTheme.typography.titleMedium,
                        color = LuminousCyan,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        label = if (nativeRuntime.nativeQemuAvailable) "READY" else "MISSING LIBS",
                        dotColor = if (nativeRuntime.nativeQemuAvailable) StatusRunning else StatusWarning,
                        containerColor = if (nativeRuntime.nativeQemuAvailable) StatusRunningContainer else StatusWarningContainer
                    )
                }
                Spacer(Modifier.height(8.dp))
                DiagRow("Primary ABI", "${nativeRuntime.primaryAbi} (${nativeRuntime.supportedAbis.joinToString("/")})")
                DiagRow("CPU Cores", nativeRuntime.cpuCores.toString())
                DiagRow("RAM Free / Total", "${DeviceTelemetry.formatBytes(nativeRuntime.availableRamBytes)} / ${DeviceTelemetry.formatBytes(nativeRuntime.totalRamBytes)}")
                DiagRow("App Storage Free / Total", "${DeviceTelemetry.formatBytes(nativeRuntime.appStorageFreeBytes)} / ${DeviceTelemetry.formatBytes(nativeRuntime.appStorageTotalBytes)}")
                DiagRow("libqemu-system-aarch64.so", if (nativeRuntime.qemuAarch64LibFound) "Found" else "Missing")
                DiagRow("libqemu-system-x86_64.so", if (nativeRuntime.qemuX8664LibFound) "Found" else "Missing")
                DiagRow("libqemu-img.so", if (nativeRuntime.qemuImgLibFound) "Found" else "Missing")
                DiagRow("UEFI Firmware", "arm64=${nativeRuntime.uefiAarch64FirmwareFound}, x86_64=${nativeRuntime.uefiX8664FirmwareFound}")
                DiagRow("/dev/kvm Access", if (nativeRuntime.kvmAccessible) "Accessible" else "Unavailable (TCG only)")
                Spacer(Modifier.height(6.dp))
                Text(
                    nativeRuntime.integrationNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Debian 12 Bookworm Desktop",
                        style = MaterialTheme.typography.titleMedium,
                        color = LuminousCyan,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        label = debianState.name,
                        dotColor = when (debianState) {
                            DebianPrepState.DESKTOP_READY, DebianPrepState.RUNNING -> StatusRunning
                            DebianPrepState.ERROR -> StatusWarning
                            else -> LuminousCyan
                        },
                        containerColor = when (debianState) {
                            DebianPrepState.DESKTOP_READY, DebianPrepState.RUNNING -> StatusRunningContainer
                            else -> StatusWarningContainer
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                DiagRow("Preparation State", debianState.label)
                DiagRow("Boot Mode", "Direct QCOW2 + Cloud-Init (No noVNC)")
                DiagRow("Core Suite Packages", "${NativeQemuRuntimeProbe.DebianSuiteSpec.coreMandatoryPackages.size} mandatory")
                DiagRow("Optional Suite Packages", "${NativeQemuRuntimeProbe.DebianSuiteSpec.optionalPackages.size} optional")
                DiagRow("Wine Strategy", "wine64 on ARM64; wine64 + wine32:i386 on AMD64")
                DiagRow("Sober (Flatpak)", "INCOMPATIBLE (No Vulkan under TCG)")
                Spacer(Modifier.height(6.dp))
                Text(
                    NativeQemuRuntimeProbe.DebianSuiteSpec.soberCompatibilityNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }

        if (remoteTel != null) {
            val r = remoteTel!!
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Remote Host Profile — ${r.sourceLabel}", style = MaterialTheme.typography.titleMedium, color = LuminousCyan)
                    Spacer(Modifier.height(8.dp))
                    DiagRow("Hostname", r.hostname)
                    DiagRow("OS / Version", r.osVersion)
                    DiagRow("Kernel", r.kernelVersion)
                    DiagRow("Architecture", r.arch)
                    DiagRow("CPU Model", r.cpuModel)
                    DiagRow("CPU Cores", r.cpuCores?.toString() ?: "N/A")
                    DiagRow("RAM Free / Total", "${DeviceTelemetry.formatBytes(r.ramAvailableBytes)} / ${DeviceTelemetry.formatBytes(r.ramTotalBytes)}")
                    DiagRow("Disk Free / Total", "${DeviceTelemetry.formatBytes(r.storageFreeBytes)} / ${DeviceTelemetry.formatBytes(r.storageTotalBytes)}")
                    DiagRow("Privileges", "root=${r.hasRoot}, sudo=${r.hasSudo}, systemd=${r.hasSystemd}, docker=${r.hasDocker}")
                    DiagRow("QEMU Binary", r.qemuBinaryPath ?: "N/A")
                    DiagRow("QEMU Version", r.qemuVersion ?: "N/A")
                    DiagRow("Accelerators", r.qemuAccelerators.joinToString(", ").ifEmpty { "N/A" })
                    DiagRow("Machine Types", r.qemuMachineTypes.take(6).joinToString(", ").ifEmpty { "N/A" })
                    DiagRow("Network Interfaces", r.networkInterfaces.joinToString(", ").ifEmpty { "N/A" })
                    DiagRow("Storage Writable", when (r.storageWritable) { true -> "Yes"; false -> "No"; null -> "N/A" })
                    DiagRow("Busy Ports", if (r.busyPorts.isEmpty()) "None" else r.busyPorts.joinToString(", "))
                }
            }
        }

        item {
            Text("Health Checks (${checks.count { it.ok }}/${checks.size} passing)", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
        }

        items(checks, key = { it.name }) { check ->
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(check.name, style = MaterialTheme.typography.titleSmall)
                        Text(check.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    StatusPill(
                        label = check.status.take(18),
                        dotColor = if (check.ok) StatusRunning else StatusWarning,
                        containerColor = if (check.ok) StatusRunningContainer else StatusWarningContainer
                    )
                }
            }
        }

        item {
            OutlinedButton(
                onClick = {
                    copyToClipboard(context, "MoonVM Diagnostics", viewModel.buildDiagnosticReport())
                    viewModel.notify("Copied diagnostic report")
                },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy Full Diagnostic Report")
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2
        )
    }
}
