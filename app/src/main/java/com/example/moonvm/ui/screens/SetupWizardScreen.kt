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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.data.ScriptBundleGenerator
import com.example.moonvm.model.AdapterType
import com.example.moonvm.model.AuthMethod
import com.example.moonvm.model.HostProfile
import com.example.moonvm.model.UiState
import com.example.moonvm.model.VncScaling
import com.example.moonvm.model.WorkspacePrefs
import com.example.moonvm.monitor.DeviceTelemetry
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.StatusPill
import com.example.moonvm.ui.components.copyToClipboard
import com.example.moonvm.ui.components.shareText
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun SetupWizardScreen(
    viewModel: MoonVmViewModel,
    userEmail: String,
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val localTel by viewModel.localTelemetry.collectAsStateWithLifecycle()
    val remoteTel by viewModel.remoteTelemetry.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val hostTreeUri by viewModel.hostTreeUri.collectAsStateWithLifecycle()

    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()

    var step by remember { mutableIntStateOf(1) }
    val totalSteps = 9

    var selectedAdapter by remember { mutableStateOf(AdapterType.TERMUX) }
    var hostName by remember { mutableStateOf("Local Termux Phone") }
    var hostAddr by remember { mutableStateOf("127.0.0.1") }
    var sshPort by remember { mutableStateOf("8022") }
    var sshUser by remember { mutableStateOf("u0_a") }
    var sshPassword by remember { mutableStateOf("") }
    var vncBasePort by remember { mutableStateOf("5900") }
    var defaultScaling by remember { mutableStateOf(VncScaling.FIT) }
    var lowMemWarnMb by remember { mutableStateOf("768") }
    var selectedScriptIdx by remember { mutableIntStateOf(0) }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.setHostTreeUri(uri)
            viewModel.notify("Host storage folder connected")
        }
    }

    val stepTitle = when (step) {
        1 -> "Detect Environment"
        2 -> "Dependencies & Scripts"
        3 -> "Configure Storage"
        4 -> "Configure QEMU Profile"
        5 -> "Configure VNC Display"
        6 -> "Configure SSH Host"
        7 -> "Account & Cloud Sync"
        8 -> "Run Diagnostics"
        else -> "Launch MoonVM"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("SETUP WIZARD • STEP $step/$totalSteps", style = MaterialTheme.typography.labelMedium, color = LuminousCyan)
                Text(stepTitle, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
            }
            TextButton(onClick = {
                viewModel.savePreferences(WorkspacePrefs(setupCompleted = true, defaultAdapter = selectedAdapter.name))
                onFinish()
            }) {
                Text("Skip", color = TextSecondary)
            }
        }

        LinearProgressIndicator(
            progress = { step / totalSteps.toFloat() },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = LuminousCyan,
            trackColor = SlateSurface
        )

        when (step) {
            1 -> {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Automatic Environment Detection", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    WizardStatRow("OS", localTel.osVersion)
                    WizardStatRow("Architecture", localTel.arch)
                    WizardStatRow("CPU Cores", "${localTel.cpuCores ?: 0}")
                    WizardStatRow("Free / Total RAM", "${DeviceTelemetry.formatBytes(localTel.ramAvailableBytes)} / ${DeviceTelemetry.formatBytes(localTel.ramTotalBytes)}")
                    WizardStatRow("Free Storage", DeviceTelemetry.formatBytes(localTel.storageFreeBytes))
                    WizardStatRow("Termux App", if (localTel.termuxDetected == true) "Detected" else "Not detected locally")
                    if (localTel.lowMemoryWarning) {
                        Spacer(Modifier.height(8.dp))
                        StatusPill("LOW MEMORY HEADROOM", StatusWarning, StatusWarningContainer)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Choose Self-Hosted Target Adapter", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AdapterType.entries.forEach { adapter ->
                            FilterChip(
                                selected = selectedAdapter == adapter,
                                onClick = {
                                    selectedAdapter = adapter
                                    when (adapter) {
                                        AdapterType.TERMUX -> { hostName = "Local Termux Phone"; hostAddr = "127.0.0.1"; sshPort = "8022" }
                                        AdapterType.LINUX -> { hostName = "Debian/Ubuntu Host"; hostAddr = "192.168.1.10"; sshPort = "22" }
                                        AdapterType.DOCKER -> { hostName = "Docker MoonVM Host"; hostAddr = "127.0.0.1"; sshPort = "2222" }
                                    }
                                },
                                label = { Text(adapter.label) }
                            )
                        }
                    }
                }
            }
            2 -> {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Self-Hosted QEMU Companion Scripts", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Android isolates raw QEMU binaries from APKs. Copy or share the installer script into Termux, Linux, or Docker (zero root required on Termux).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScriptBundleGenerator.allAssets.forEachIndexed { idx, asset ->
                            FilterChip(
                                selected = selectedScriptIdx == idx,
                                onClick = { selectedScriptIdx = idx },
                                label = { Text(asset.filename) }
                            )
                        }
                    }
                    val asset = ScriptBundleGenerator.allAssets[selectedScriptIdx]
                    Spacer(Modifier.height(8.dp))
                    Text(asset.description, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = TerminalBackground,
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = asset.content,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color(0xFFD5E3F0),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = {
                            copyToClipboard(context, asset.filename, asset.content)
                            viewModel.notify("Copied ${asset.filename}")
                        }) {
                            Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy")
                        }
                        OutlinedButton(onClick = { shareText(context, asset.filename, asset.content) }) {
                            Icon(Icons.Outlined.Share, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export")
                        }
                    }
                }
            }
            3 -> {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Host Storage (Android SAF)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "MoonVM uses Android's zero-permission Storage Access Framework. Pick Download or any Termux-shared folder. Inside Termux, run:\n\ntermux-setup-storage",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    if (hostTreeUri != null) {
                        StatusPill("FOLDER CONNECTED", StatusRunning, StatusRunningContainer)
                        Spacer(Modifier.height(6.dp))
                        Text(hostTreeUri.toString(), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(10.dp))
                    }
                    Button(onClick = { safFolderLauncher.launch(null) }) {
                        Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (hostTreeUri == null) "Select Allowed Folder" else "Change Allowed Folder")
                    }
                }
            }
            4 -> {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("QEMU Mobile & Server Profile", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        when (selectedAdapter) {
                            AdapterType.TERMUX -> "Termux mode enforces rootless user-mode networking (SLIRP), TCG multi-threaded emulation, and warns before allocating excessive RAM."
                            AdapterType.LINUX -> "Linux mode probes /dev/kvm for hardware acceleration and falls back cleanly to TCG emulation when unavailable."
                            AdapterType.DOCKER -> "Docker mode maps SSH/VNC ports cleanly and uses KVM only when /dev/kvm is passed into the container."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = lowMemWarnMb,
                        onValueChange = { lowMemWarnMb = it.filter(Char::isDigit) },
                        label = { Text("Low-memory warning threshold (MB)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            5 -> {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("VNC Remote Desktop Defaults", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = vncBasePort,
                        onValueChange = { vncBasePort = it.filter(Char::isDigit) },
                        label = { Text("Base VNC TCP port (default 5900)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Default Scaling", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VncScaling.entries.forEach { mode ->
                            FilterChip(
                                selected = defaultScaling == mode,
                                onClick = { defaultScaling = mode },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }
            }
            6 -> {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Add Primary SSH Host", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("Password is encrypted locally in Android Keystore — never synced to Firestore.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value = hostName, onValueChange = { hostName = it }, label = { Text("Host Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = hostAddr, onValueChange = { hostAddr = it }, label = { Text("Host / IP") }, singleLine = true, modifier = Modifier.weight(2f))
                        OutlinedTextField(value = sshPort, onValueChange = { sshPort = it.filter(Char::isDigit) }, label = { Text("Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = sshUser, onValueChange = { sshUser = it }, label = { Text("SSH Username (run whoami in Termux)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sshPassword,
                        onValueChange = { sshPassword = it },
                        label = { Text("SSH Password (optional now)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = {
                        viewModel.saveHost(
                            profile = HostProfile(
                                name = hostName.ifBlank { "Local Termux" },
                                adapter = selectedAdapter.name,
                                address = hostAddr.ifBlank { "127.0.0.1" },
                                sshPort = sshPort.toLongOrNull() ?: 8022L,
                                username = sshUser.ifBlank { "user" },
                                vncPortBase = vncBasePort.toLongOrNull() ?: 5900L,
                                architecture = localTel.arch,
                                authMethod = AuthMethod.PASSWORD.name
                            ),
                            existingId = null,
                            password = sshPassword,
                            privateKey = null,
                            passphrase = null
                        )
                    }) {
                        Text("Save Host Profile")
                    }
                }
            }
            7 -> {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Google Cloud Sync Ready", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    StatusPill("AUTHENTICATED", StatusRunning, StatusRunningContainer)
                    Spacer(Modifier.height(10.dp))
                    Text("Signed in as: $userEmail", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Synced to your private Firestore workspace: host metadata, VM configs, disk/ISO/snapshot records, SSH bookmarks, and preferences. Private keys and passwords stay exclusively on-device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
            8 -> {
                val checks = DeviceTelemetry.buildDiagnosticChecks(localTel, remoteTel, hosts.size)
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("System Diagnostics", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    checks.forEach { chk ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (chk.ok) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = if (chk.ok) StatusRunning else StatusWarning,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(chk.name, style = MaterialTheme.typography.titleSmall)
                                    Text(chk.status, style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                                }
                                Text(chk.detail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            }
                        }
                    }
                }
            }
            else -> {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("MoonVM Is Ready", style = MaterialTheme.typography.titleLarge, color = LuminousCyan)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "You can re-open this Setup Wizard or export Termux/Linux/Docker scripts anytime from Settings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            viewModel.savePreferences(
                                WorkspacePrefs(
                                    setupCompleted = true,
                                    defaultScaling = defaultScaling.name,
                                    lowMemoryWarnMb = lowMemWarnMb.toLongOrNull() ?: 768L,
                                    defaultAdapter = selectedAdapter.name,
                                    safTreeUri = hostTreeUri?.toString()
                                )
                            ) { onFinish() }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("launch_moonvm_button")
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Enter MoonVM Workstation")
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(
                onClick = { if (step > 1) step-- },
                enabled = step > 1,
                modifier = Modifier.height(48.dp)
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Back")
            }
            if (step < totalSteps) {
                Button(
                    onClick = { step++ },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier.height(48.dp).testTag("wizard_next_button")
                ) {
                    Text("Next")
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, modifier = Modifier.size(18.dp))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun WizardStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onBackground)
    }
}
