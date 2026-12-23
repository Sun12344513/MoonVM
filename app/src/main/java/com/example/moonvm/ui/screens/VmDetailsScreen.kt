package com.example.moonvm.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.moonvm.model.SshSessionMode
import com.example.moonvm.model.UiState
import com.example.moonvm.model.VmConfig
import com.example.moonvm.qemu.QemuCommands
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.VmStatusPill
import com.example.moonvm.ui.components.copyToClipboard
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

private val VM_DETAIL_TABS = listOf(
    "General", "Hardware", "CPU", "Memory", "Storage", "Network", "Display", "VNC", "SSH", "Logs", "Configuration"
)

@Composable
fun VmDetailsScreen(
    viewModel: MoonVmViewModel,
    vmId: String,
    onBack: () -> Unit,
    onOpenDesktop: (VmConfig) -> Unit,
    onOpenSsh: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val vmsState by viewModel.vmsState.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val snapsState by viewModel.snapshotsState.collectAsStateWithLifecycle()

    val allVms = (vmsState as? UiState.Success)?.data ?: emptyList()
    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val snaps = (snapsState as? UiState.Success)?.data?.filter { it.vmId == vmId } ?: emptyList()
    val vm = allVms.firstOrNull { it.id == vmId }

    if (vm == null) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.height(48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Back to VMs")
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Text("VM not found or was removed.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        }
        return
    }

    val host = hosts.firstOrNull { it.id == vm.hostId } ?: hosts.firstOrNull()
    val preflightWarnings = remember(vm, allVms) { viewModel.validateVmResources(vm, allVms, existingId = vm.id) }
    var activeTab by remember { mutableStateOf("General") }
    val launchCmd = remember(vm, host) {
        if (host != null) QemuCommands.adapterFor(host.adapterEnum()).buildStartCommand(vm, host) else "No host assigned"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = LuminousCyan)
                }
                Column {
                    Text(vm.name, style = MaterialTheme.typography.headlineSmall)
                    Text("${vm.osPreset} • ${vm.architecture} • ${host?.name ?: "No host"}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
            VmStatusPill(vm.statusEnum())
        }

        // Lifecycle Action Strip
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (host != null) {
                Button(
                    onClick = { viewModel.executeVmAction(vm, host, "START") },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRunning),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start")
                }
                OutlinedButton(onClick = { viewModel.executeVmAction(vm, host, "STOP") }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.Stop, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Stop")
                }
                OutlinedButton(onClick = { viewModel.executeVmAction(vm, host, "PAUSE") }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.Pause, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pause")
                }
                OutlinedButton(onClick = { viewModel.executeVmAction(vm, host, "RESTART") }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.RestartAlt, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Restart")
                }
            }
            OutlinedButton(onClick = { onOpenDesktop(vm) }, modifier = Modifier.height(48.dp)) {
                Icon(Icons.Outlined.DesktopWindows, null, Modifier.size(16.dp), tint = LuminousCyan)
                Spacer(Modifier.width(4.dp))
                Text("Open VNC", color = LuminousCyan)
            }
        }

        if (preflightWarnings.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = StatusWarningContainer,
                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.WarningAmber, null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                        Text("Pre-flight Warnings", style = MaterialTheme.typography.titleSmall, color = StatusWarning)
                    }
                    preflightWarnings.forEach { w ->
                        Text("• $w", style = MaterialTheme.typography.bodySmall, color = StatusWarning)
                    }
                }
            }
        }

        // Section Tabs
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            VM_DETAIL_TABS.forEach { tab ->
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    label = { Text(tab) }
                )
            }
        }

        when (activeTab) {
            "General" -> GlassCard(Modifier.fillMaxWidth()) {
                DetailRow("VM Name", vm.name)
                DetailRow("Operating System", vm.osPreset)
                DetailRow("Architecture", vm.architecture)
                DetailRow("Status", vm.statusEnum().label)
                DetailRow("Target Host", host?.let { "${it.name} (${it.address}:${it.sshPort})" } ?: "Unassigned")
                DetailRow("Adapter", host?.adapterEnum()?.label ?: "N/A")
                DetailRow("Snapshots", "${snaps.size} saved")
                if (!vm.notes.isNullOrBlank()) DetailRow("Notes", vm.notes)
            }
            "Hardware" -> GlassCard(Modifier.fillMaxWidth()) {
                DetailRow("Firmware", vm.firmwareEnum().label)
                DetailRow("Boot Order", vm.bootOrder)
                DetailRow("Low-Memory Mode", if (vm.lowMemoryMode) "Enabled" else "Disabled")
                DetailRow("USB Tablet", if (vm.usbTablet) "Enabled (Absolute Pointer)" else "Disabled")
                DetailRow("Audio Device", if (vm.audioEnabled) "Enabled (ich9-intel-hda)" else "Disabled")
                DetailRow("QMP Port", if (vm.qmpPort > 0L) "tcp:127.0.0.1:${vm.qmpPort}" else "Disabled")
            }
            "CPU" -> GlassCard(Modifier.fillMaxWidth()) {
                DetailRow("Allocated vCPUs", "${vm.cpuCores}")
                DetailRow("Architecture", vm.architecture)
                DetailRow(
                    "Acceleration",
                    if (host?.kvmAvailable == true) "KVM Hardware Virtualization (-enable-kvm)"
                    else "TCG Multi-thread Software Emulation"
                )
            }
            "Memory" -> GlassCard(Modifier.fillMaxWidth()) {
                DetailRow("Allocated RAM", "${vm.ramMb} MB")
                DetailRow("Mobile Safe Mode", if (vm.lowMemoryMode) "Enabled" else "Standard")
                DetailRow("Host Limit Note", if (vm.ramMb >= 3072L) "High RAM — watch for Android OOM kill on Termux" else "Within safe mobile/server range")
            }
            "Storage" -> GlassCard(Modifier.fillMaxWidth()) {
                DetailRow("Virtual Disk Path", vm.diskPath)
                DetailRow("Disk Format", vm.diskFormatEnum().label)
                DetailRow("Attached ISO", vm.isoPath ?: "None")
                DetailRow("Boot Order", vm.bootOrder)
                DetailRow("Interface", "virtio (cache=writeback)")
            }
            "Network" -> GlassCard(Modifier.fillMaxWidth()) {
                DetailRow("Network Mode", vm.networkModeEnum().label)
                DetailRow("NIC Model", "virtio-net-pci")
                DetailRow("Port Forwards", vm.portForwards ?: "None")
            }
            "Display" -> GlassCard(Modifier.fillMaxWidth()) {
                DetailRow("Display Adapter", vm.displayAdapter)
                DetailRow("Headless Mode", if (vm.headless) "Enabled (-display none)" else "Disabled (GUI / VNC)")
                DetailRow("USB Tablet", if (vm.usbTablet) "Enabled" else "Disabled")
            }
            "VNC" -> GlassCard(Modifier.fillMaxWidth()) {
                DetailRow("VNC Endpoint", if (vm.headless) "Disabled (headless)" else "${host?.address ?: "127.0.0.1"}:${vm.vncPort}")
                DetailRow("Display Index", ":${(vm.vncPort - 5900L).coerceAtLeast(0L)}")
                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = !vm.headless,
                    onClick = { onOpenDesktop(vm) },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Outlined.DesktopWindows, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Launch Native RFB/VNC Viewer")
                }
            }
            "SSH" -> GlassCard(Modifier.fillMaxWidth()) {
                Text("Guest & Host SSH Access", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                Spacer(Modifier.height(6.dp))
                DetailRow("Host SSH", host?.let { "${it.username}@${it.address}:${it.sshPort}" } ?: "N/A")
                DetailRow("Guest Forward", vm.portForwards ?: "Add 2222:22 in Network")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (host != null) {
                        Button(
                            onClick = {
                                val cfg = viewModel.buildSshConfigForHost(host)
                                if (cfg != null) {
                                    viewModel.openSshSession(
                                        label = "Host: ${host.name}",
                                        host = host.address,
                                        port = host.sshPort.toInt(),
                                        username = host.username,
                                        authMethod = host.authMethodEnum(),
                                        password = cfg.password,
                                        privateKey = cfg.privateKey,
                                        passphrase = cfg.passphrase,
                                        mode = SshSessionMode.HOST_SSH
                                    )
                                    onOpenSsh()
                                } else {
                                    viewModel.notify("Add SSH credentials for ${host.name} first")
                                }
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Outlined.Terminal, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Host SSH")
                        }
                    }
                    OutlinedButton(onClick = onOpenSsh, modifier = Modifier.height(48.dp)) {
                        Text("Open Terminal")
                    }
                }
            }
            "Logs" -> {
                val vmLogs = logs.filter { it.message.contains(vm.name, ignoreCase = true) }.takeLast(40)
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Filtered VM Activity Logs (${vmLogs.size})", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = TerminalBackground,
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (vmLogs.isEmpty()) "No logs recorded for '${vm.name}' yet."
                            else vmLogs.joinToString("\n") { "${it.timestamp} [${it.category.label}/${it.level}] ${it.message}" },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = LuminousCyan,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            "Configuration" -> GlassCard(Modifier.fillMaxWidth()) {
                Text("Generated Safe Launch Command", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = TerminalBackground,
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = launchCmd,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = LuminousCyan,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        copyToClipboard(context, "QEMU Launch Command", launchCmd)
                        viewModel.notify("Copied QEMU launch command")
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy Command")
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}
