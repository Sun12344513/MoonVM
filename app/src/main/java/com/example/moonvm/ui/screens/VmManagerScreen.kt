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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Eject
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.auth.LocalAccount
import com.example.moonvm.localapi.LocalVmRecord
import com.example.moonvm.localvm.InAppVm
import com.example.moonvm.model.DiskFormat
import com.example.moonvm.model.FirmwareType
import com.example.moonvm.model.HostProfile
import com.example.moonvm.model.NetworkMode
import com.example.moonvm.model.UiState
import com.example.moonvm.model.VmConfig
import com.example.moonvm.model.VmStatus
import com.example.moonvm.qemu.QemuCommands
import com.example.moonvm.ui.components.EmptyWorkstationState
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.SectionHeader
import com.example.moonvm.ui.components.VmStatusPill
import com.example.moonvm.ui.components.copyToClipboard
import com.example.moonvm.ui.components.shareText
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun VmManagerScreen(
    viewModel: MoonVmViewModel,
    onOpenDesktop: (VmConfig) -> Unit,
    onOpenLocalDesktop: (Int) -> Unit = {},
    onOpenDetails: (VmConfig) -> Unit = {},
    onOpenAutoSetup: () -> Unit = {},
    onOpenSsh: () -> Unit = {}
) {
    val context = LocalContext.current
    val vmsState by viewModel.vmsState.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val localVms by viewModel.localVms.collectAsStateWithLifecycle()
    val inAppVms by viewModel.inAppVms.collectAsStateWithLifecycle()
    val inAppImages by viewModel.inAppImages.collectAsStateWithLifecycle()
    val localAccounts by viewModel.localAccounts.collectAsStateWithLifecycle()
    val activeLocalAccountId by viewModel.activeLocalAccountId.collectAsStateWithLifecycle()
    val searchQuery by viewModel.globalSearch.collectAsStateWithLifecycle()

    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val allVms = (vmsState as? UiState.Success)?.data ?: emptyList()
    val vms = if (searchQuery.isBlank()) allVms else allVms.filter {
        it.name.contains(searchQuery, true) || it.osPreset.contains(searchQuery, true)
    }
    val filteredLocalVms = if (searchQuery.isBlank()) localVms else localVms.filter {
        it.name.contains(searchQuery, true) || it.osPreset.contains(searchQuery, true)
    }
    val filteredInAppVms = if (searchQuery.isBlank()) inAppVms else inAppVms.filter {
        it.name.contains(searchQuery, true) || it.osPreset.contains(searchQuery, true)
    }

    var editingVm by remember { mutableStateOf<VmConfig?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showCreateInAppDialog by remember { mutableStateOf(false) }
    var managingUsersVm by remember { mutableStateOf<Pair<String, String>?>(null) }
    var createUserForVmId by remember { mutableStateOf<String?>(null) }
    var pendingDeleteVmAccount by remember { mutableStateOf<LocalAccount?>(null) }
    var consoleInAppVm by remember { mutableStateOf<InAppVm?>(null) }
    var confirmDeleteInAppVm by remember { mutableStateOf<InAppVm?>(null) }
    var previewVm by remember { mutableStateOf<VmConfig?>(null) }
    var confirmDeleteVm by remember { mutableStateOf<VmConfig?>(null) }
    var confirmForceStopVm by remember { mutableStateOf<VmConfig?>(null) }
    var confirmDeleteLocalVm by remember { mutableStateOf<LocalVmRecord?>(null) }
    var settingsLocalVm by remember { mutableStateOf<LocalVmRecord?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = ElectricBlue,
                contentColor = Color.White,
                modifier = Modifier.testTag("create_vm_fab")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Create virtual machine")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(Modifier.height(12.dp))
                SectionHeader(
                    title = "Virtual Machines",
                    subtitle = "Self-hosted In-App VMs (no Termux), plus optional Termux & remote hosts"
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showCreateInAppDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                        modifier = Modifier.height(48.dp).testTag("new_inapp_vm_button")
                    ) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New In-App VM")
                    }
                    OutlinedButton(
                        onClick = onOpenAutoSetup,
                        modifier = Modifier.height(48.dp)
                    ) { Text("Termux Setup") }
                }
            }

            if (filteredInAppVms.isNotEmpty()) {
                item {
                    Text(
                        "In-App VMs — No Termux (${filteredInAppVms.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = StatusRunning
                    )
                }
                items(filteredInAppVms, key = { "inapp_${it.id}" }) { ivm ->
                    val isRunning = ivm.status == "RUNNING"
                    val statusEnum = if (isRunning) VmStatus.RUNNING else VmStatus.STOPPED
                    val vmUserCount = localAccounts.count { it.vmId == ivm.id }
                    GlassCard(modifier = Modifier.fillMaxWidth(), borderColor = StatusRunning.copy(alpha = 0.35f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ivm.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${ivm.osPreset} • ${ivm.architecture} • App Storage (No Termux)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            VmStatusPill(statusEnum)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${ivm.cpuCores} vCPU | ${ivm.ramMb} MB RAM | ${ivm.diskGb} GB | Audio ${if (ivm.audioEnabled) "ON" else "OFF"} | Users: $vmUserCount",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = LuminousCyan
                        )
                        if (!ivm.attachedImagePath.isNullOrBlank()) {
                            Text(
                                "Image: ${ivm.attachedImagePath.substringAfterLast('/')}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextMuted,
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { viewModel.setInAppVmStatus(ivm.id, running = !isRunning) },
                                colors = ButtonDefaults.buttonColors(containerColor = if (isRunning) StatusWarning else StatusRunning),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(if (isRunning) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isRunning) "Stop" else "Boot")
                            }
                            OutlinedButton(
                                onClick = {
                                    if (!isRunning) viewModel.setInAppVmStatus(ivm.id, running = true)
                                    consoleInAppVm = ivm
                                },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Outlined.Terminal, null, tint = LuminousCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Console", color = LuminousCyan)
                            }
                            OutlinedButton(
                                onClick = { managingUsersVm = ivm.id to ivm.name },
                                modifier = Modifier.height(48.dp).testTag("inapp_vm_users_${ivm.id}")
                            ) {
                                Icon(Icons.Outlined.PersonAdd, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Users ($vmUserCount)")
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.createInAppSnapshot(ivm.id, "snap_${System.currentTimeMillis() % 100000}")
                                },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Snapshot")
                            }
                            IconButton(onClick = { confirmDeleteInAppVm = ivm }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete In-App VM", tint = StatusError)
                            }
                        }
                    }
                }
            }

            if (filteredLocalVms.isNotEmpty()) {
                item {
                    Text(
                        "Local Termux VMs (${filteredLocalVms.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = LuminousCyan
                    )
                }
                items(filteredLocalVms, key = { "local_${it.id}" }) { lvm ->
                    val statusEnum = runCatching { VmStatus.valueOf(lvm.status) }.getOrDefault(VmStatus.STOPPED)
                    GlassCard(modifier = Modifier.fillMaxWidth(), borderColor = LuminousCyan.copy(alpha = 0.35f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(lvm.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${lvm.osPreset} • ${lvm.architecture} • Local API",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            VmStatusPill(statusEnum)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val isDirectQcow2 = lvm.isoPath.isNullOrBlank()
                            if (isDirectQcow2) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = StatusRunning.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, StatusRunning.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        "DIRECT QCOW2",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = StatusRunning,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (!lvm.overlayBackingFile.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = LuminousCyan.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, LuminousCyan.copy(alpha = 0.4f))
                                ) {
                                    Text(
                                        "OVERLAY",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = LuminousCyan,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (lvm.desktopPreset || !lvm.desktopStatus.isNullOrBlank()) {
                                val badgeText = when {
                                    lvm.desktopStatus.isNullOrBlank() -> "XFCE DESKTOP"
                                    lvm.desktopStatus.contains("MISSING", ignoreCase = true) -> lvm.desktopStatus.replace('_', ' ')
                                    else -> lvm.desktopStatus.replace('_', ' ').uppercase()
                                }
                                val badgeColor = if (badgeText.contains("MISSING")) StatusWarning else ElectricBlue
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = badgeColor.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        badgeText,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = badgeColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${lvm.cpuCores} vCPU | ${lvm.ramMb} MB RAM | ${lvm.diskGb} GB | VNC :${lvm.vncPort} | SSH :${lvm.sshForwardPort} | PID ${lvm.pid ?: "N/A"}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = LuminousCyan
                        )
                        if (!lvm.overlayBackingFile.isNullOrBlank()) {
                            val backingName = lvm.overlayBackingFile.substringAfterLast('/')
                            Text(
                                "Base: $backingName (read-only)",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextMuted,
                                maxLines = 1
                            )
                        }
                        if (!lvm.seedIsoPath.isNullOrBlank()) {
                            Text(
                                "cloud-init: ${lvm.seedIsoPath.substringAfterLast('/')}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextMuted,
                                maxLines = 1
                            )
                        }
                        if (!lvm.isoPath.isNullOrBlank()) {
                            Text(
                                "ISO: ${lvm.isoPath}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextMuted,
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { viewModel.localVmAction("/api/vms/start", lvm.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = StatusRunning),
                                modifier = Modifier.height(48.dp).testTag("local_vm_start_${lvm.id}")
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Start")
                            }
                            OutlinedButton(
                                onClick = { onOpenLocalDesktop(lvm.vncPort) },
                                modifier = Modifier.height(48.dp).testTag("local_vm_open_desktop_${lvm.id}")
                            ) {
                                Icon(Icons.Outlined.DesktopWindows, null, tint = LuminousCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Open Desktop", color = LuminousCyan)
                            }
                            OutlinedButton(
                                onClick = onOpenSsh,
                                modifier = Modifier.height(48.dp).testTag("local_vm_ssh_${lvm.id}")
                            ) {
                                Icon(Icons.Outlined.Terminal, null, tint = ElectricBlue, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("SSH Terminal", color = ElectricBlue)
                            }
                            OutlinedButton(
                                onClick = { managingUsersVm = lvm.id to lvm.name },
                                modifier = Modifier.height(48.dp).testTag("local_vm_users_${lvm.id}")
                            ) {
                                Icon(Icons.Outlined.PersonAdd, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Users (${localAccounts.count { it.vmId == lvm.id }})")
                            }
                            OutlinedButton(
                                onClick = { settingsLocalVm = lvm },
                                modifier = Modifier.height(48.dp).testTag("local_vm_settings_${lvm.id}")
                            ) {
                                Icon(Icons.Outlined.Settings, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("VM Settings")
                            }
                            OutlinedButton(onClick = { viewModel.localVmAction("/api/vms/stop", lvm.id) }, modifier = Modifier.height(48.dp)) {
                                Icon(Icons.Outlined.Stop, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop")
                            }
                            OutlinedButton(onClick = { viewModel.localVmAction("/api/vms/pause", lvm.id) }, modifier = Modifier.height(48.dp)) {
                                Icon(Icons.Outlined.Pause, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Pause")
                            }
                            OutlinedButton(onClick = { viewModel.localVmAction("/api/vms/resume", lvm.id) }, modifier = Modifier.height(48.dp)) {
                                Text("Resume")
                            }
                            OutlinedButton(onClick = { viewModel.localVmAction("/api/vms/restart", lvm.id) }, modifier = Modifier.height(48.dp)) {
                                Icon(Icons.Outlined.RestartAlt, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Restart")
                            }
                            OutlinedButton(onClick = { viewModel.localVmAction("/api/vms/stop", lvm.id, force = true) }, modifier = Modifier.height(48.dp)) {
                                Icon(Icons.Outlined.PowerSettingsNew, null, tint = StatusError, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Force Off", color = StatusError)
                            }
                            if (!lvm.isoPath.isNullOrBlank()) {
                                OutlinedButton(onClick = { viewModel.localVmAction("/api/vms/eject-iso", lvm.id) }, modifier = Modifier.height(48.dp)) {
                                    Icon(Icons.Outlined.Eject, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Eject ISO")
                                }
                            }
                            IconButton(onClick = { confirmDeleteLocalVm = lvm }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete local VM", tint = StatusError)
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(4.dp))
                    Text("Synced Host VMs (${vms.size})", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
                }
            }

            if (hosts.isEmpty() && filteredLocalVms.isEmpty() && filteredInAppVms.isEmpty()) {
                item {
                    EmptyWorkstationState(
                        icon = Icons.Outlined.Code,
                        title = "No VMs Yet",
                        description = "Tap 'In-App VM' to run a persistent VM directly inside MoonVM (no Termux required), or initialize Termux Automation Server."
                    )
                }
            } else if (vms.isEmpty() && filteredLocalVms.isEmpty() && filteredInAppVms.isEmpty()) {
                item {
                    EmptyWorkstationState(
                        icon = Icons.Outlined.DesktopWindows,
                        title = "No Virtual Machines",
                        description = "Tap + to configure your first ARM64 or x86_64 QEMU virtual machine."
                    )
                }
            } else {
                items(vms, key = { it.id }) { vm ->
                    val host = hosts.firstOrNull { it.id == vm.hostId } ?: hosts.firstOrNull()
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(vm.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${vm.osPreset} • ${vm.architecture} • ${host?.name ?: "No host"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            VmStatusPill(vm.statusEnum())
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "${vm.cpuCores} vCPU  |  ${vm.ramMb} MB RAM  |  ${vm.diskFormat}  |  ${vm.firmware}  |  VNC :${vm.vncPort}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = LuminousCyan
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Disk: ${vm.diskPath}" + (if (!vm.isoPath.isNullOrBlank()) "\nISO: ${vm.isoPath}" else ""),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = TextMuted,
                            maxLines = 2
                        )
                        Spacer(Modifier.height(12.dp))

                        // Lifecycle Controls Row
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
                                    Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Start")
                                }
                                OutlinedButton(onClick = { viewModel.executeVmAction(vm, host, "STOP") }, modifier = Modifier.height(48.dp)) {
                                    Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stop")
                                }
                                OutlinedButton(onClick = { viewModel.executeVmAction(vm, host, "PAUSE") }, modifier = Modifier.height(48.dp)) {
                                    Icon(Icons.Outlined.Pause, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Pause")
                                }
                                OutlinedButton(onClick = { viewModel.executeVmAction(vm, host, "RESUME") }, modifier = Modifier.height(48.dp)) {
                                    Text("Resume")
                                }
                                OutlinedButton(onClick = { viewModel.executeVmAction(vm, host, "RESTART") }, modifier = Modifier.height(48.dp)) {
                                    Icon(Icons.Outlined.RestartAlt, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Restart")
                                }
                                OutlinedButton(onClick = { confirmForceStopVm = vm }, modifier = Modifier.height(48.dp)) {
                                    Icon(Icons.Outlined.PowerSettingsNew, null, tint = StatusError, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Force Off", color = StatusError)
                                }
                            }
                            OutlinedButton(onClick = { onOpenDesktop(vm) }, modifier = Modifier.height(48.dp)) {
                                Icon(Icons.Outlined.DesktopWindows, null, tint = LuminousCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Desktop", color = LuminousCyan)
                            }
                            OutlinedButton(
                                onClick = { managingUsersVm = vm.id to vm.name },
                                modifier = Modifier.height(48.dp).testTag("synced_vm_users_${vm.id}")
                            ) {
                                Icon(Icons.Outlined.PersonAdd, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Users (${localAccounts.count { it.vmId == vm.id }})")
                            }
                            OutlinedButton(onClick = { onOpenDetails(vm) }, modifier = Modifier.height(48.dp)) {
                                Text("Details")
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            IconButton(onClick = { previewVm = vm }) {
                                Icon(Icons.Outlined.Code, contentDescription = "Inspect QEMU command", tint = LuminousCyan)
                            }
                            IconButton(onClick = { viewModel.cloneVm(vm) }) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Clone VM", tint = TextSecondary)
                            }
                            IconButton(onClick = {
                                val exportJson = """
                                    {
                                      "name": "${vm.name}",
                                      "osPreset": "${vm.osPreset}",
                                      "architecture": "${vm.architecture}",
                                      "cpuCores": ${vm.cpuCores},
                                      "ramMb": ${vm.ramMb},
                                      "diskPath": "${vm.diskPath}",
                                      "diskFormat": "${vm.diskFormat}",
                                      "firmware": "${vm.firmware}",
                                      "networkMode": "${vm.networkMode}",
                                      "vncPort": ${vm.vncPort}
                                    }
                                """.trimIndent()
                                shareText(context, "MoonVM Config: ${vm.name}", exportJson)
                            }) {
                                Icon(Icons.Outlined.Share, contentDescription = "Export VM config", tint = TextSecondary)
                            }
                            IconButton(onClick = { editingVm = vm }) {
                                Icon(Icons.Outlined.Edit, contentDescription = "Edit VM", tint = TextSecondary)
                            }
                            IconButton(onClick = { confirmDeleteVm = vm }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete VM", tint = StatusError)
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }

    if (showCreateDialog || editingVm != null) {
        VmEditorDialog(
            hosts = hosts,
            initial = editingVm,
            onValidate = { draft -> viewModel.validateVmResources(draft, allVms, editingVm?.id) },
            onDismiss = { showCreateDialog = false; editingVm = null },
            onSave = { vm ->
                viewModel.saveVm(vm, editingVm?.id)
                showCreateDialog = false
                editingVm = null
            }
        )
    }

    previewVm?.let { vm ->
        val host = hosts.firstOrNull { it.id == vm.hostId } ?: hosts.firstOrNull()
        val cmd = if (host != null) {
            QemuCommands.adapterFor(host.adapterEnum()).buildStartCommand(vm, host)
        } else "No host assigned"
        AlertDialog(
            onDismissRequest = { previewVm = null },
            title = { Text("QEMU Command: ${vm.name}") },
            text = {
                Surface(shape = RoundedCornerShape(10.dp), color = TerminalBackground, border = BorderStroke(1.dp, GlassBorder)) {
                    Text(
                        cmd,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = LuminousCyan,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    copyToClipboard(context, "QEMU Cmd", cmd)
                    viewModel.notify("Copied QEMU command")
                    previewVm = null
                }) { Text("Copy") }
            },
            dismissButton = { TextButton(onClick = { previewVm = null }) { Text("Close") } }
        )
    }

    confirmDeleteVm?.let { vm ->
        AlertDialog(
            onDismissRequest = { confirmDeleteVm = null },
            title = { Text("Delete VM Configuration?") },
            text = { Text("Removes '${vm.name}' from MoonVM. Disk image files on the host are NOT deleted automatically.") },
            confirmButton = {
                Button(
                    onClick = { viewModel.deleteVm(vm.id); confirmDeleteVm = null },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError)
                ) { Text("Delete Config") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteVm = null }) { Text("Cancel") } }
        )
    }

    confirmForceStopVm?.let { vm ->
        val host = hosts.firstOrNull { it.id == vm.hostId }
        AlertDialog(
            onDismissRequest = { confirmForceStopVm = null },
            title = { Text("Force Shutdown '${vm.name}'?") },
            text = { Text("Sends SIGKILL immediately. Unsaved guest OS data may be lost. Prefer graceful Stop first.") },
            confirmButton = {
                Button(
                    onClick = {
                        if (host != null) viewModel.executeVmAction(vm, host, "FORCE_STOP")
                        confirmForceStopVm = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError)
                ) { Text("Force Off") }
            },
            dismissButton = { TextButton(onClick = { confirmForceStopVm = null }) { Text("Cancel") } }
        )
    }

    confirmDeleteLocalVm?.let { lvm ->
        AlertDialog(
            onDismissRequest = { confirmDeleteLocalVm = null },
            title = { Text("Delete Local VM '${lvm.name}'?") },
            text = { Text("Choose whether to remove only the VM record or also delete its QCOW2 disk image (${lvm.diskPath}).") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        viewModel.localVmAction("/api/vms/delete", lvm.id, deleteDisk = false)
                        confirmDeleteLocalVm = null
                    }) { Text("Keep Disk") }
                    Button(
                        onClick = {
                            viewModel.localVmAction("/api/vms/delete", lvm.id, deleteDisk = true)
                            confirmDeleteLocalVm = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusError)
                    ) { Text("Delete All") }
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteLocalVm = null }) { Text("Cancel") } }
        )
    }

    settingsLocalVm?.let { lvm ->
        AlertDialog(
            onDismissRequest = { settingsLocalVm = null },
            title = { Text("VM Settings: ${lvm.name}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = TerminalBackground,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "OS: ${lvm.osPreset} (${lvm.osId ?: "custom"})",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = LuminousCyan
                            )
                            Text(
                                "Arch: ${lvm.architecture} | ${lvm.cpuCores} vCPU | ${lvm.ramMb} MB RAM",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextSecondary
                            )
                            Text(
                                "Disk (${lvm.diskGb} GB): ${lvm.diskPath}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextSecondary
                            )
                            if (!lvm.overlayBackingFile.isNullOrBlank()) {
                                Text(
                                    "Backing Base (read-only): ${lvm.overlayBackingFile}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = StatusRunning
                                )
                            }
                            Text(
                                "cloud-init seed: ${lvm.seedIsoPath ?: "None"}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = if (!lvm.seedIsoPath.isNullOrBlank()) LuminousCyan else TextMuted
                            )
                            if (lvm.desktopPreset || !lvm.desktopStatus.isNullOrBlank()) {
                                Text(
                                    "Desktop status: ${lvm.desktopStatus ?: "XFCE Desktop preset"}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = ElectricBlue
                                )
                            }
                            Text(
                                "VNC Desktop: 127.0.0.1:${lvm.vncPort}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextSecondary
                            )
                            Text(
                                "Guest SSH Forward: 127.0.0.1:${lvm.sshForwardPort}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextSecondary
                            )
                        }
                    }
                    if (lvm.desktopPreset || lvm.osId?.startsWith("debian-12-desktop") == true) {
                        Text(
                            "Default Guest User: debian (per-VM password generated by cloud-init at creation, sudo NOPASSWD). Manage guest users in the VM's Users dialog. LightDM auto-logins directly into XFCE after first-boot verification passes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Text(
                        "Disk expansion uses qemu-img resize safely on stopped VMs. Data inside the overlay disk is preserved; base QCOW2 images remain untouched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Button(
                        onClick = {
                            val newSize = lvm.diskGb + 4
                            viewModel.resizeLocalVmDisk(lvm.id, newSize)
                            settingsLocalVm = null
                        },
                        enabled = lvm.status != "RUNNING",
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("expand_disk_button")
                    ) {
                        Text(
                            if (lvm.status == "RUNNING") "Stop VM to Expand Disk"
                            else "Expand Disk (+4 GB -> ${lvm.diskGb + 4} GB)"
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { settingsLocalVm = null },
                    modifier = Modifier.height(48.dp)
                ) { Text("Close") }
            }
        )
    }

    if (showCreateInAppDialog) {
        CreateInAppVmDialog(
            storedImages = inAppImages,
            onDismiss = { showCreateInAppDialog = false },
            onCreate = { n, os, a, cpu, ram, disk, audio, imagePath ->
                viewModel.createInAppVm(n, os, a, cpu, ram, disk, audio, imagePath)
            }
        )
    }

    consoleInAppVm?.let { ivm ->
        InAppVmConsoleDialog(
            vm = ivm,
            rootDir = viewModel.inAppVmStore.rootfsDir(ivm.id),
            accounts = localAccounts.filter { it.vmId == ivm.id },
            onDismiss = { consoleInAppVm = null }
        )
    }

    confirmDeleteInAppVm?.let { ivm ->
        AlertDialog(
            onDismissRequest = { confirmDeleteInAppVm = null },
            title = { Text("Delete VM '${ivm.name}'?") },
            text = { Text("Removes this VM, its files, its users, and all snapshots stored inside MoonVM app storage.") },
            confirmButton = {
                Button(
                    onClick = { viewModel.deleteInAppVm(ivm.id); confirmDeleteInAppVm = null },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError),
                    modifier = Modifier.height(48.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteInAppVm = null }, modifier = Modifier.height(48.dp)) { Text("Cancel") }
            }
        )
    }

    managingUsersVm?.let { (vmId, vmName) ->
        val vmUsers = localAccounts.filter { it.vmId == vmId }
        AlertDialog(
            onDismissRequest = { managingUsersVm = null },
            title = { Text("Users for $vmName") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Accounts created here belong only to '$vmName' and are not shared with other VMs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Button(
                        onClick = { createUserForVmId = vmId },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("vm_dialog_add_user")
                    ) {
                        Icon(Icons.Outlined.PersonAdd, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add root / admin / user")
                    }
                    if (vmUsers.isEmpty()) {
                        Text(
                            "No custom users yet for this VM.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    } else {
                        vmUsers.forEach { acc ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LocalAccountRow(
                                    account = acc,
                                    isActive = acc.id == activeLocalAccountId,
                                    onSelect = { viewModel.selectLocalAccount(acc.id) },
                                    onDelete = { pendingDeleteVmAccount = acc }
                                )
                                OutlinedButton(
                                    onClick = {
                                        val cmd = acc.buildGuestProvisionCommand()
                                        copyToClipboard(context, "VM useradd (${acc.username})", cmd)
                                        viewModel.notify("Copied Linux command for '${acc.username}'")
                                    },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy ${acc.role.cliName} cmd")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { managingUsersVm = null }, modifier = Modifier.height(48.dp)) {
                    Text("Close")
                }
            }
        )
    }

    createUserForVmId?.let { targetVmId ->
        CreateAccountDialog(
            onDismiss = { createUserForVmId = null },
            onCreate = { u, e, p, r ->
                viewModel.createLocalAccount(u, e, p, r, targetVmId = targetVmId)
            }
        )
    }

    pendingDeleteVmAccount?.let { acc ->
        AlertDialog(
            onDismissRequest = { pendingDeleteVmAccount = null },
            title = { Text("Delete user '${acc.username}'?") },
            text = { Text("Removes this ${acc.role.label} account from its VM.") },
            confirmButton = {
                Button(
                    onClick = { viewModel.deleteLocalAccount(acc.id); pendingDeleteVmAccount = null },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError),
                    modifier = Modifier.height(48.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteVmAccount = null }, modifier = Modifier.height(48.dp)) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun VmEditorDialog(
    hosts: List<HostProfile>,
    initial: VmConfig?,
    onValidate: (VmConfig) -> List<String>,
    onDismiss: () -> Unit,
    onSave: (VmConfig) -> Unit
) {
    var selectedHostId by remember { mutableStateOf(initial?.hostId ?: hosts.firstOrNull()?.id.orEmpty()) }
    var name by remember { mutableStateOf(initial?.name ?: "Debian ARM64") }
    var osPreset by remember { mutableStateOf(initial?.osPreset ?: "Debian 12") }
    var arch by remember { mutableStateOf(initial?.architecture ?: "aarch64") }
    var cpus by remember { mutableStateOf((initial?.cpuCores ?: 2L).toString()) }
    var ramMb by remember { mutableStateOf((initial?.ramMb ?: 1024L).toString()) }
    var diskPath by remember { mutableStateOf(initial?.diskPath ?: "~/MoonVM/VirtualDisks/debian.qcow2") }
    var diskFormat by remember { mutableStateOf(initial?.diskFormatEnum() ?: DiskFormat.QCOW2) }
    var isoPath by remember { mutableStateOf(initial?.isoPath ?: "") }
    var firmware by remember { mutableStateOf(initial?.firmwareEnum() ?: FirmwareType.UEFI) }
    var networkMode by remember { mutableStateOf(initial?.networkModeEnum() ?: NetworkMode.USER) }
    var portForwards by remember { mutableStateOf(initial?.portForwards ?: "2222:22") }
    var displayAdapter by remember { mutableStateOf(initial?.displayAdapter ?: "virtio-gpu-pci") }
    var vncPort by remember { mutableStateOf((initial?.vncPort ?: 5900L).toString()) }
    var qmpPort by remember { mutableStateOf((initial?.qmpPort ?: 4444L).toString()) }
    var headless by remember { mutableStateOf(initial?.headless ?: false) }
    var lowMem by remember { mutableStateOf(initial?.lowMemoryMode ?: true) }
    var usbTablet by remember { mutableStateOf(initial?.usbTablet ?: true) }
    var audio by remember { mutableStateOf(initial?.audioEnabled ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Create Virtual Machine" else "Edit VM") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hosts.isNotEmpty()) {
                    Text("Target Host", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        hosts.forEach { h ->
                            FilterChip(selected = selectedHostId == h.id, onClick = { selectedHostId = h.id }, label = { Text(h.name) })
                        }
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("VM Name") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = osPreset, onValueChange = { osPreset = it }, label = { Text("OS Preset") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = arch, onValueChange = { arch = it }, label = { Text("Arch") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = cpus, onValueChange = { cpus = it.filter(Char::isDigit) }, label = { Text("vCPU") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = ramMb, onValueChange = { ramMb = it.filter(Char::isDigit) }, label = { Text("RAM (MB)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = diskPath, onValueChange = { diskPath = it }, label = { Text("Virtual Disk Path") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiskFormat.entries.forEach { f ->
                        FilterChip(selected = diskFormat == f, onClick = { diskFormat = f }, label = { Text(f.label) })
                    }
                    FirmwareType.entries.forEach { fw ->
                        FilterChip(selected = firmware == fw, onClick = { firmware = fw }, label = { Text(fw.name) })
                    }
                }
                OutlinedTextField(
                    value = isoPath,
                    onValueChange = { isoPath = it },
                    label = { Text("ISO File Path (optional, e.g. ~/MoonVM/ISOs/debian.iso)") },
                    singleLine = true
                )
                Text("Networking", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NetworkMode.entries.forEach { nm ->
                        FilterChip(selected = networkMode == nm, onClick = { networkMode = nm }, label = { Text(nm.name) })
                    }
                }
                OutlinedTextField(value = portForwards, onValueChange = { portForwards = it }, label = { Text("Port Forwards (host:guest,...)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = vncPort, onValueChange = { vncPort = it.filter(Char::isDigit) }, label = { Text("VNC Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = qmpPort, onValueChange = { qmpPort = it.filter(Char::isDigit) }, label = { Text("QMP Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = displayAdapter, onValueChange = { displayAdapter = it }, label = { Text("Display Adapter") }, singleLine = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Headless Mode (No VNC)", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = headless, onCheckedChange = { headless = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Low-Memory Mobile Mode", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = lowMem, onCheckedChange = { lowMem = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("USB Tablet (Absolute Mouse)", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = usbTablet, onCheckedChange = { usbTablet = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Audio Device (Linux hosts)", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = audio, onCheckedChange = { audio = it })
                }
                val previewDraft = VmConfig(
                    id = initial?.id ?: "",
                    hostId = selectedHostId,
                    name = name.trim(),
                    osPreset = osPreset.trim().ifEmpty { "Linux" },
                    architecture = arch.trim().ifEmpty { "aarch64" },
                    cpuCores = (cpus.toLongOrNull() ?: 2L).coerceIn(1L, 64L),
                    ramMb = (ramMb.toLongOrNull() ?: 1024L).coerceIn(64L, 65536L),
                    diskPath = diskPath.trim(),
                    diskFormat = diskFormat.name,
                    isoPath = isoPath.trim().ifEmpty { null },
                    firmware = firmware.name,
                    networkMode = networkMode.name,
                    portForwards = portForwards.trim().ifEmpty { null },
                    displayAdapter = displayAdapter.trim().ifEmpty { "virtio-gpu-pci" },
                    vncPort = (vncPort.toLongOrNull() ?: 5900L).coerceIn(5900L, 65535L),
                    qmpPort = (qmpPort.toLongOrNull() ?: 4444L).coerceIn(0L, 65535L),
                    headless = headless,
                    lowMemoryMode = lowMem,
                    audioEnabled = audio,
                    usbTablet = usbTablet
                )
                val warnings = onValidate(previewDraft)
                if (warnings.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Pre-flight Warnings:", style = MaterialTheme.typography.labelSmall, color = StatusWarning)
                        warnings.forEach { w ->
                            Text("• $w", style = MaterialTheme.typography.bodySmall, color = StatusWarning)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && selectedHostId.isNotBlank() && diskPath.isNotBlank(),
                onClick = {
                    onSave(
                        VmConfig(
                            id = initial?.id ?: "",
                            hostId = selectedHostId,
                            name = name.trim(),
                            osPreset = osPreset.trim().ifEmpty { "Linux" },
                            architecture = arch.trim().ifEmpty { "aarch64" },
                            cpuCores = (cpus.toLongOrNull() ?: 2L).coerceIn(1L, 64L),
                            ramMb = (ramMb.toLongOrNull() ?: 1024L).coerceIn(64L, 65536L),
                            diskPath = diskPath.trim(),
                            diskFormat = diskFormat.name,
                            isoPath = isoPath.trim().ifEmpty { null },
                            bootOrder = initial?.bootOrder ?: "dc",
                            firmware = firmware.name,
                            networkMode = networkMode.name,
                            portForwards = portForwards.trim().ifEmpty { null },
                            displayAdapter = displayAdapter.trim().ifEmpty { "virtio-gpu-pci" },
                            vncPort = (vncPort.toLongOrNull() ?: 5900L).coerceIn(5900L, 65535L),
                            qmpPort = (qmpPort.toLongOrNull() ?: 4444L).coerceIn(0L, 65535L),
                            headless = headless,
                            lowMemoryMode = lowMem,
                            audioEnabled = audio,
                            usbTablet = usbTablet,
                            status = initial?.status ?: "STOPPED"
                        )
                    )
                }
            ) { Text("Save VM") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
