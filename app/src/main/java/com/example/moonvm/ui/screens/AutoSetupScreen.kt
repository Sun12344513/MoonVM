package com.example.moonvm.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VolumeUp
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
import androidx.compose.runtime.LaunchedEffect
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
import com.example.moonvm.automation.AutoStepStatus
import com.example.moonvm.localapi.OsCatalog
import com.example.moonvm.localapi.TermuxBridge
import com.example.moonvm.model.UiState
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.SectionHeader
import com.example.moonvm.ui.components.StatusPill
import com.example.moonvm.ui.components.copyToClipboard
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun AutoSetupScreen(
    viewModel: MoonVmViewModel,
    onNavigate: (String) -> Unit
) {
    val context = LocalContext.current
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val selectedHostId by viewModel.selectedHostId.collectAsStateWithLifecycle()
    val autoState by viewModel.autoSetupState.collectAsStateWithLifecycle()
    val serverStatus by viewModel.localServerStatus.collectAsStateWithLifecycle()
    val termuxEnv by viewModel.termuxEnv.collectAsStateWithLifecycle()

    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val activeHost = hosts.firstOrNull { it.id == selectedHostId } ?: hosts.firstOrNull()
    val hasSshCreds = activeHost != null && viewModel.buildSshConfigForHost(activeHost) != null

    val linuxCatalog = remember {
        OsCatalog.entries.filter { !it.requiresUserSuppliedIso && (it.officialIsoUrl != null || it.isoIndexUrl != null) }
    }
    var selectedOs by remember {
        mutableStateOf(OsCatalog.defaultCloudImage())
    }
    var vmName by remember { mutableStateOf("Debian 12 Desktop") }
    var cpuCores by remember { mutableStateOf("2") }
    var ramMb by remember { mutableStateOf("2048") }
    var diskGb by remember { mutableStateOf("16") }
    var customCmd by remember { mutableStateOf("ls -la ~/MoonVM/VirtualDisks ~/MoonVM/ISOs ~/MoonVM/scripts") }

    val logScroll = rememberScrollState()
    LaunchedEffect(autoState.outputLines.size) {
        logScroll.animateScrollTo(logScroll.maxValue)
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshTermuxStatus()
        viewModel.notify(
            if (granted) "Termux RUN_COMMAND permission granted!"
            else "Permission denied. Enable it in Android App Info -> Permissions or use connected SSH host."
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionHeader(
            title = "Auto Setup & Commands",
            subtitle = "No Root • No ADB • User-space Termux automation (packages, scripts, Local API, OS ISO & QCOW2)"
        )

        // Target Status Card
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = if (serverStatus.authorized || hasSshCreds) LuminousCyan.copy(alpha = 0.45f) else StatusWarning.copy(alpha = 0.5f)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        when {
                            activeHost != null -> "Target: ${activeHost.name} (${activeHost.address}:${activeHost.sshPort})"
                            serverStatus.authorized -> "Local API Ready (No SSH host needed)"
                            else -> "No Termux SSH host configured"
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        when {
                            hasSshCreds -> "SSH connected — API token syncs automatically • No Root • No ADB"
                            serverStatus.authorized -> "Local Automation Server is ONLINE! You can create VMs in OS Library or tap Create VM directly."
                            termuxEnv.runCommandPermissionGranted -> "RUN_COMMAND intent ready • No Root • No ADB"
                            else -> "Connect Termux SSH (auto-syncs API token) or allow RUN_COMMAND."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasSshCreds || serverStatus.authorized) LuminousCyan else StatusWarning
                    )
                }
                StatusPill(
                    label = if (serverStatus.authorized) "API ONLINE" else "API OFFLINE",
                    dotColor = if (serverStatus.authorized) StatusRunning else StatusError,
                    containerColor = if (serverStatus.authorized) StatusRunningContainer else StatusErrorContainer
                )
            }
            if (hosts.size > 1) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    hosts.forEach { h ->
                        FilterChip(
                            selected = activeHost?.id == h.id,
                            onClick = { viewModel.selectHost(h.id) },
                            label = { Text(h.name) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasSshCreds) {
                    OutlinedButton(
                        onClick = { viewModel.syncTermuxTokenFromActiveHost() },
                        modifier = Modifier.height(48.dp).testTag("auto_sync_token_ssh_button")
                    ) {
                        Text("Auto-Sync API Token via SSH")
                    }
                } else {
                    OutlinedButton(
                        onClick = { onNavigate("ssh") },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Open SSH Terminal")
                    }
                }
                if (serverStatus.authorized) {
                    Button(
                        onClick = { onNavigate("os_library") },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Create VM (OS Library)")
                    }
                }
                if (!termuxEnv.runCommandPermissionGranted && termuxEnv.termuxInstalled && !serverStatus.authorized) {
                    OutlinedButton(
                        onClick = { permLauncher.launch(TermuxBridge.RUN_COMMAND_PERMISSION) },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Allow Termux RUN_COMMAND")
                    }
                }
            }
        }

        // OS & VM Auto-Provision Configuration
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("OS Package & VM Spec", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                linuxCatalog.forEach { os ->
                    FilterChip(
                        selected = selectedOs.id == os.id,
                        onClick = {
                            selectedOs = os
                            vmName = os.name.substringBefore(" (")
                            ramMb = os.recommendedRamMb.toString()
                            diskGb = os.minDiskGb.toString()
                        },
                        label = { Text("${os.name} (${os.architecture})") }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = vmName,
                onValueChange = { vmName = it },
                label = { Text("VM Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = cpuCores,
                    onValueChange = { cpuCores = it.filter(Char::isDigit) },
                    label = { Text("vCPU") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = ramMb,
                    onValueChange = { ramMb = it.filter(Char::isDigit) },
                    label = { Text("RAM MB") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = diskGb,
                    onValueChange = { diskGb = it.filter(Char::isDigit) },
                    label = { Text("Disk GB") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (selectedOs.imageFormat.lowercase() != "iso")
                    "Fast pre-built ${selectedOs.imageFormat.uppercase()} -> ~/MoonVM/VirtualDisks/${selectedOs.isoFilename} (no slow ISO install!)"
                else
                    "Saves ISO to ~/MoonVM/ISOs/${selectedOs.isoFilename} and creates QCOW2 disk in ~/MoonVM/VirtualDisks/.",
                style = MaterialTheme.typography.labelSmall,
                color = LuminousCyan
            )
            selectedOs.defaultLogin?.let { login ->
                Spacer(Modifier.height(2.dp))
                Text(
                    "Verified: ${selectedOs.sourceLabel} • Login: $login",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(
                enabled = hasSshCreds && !autoState.running,
                onClick = {
                    activeHost?.let { host ->
                        viewModel.runFullAutoSetup(
                            host = host,
                            entry = selectedOs,
                            vmName = vmName,
                            cpuCores = cpuCores.toIntOrNull() ?: 2,
                            ramMb = ramMb.toIntOrNull() ?: selectedOs.recommendedRamMb,
                            diskGb = diskGb.toIntOrNull() ?: selectedOs.minDiskGb
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("run_full_auto_setup_button")
            ) {
                if (autoState.running) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(autoState.activeLabel.ifBlank { "Running..." })
                } else {
                    Icon(Icons.Outlined.RocketLaunch, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Run Full Auto Setup (1-Tap)")
                }
            }
            if (autoState.running) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { viewModel.cancelAutoSetup() },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Outlined.Cancel, null, tint = StatusError, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cancel Running Task", color = StatusError)
                }
            }
        }

        // 4-Step Individual Actions & Progress Checklist
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Individual Auto Actions", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            autoState.steps.forEach { st ->
                val tint = when (st.status) {
                    AutoStepStatus.OK -> StatusRunning
                    AutoStepStatus.ERROR -> StatusError
                    AutoStepStatus.RUNNING -> LuminousCyan
                    AutoStepStatus.IDLE -> TextMuted
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (st.status) {
                        AutoStepStatus.RUNNING -> CircularProgressIndicator(Modifier.size(16.dp), color = LuminousCyan, strokeWidth = 2.dp)
                        AutoStepStatus.OK -> Icon(Icons.Outlined.CheckCircleOutline, null, tint = tint, modifier = Modifier.size(18.dp))
                        AutoStepStatus.ERROR -> Icon(Icons.Outlined.ErrorOutline, null, tint = tint, modifier = Modifier.size(18.dp))
                        AutoStepStatus.IDLE -> Icon(Icons.Outlined.AutoFixHigh, null, tint = tint, modifier = Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(st.title, style = MaterialTheme.typography.bodySmall)
                        if (st.detail.isNotBlank()) {
                            Text(st.detail, style = MaterialTheme.typography.labelSmall, color = tint)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    enabled = hasSshCreds && !autoState.running,
                    onClick = { activeHost?.let { viewModel.runAutoSetupPackages(it) } },
                    modifier = Modifier.height(48.dp)
                ) { Text("1. Install Pkgs") }
                OutlinedButton(
                    enabled = hasSshCreds && !autoState.running,
                    onClick = { activeHost?.let { viewModel.runAutoDeployScripts(it) } },
                    modifier = Modifier.height(48.dp)
                ) { Text("2. Create Scripts") }
                Button(
                    enabled = hasSshCreds && !autoState.running,
                    onClick = { activeHost?.let { viewModel.runAutoStartServer(it) } },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRunning),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("3. Start Server")
                }
                OutlinedButton(
                    enabled = hasSshCreds && !autoState.running,
                    onClick = {
                        activeHost?.let {
                            viewModel.runAutoProvisionOs(
                                it,
                                selectedOs,
                                vmName,
                                cpuCores.toIntOrNull() ?: 2,
                                ramMb.toIntOrNull() ?: selectedOs.recommendedRamMb,
                                diskGb.toIntOrNull() ?: selectedOs.minDiskGb
                            )
                        }
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.CloudDownload, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (selectedOs.imageFormat.lowercase() != "iso") "4. Get Cloud IMG" else "4. Get OS + Disk")
                }
                OutlinedButton(
                    enabled = hasSshCreds && !autoState.running,
                    onClick = { activeHost?.let { viewModel.runInstallFullXfceDesktop(it) } },
                    modifier = Modifier.height(48.dp).testTag("install_full_xfce_button")
                ) {
                    Icon(Icons.Outlined.DesktopWindows, null, tint = LuminousCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Full XFCE (No noVNC)", color = LuminousCyan)
                }
                OutlinedButton(
                    enabled = !autoState.running,
                    onClick = { viewModel.startRemoteVmAudio(activeHost) },
                    modifier = Modifier.height(48.dp).testTag("start_vm_audio_button")
                ) {
                    Icon(Icons.Outlined.VolumeUp, null, tint = StatusRunning, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start VM Audio", color = StatusRunning)
                }
                OutlinedButton(
                    enabled = hasSshCreds && !autoState.running,
                    onClick = { activeHost?.let { viewModel.runAutoStopServer(it) } },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.Stop, null, tint = StatusError, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Stop Server", color = StatusError)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onNavigate("vms") }, modifier = Modifier.height(48.dp)) {
                    Text("Open Virtual Machines", color = LuminousCyan)
                }
                TextButton(onClick = {
                    val res = TermuxBridge.dispatchTermuxCommand(context, TermuxBridge.ONE_LINE_BOOTSTRAP_CMD)
                    res.onSuccess { viewModel.notify(it) }
                        .onFailure { viewModel.notify(it.message ?: "Termux launch blocked") }
                }, modifier = Modifier.height(48.dp)) {
                    Text("Send via Termux Intent", color = TextSecondary)
                }
            }
        }

        // Custom Auto Command Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Quick Auto Command", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = customCmd,
                onValueChange = { customCmd = it },
                label = { Text("Termux Bash Command") },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = hasSshCreds && !autoState.running && customCmd.isNotBlank(),
                    onClick = { activeHost?.let { viewModel.runAutoCustomCommand(it, customCmd) } },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.Terminal, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Run via SSH")
                }
                OutlinedButton(
                    enabled = customCmd.isNotBlank(),
                    onClick = {
                        val res = TermuxBridge.dispatchTermuxCommand(context, customCmd)
                        res.onSuccess { viewModel.notify("Dispatched to Termux app") }
                            .onFailure { viewModel.notify(it.message ?: "Blocked by Termux permissions") }
                    },
                    modifier = Modifier.height(48.dp)
                ) { Text("Termux App", maxLines = 1) }
            }
        }

        // Live Streaming Output Console
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Live Command Output (${autoState.outputLines.size})", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                Row {
                    IconButton(onClick = {
                        copyToClipboard(context, "MoonVM Auto Setup Log", autoState.outputLines.joinToString("\n"))
                        viewModel.notify("Copied output log")
                    }) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy log", tint = LuminousCyan)
                    }
                    IconButton(onClick = { viewModel.clearAutoSetupLogs() }) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear log", tint = TextSecondary)
                    }
                }
            }
            if (!autoState.lastError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = StatusWarningContainer,
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                ) {
                    Text(
                        autoState.lastError.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusError,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = TerminalBackground,
                border = BorderStroke(1.dp, GlassBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = 320.dp)
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(logScroll)
                        .padding(10.dp)
                ) {
                    Text(
                        if (autoState.outputLines.isEmpty()) "Tap 'Run Full Auto Setup' or an individual action to stream live Termux output here."
                        else autoState.outputLines.joinToString("\n"),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = if (autoState.outputLines.isEmpty()) TextMuted else Color(0xFFD5E3F0)
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
