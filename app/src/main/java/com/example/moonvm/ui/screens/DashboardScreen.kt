package com.example.moonvm.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.moonvm.model.AdapterType
import com.example.moonvm.model.AuthMethod
import com.example.moonvm.model.HostProfile
import com.example.moonvm.model.UiState
import com.example.moonvm.model.VmStatus
import com.example.moonvm.monitor.DeviceTelemetry
import com.example.moonvm.ui.components.EmptyWorkstationState
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.MetricBarCard
import com.example.moonvm.ui.components.SectionHeader
import com.example.moonvm.ui.components.StatusPill
import com.example.moonvm.ui.components.VmStatusPill
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun DashboardScreen(
    viewModel: MoonVmViewModel,
    onNavigate: (String) -> Unit
) {
    val localTel by viewModel.localTelemetry.collectAsStateWithLifecycle()
    val remoteTel by viewModel.remoteTelemetry.collectAsStateWithLifecycle()
    val localServerStatus by viewModel.localServerStatus.collectAsStateWithLifecycle()
    val localSys by viewModel.localSystemInfo.collectAsStateWithLifecycle()
    val localVms by viewModel.localVms.collectAsStateWithLifecycle()
    val isProbing by viewModel.isProbing.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val vmsState by viewModel.vmsState.collectAsStateWithLifecycle()
    val selectedHostId by viewModel.selectedHostId.collectAsStateWithLifecycle()
    val processes by viewModel.processes.collectAsStateWithLifecycle()
    val automationTasks by viewModel.automationTasks.collectAsStateWithLifecycle()
    val errorRecords by viewModel.errorRecords.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()

    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val vms = (vmsState as? UiState.Success)?.data ?: emptyList()
    val activeHost = hosts.firstOrNull { it.id == selectedHostId } ?: hosts.firstOrNull()
    val shownTel = remoteTel ?: localTel
    val activeErrorsCount = errorRecords.count { !it.resolved }
    val runningTasksCount = automationTasks.count { it.status.name == "RUNNING" }

    var showAddHostDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Atmospheric Hero Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, GlassBorder)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Image(
                    painter = painterResource(id = R.drawable.img_moonvm_hero),
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(ObsidianCanvas.copy(alpha = 0.92f), ObsidianCanvas.copy(alpha = 0.55f))
                            )
                        )
                )
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            label = when {
                                localServerStatus.authorized -> "LOCAL API ONLINE"
                                localServerStatus.reachable -> "TOKEN NEEDED"
                                remoteTel != null -> "REMOTE LIVE"
                                else -> "SERVER OFFLINE"
                            },
                            dotColor = when {
                                localServerStatus.authorized || remoteTel != null -> StatusRunning
                                localServerStatus.reachable -> StatusWarning
                                else -> StatusError
                            },
                            containerColor = when {
                                localServerStatus.authorized || remoteTel != null -> StatusRunningContainer
                                localServerStatus.reachable -> StatusWarningContainer
                                else -> ObsidianCanvas.copy(alpha = 0.7f)
                            }
                        )
                        IconButton(
                            onClick = {
                                viewModel.refreshLocalTelemetry()
                                viewModel.checkLocalServer()
                                activeHost?.let { viewModel.probeRemoteHost(it) }
                            },
                            modifier = Modifier.testTag("dashboard_refresh_button")
                        ) {
                            if (isProbing) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = LuminousCyan, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh telemetry", tint = LuminousCyan)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Workstation Overview", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                    Text(
                        "${shownTel.sourceLabel} • ${shownTel.hostname} • ${shownTel.arch} • Uptime ${shownTel.uptimeText ?: "N/A"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onNavigate("auto_setup") },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)
                        ) {
                            Icon(Icons.Outlined.AutoFixHigh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Auto Setup")
                        }
                        OutlinedButton(onClick = { onNavigate("os_library") }) {
                            Icon(Icons.Outlined.CloudDownload, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("OS Library")
                        }
                        OutlinedButton(onClick = { onNavigate("desktop") }) {
                            Icon(Icons.Outlined.DesktopWindows, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("VNC Desktop")
                        }
                        OutlinedButton(onClick = { onNavigate("ssh") }) {
                            Icon(Icons.Outlined.Terminal, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("SSH Tabs")
                        }
                        OutlinedButton(onClick = { onNavigate("files") }) {
                            Icon(Icons.Outlined.Folder, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Files")
                        }
                        OutlinedButton(onClick = { onNavigate("automation") }) {
                            Text(if (runningTasksCount > 0) "Automation ($runningTasksCount)" else "Automation")
                        }
                        OutlinedButton(onClick = { onNavigate("diagnostics") }) {
                            Text("Diagnostics")
                        }
                        OutlinedButton(onClick = { onNavigate("errors") }) {
                            Text(
                                if (activeErrorsCount > 0) "Errors ($activeErrorsCount)" else "Errors",
                                color = if (activeErrorsCount > 0) StatusError else LuminousCyan
                            )
                        }
                    }
                }
            }
        }

        // Local Termux Automation Server Card
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = if (localServerStatus.authorized) StatusRunning.copy(alpha = 0.5f) else GlassBorder
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Termux Automation Server", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (localServerStatus.authorized && localSys != null) {
                            "${localSys!!.arch} • ${localSys!!.cpuCores} cores • QEMU ${if (localSys!!.qemuAvailable) "Ready" else "Missing"} • ${localVms.size} local VM(s)"
                        } else if (localServerStatus.reachable) {
                            "Server reachable (v${localServerStatus.serverVersion}). Enter Bearer token to connect."
                        } else {
                            localServerStatus.error ?: "Not running on ${viewModel.localApi.baseUrl}. Open Setup to initialize Termux."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (localServerStatus.authorized) LuminousCyan else TextSecondary
                    )
                }
                OutlinedButton(
                    onClick = { onNavigate(if (localServerStatus.authorized) "os_library" else "auto_setup") },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(if (localServerStatus.authorized) "New VM" else "Auto Setup")
                }
            }
        }

        if (shownTel.lowMemoryWarning) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = StatusWarningContainer,
                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = StatusWarning)
                    Text(
                        "Low memory detected (${DeviceTelemetry.formatBytes(shownTel.ramAvailableBytes)} free). Prefer headless or 256–512 MB VMs on mobile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusWarning
                    )
                }
            }
        }

        // Real Hardware Telemetry Grid (Unavailable shown explicitly, never fabricated)
        val ramProgress = if (shownTel.ramTotalBytes != null && shownTel.ramAvailableBytes != null && shownTel.ramTotalBytes > 0) {
            ((shownTel.ramTotalBytes - shownTel.ramAvailableBytes).toFloat() / shownTel.ramTotalBytes.toFloat()).coerceIn(0f, 1f)
        } else null
        val diskProgress = if (shownTel.storageTotalBytes != null && shownTel.storageFreeBytes != null && shownTel.storageTotalBytes > 0) {
            ((shownTel.storageTotalBytes - shownTel.storageFreeBytes).toFloat() / shownTel.storageTotalBytes.toFloat()).coerceIn(0f, 1f)
        } else null

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricBarCard(
                label = "CPU",
                valueText = shownTel.cpuUsagePct?.let { "${it.toInt()}%" } ?: "N/A",
                subText = "${shownTel.cpuCores ?: 0} cores • ${if (shownTel.kvmAvailable == true) "KVM" else "TCG/OS"}",
                progress = shownTel.cpuUsagePct?.div(100f),
                icon = Icons.Outlined.Speed,
                accent = LuminousCyan,
                modifier = Modifier.weight(1f)
            )
            MetricBarCard(
                label = "RAM Free",
                valueText = DeviceTelemetry.formatBytes(shownTel.ramAvailableBytes),
                subText = "of ${DeviceTelemetry.formatBytes(shownTel.ramTotalBytes)}",
                progress = ramProgress,
                icon = Icons.Outlined.Memory,
                accent = ElectricBlue,
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricBarCard(
                label = "Storage Free",
                valueText = DeviceTelemetry.formatBytes(shownTel.storageFreeBytes),
                subText = "of ${DeviceTelemetry.formatBytes(shownTel.storageTotalBytes)}",
                progress = diskProgress,
                icon = Icons.Outlined.Storage,
                accent = StatusRunning,
                modifier = Modifier.weight(1f)
            )
            MetricBarCard(
                label = "Network I/O",
                valueText = if (shownTel.netRxBytes != null) DeviceTelemetry.formatBytes(shownTel.netRxBytes) else "N/A",
                subText = "TX: ${DeviceTelemetry.formatBytes(shownTel.netTxBytes)}",
                progress = null,
                icon = Icons.Outlined.NetworkCheck,
                accent = LuminousCyan,
                modifier = Modifier.weight(1f)
            )
        }

        // Hosts Section
        SectionHeader(
            title = "Target Hosts",
            subtitle = "Termux, Linux & Docker QEMU endpoints",
            trailing = {
                OutlinedButton(
                    onClick = { showAddHostDialog = true },
                    modifier = Modifier.testTag("add_host_button")
                ) {
                    Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Host")
                }
            }
        )

        if (hosts.isEmpty()) {
            EmptyWorkstationState(
                icon = Icons.Outlined.RocketLaunch,
                title = "No Self-Hosted Target Configured",
                description = "Add your local Termux SSH host (127.0.0.1:8022) or a Linux/Docker server, or launch the Setup Wizard for install scripts.",
                action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showAddHostDialog = true }) { Text("Add Host") }
                        OutlinedButton(onClick = { viewModel.setShowWizard(true) }) { Text("Setup Wizard") }
                    }
                }
            )
        } else {
            hosts.forEach { host ->
                val isSelected = activeHost?.id == host.id
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = if (isSelected) LuminousCyan.copy(alpha = 0.6f) else GlassBorder,
                    onClick = { viewModel.selectHost(host.id) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(host.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${host.username}@${host.address}:${host.sshPort} • ${host.adapterEnum().label}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextSecondary
                            )
                            if (!host.lastSeenSummary.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(host.lastSeenSummary, style = MaterialTheme.typography.bodySmall, color = LuminousCyan)
                            }
                        }
                        Row {
                            IconButton(onClick = { viewModel.probeRemoteHost(host) }) {
                                Icon(Icons.Outlined.Refresh, contentDescription = "Probe host", tint = LuminousCyan)
                            }
                            IconButton(onClick = { viewModel.deleteHost(host.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete host", tint = TextMuted)
                            }
                        }
                    }
                    if (!viewModel.vault.hasSecret("${host.id}_pwd") && !viewModel.vault.hasSecret("${host.id}_key")) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Local secret missing on this device — re-enter credentials in Settings/Host editor to connect.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusWarning
                        )
                    }
                }
            }
        }

        // Virtual Machines Quick Strip
        SectionHeader(
            title = "Virtual Machines (${vms.size})",
            subtitle = "${vms.count { it.statusEnum() == VmStatus.RUNNING }} running",
            trailing = {
                TextButton(onClick = { onNavigate("vms") }) { Text("Manage All", color = LuminousCyan) }
            }
        )
        if (vms.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("No VMs yet. Open Virtual Machines to configure your first QEMU guest.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        } else {
            vms.take(4).forEach { vm ->
                GlassCard(modifier = Modifier.fillMaxWidth(), onClick = { onNavigate("vms") }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.Computer, null, tint = LuminousCyan)
                            Column {
                                Text(vm.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${vm.architecture} • ${vm.cpuCores} vCPU • ${vm.ramMb} MB • VNC :${vm.vncPort}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        VmStatusPill(vm.statusEnum())
                    }
                }
            }
        }

        // Managed Process Monitor
        SectionHeader(
            title = "Managed Processes",
            subtitle = "Live QEMU, SSH & VNC PIDs from probed host",
            trailing = {
                if (activeHost != null) {
                    TextButton(onClick = { viewModel.refreshRemoteProcesses(activeHost) }) {
                        Text("Poll", color = LuminousCyan)
                    }
                }
            }
        )
        if (processes.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "No active MoonVM-managed processes reported. Probe a connected host to inspect running QEMU/SSH/VNC processes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        } else {
            processes.forEach { proc ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${proc.kind} • PID ${proc.pid} (${proc.name})", style = MaterialTheme.typography.titleSmall)
                            Text("CPU ${proc.cpuPct} • MEM ${proc.memPct}", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                            Text(proc.command, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 2)
                        }
                        if (activeHost != null) {
                            IconButton(onClick = { viewModel.stopProcess(activeHost, proc.pid, force = false) }) {
                                Icon(Icons.Outlined.Stop, contentDescription = "Graceful SIGTERM stop", tint = StatusError)
                            }
                        }
                    }
                }
            }
        }
        // Recent Activity Feed
        SectionHeader(
            title = "Recent Activity",
            subtitle = "Latest automation, QEMU, SSH & system events",
            trailing = {
                TextButton(onClick = { onNavigate("logs") }) { Text("All Logs", color = LuminousCyan) }
            }
        )
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            val recent = logs.takeLast(5).reversed()
            if (recent.isEmpty()) {
                Text("No activity recorded yet.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                recent.forEach { entry ->
                    Text(
                        "${entry.timestamp} [${entry.category.label}] ${entry.message}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = TextSecondary,
                        maxLines = 2,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    if (showAddHostDialog) {
        AddHostDialog(
            onDismiss = { showAddHostDialog = false },
            onSave = { profile, pwd, key, pass ->
                viewModel.saveHost(profile, null, pwd, key, pass)
                showAddHostDialog = false
            }
        )
    }
}

@Composable
fun AddHostDialog(
    initial: HostProfile? = null,
    onDismiss: () -> Unit,
    onSave: (HostProfile, String?, String?, String?) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "Termux Localhost") }
    var adapter by remember { mutableStateOf(initial?.adapterEnum() ?: AdapterType.TERMUX) }
    var address by remember { mutableStateOf(initial?.address ?: "127.0.0.1") }
    var port by remember { mutableStateOf((initial?.sshPort ?: 8022L).toString()) }
    var user by remember { mutableStateOf(initial?.username ?: "") }
    var authMethod by remember { mutableStateOf(initial?.authMethodEnum() ?: AuthMethod.PASSWORD) }
    var password by remember { mutableStateOf("") }
    var privateKey by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Self-Hosted Target" else "Edit Host") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AdapterType.entries.forEach { t ->
                        FilterChip(
                            selected = adapter == t,
                            onClick = {
                                adapter = t
                                if (initial == null) {
                                    port = when (t) {
                                        AdapterType.TERMUX -> "8022"
                                        AdapterType.LINUX -> "22"
                                        AdapterType.DOCKER -> "2222"
                                    }
                                }
                            },
                            label = { Text(t.label) }
                        )
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Host / IP") }, singleLine = true, modifier = Modifier.weight(2f))
                    OutlinedTextField(value = port, onValueChange = { port = it.filter(Char::isDigit) }, label = { Text("SSH Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Username") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuthMethod.entries.forEach { m ->
                        FilterChip(selected = authMethod == m, onClick = { authMethod = m }, label = { Text(m.label) })
                    }
                }
                if (authMethod == AuthMethod.PASSWORD) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("SSH Password (local Keystore)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                } else {
                    OutlinedTextField(
                        value = privateKey,
                        onValueChange = { privateKey = it },
                        label = { Text("OpenSSH Private Key (local Keystore)") },
                        minLines = 3,
                        maxLines = 5
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Passphrase (optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
                Text("Secrets are encrypted on-device with Android Keystore AES-256-GCM and never uploaded to Firestore.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isNotBlank() && address.isNotBlank() && user.isNotBlank()) {
                    onSave(
                        HostProfile(
                            id = initial?.id ?: "",
                            name = name.trim(),
                            adapter = adapter.name,
                            address = address.trim(),
                            sshPort = port.toLongOrNull() ?: 8022L,
                            username = user.trim(),
                            authMethod = authMethod.name,
                            architecture = initial?.architecture ?: "aarch64",
                            vncPortBase = initial?.vncPortBase ?: 5900L
                        ),
                        password.ifEmpty { null },
                        privateKey.ifEmpty { null },
                        passphrase.ifEmpty { null }
                    )
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
