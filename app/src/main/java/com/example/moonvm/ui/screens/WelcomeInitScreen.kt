package com.example.moonvm.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.localapi.TermuxBridge
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.copyToClipboard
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

private data class InitStepState(val label: String, val ok: Boolean, val detail: String)

@Composable
fun WelcomeInitScreen(
    viewModel: MoonVmViewModel,
    onContinueToOsLibrary: () -> Unit,
    onContinueToDashboard: () -> Unit
) {
    val context = LocalContext.current
    val termux by viewModel.termuxEnv.collectAsStateWithLifecycle()
    val serverStatus by viewModel.localServerStatus.collectAsStateWithLifecycle()
    val sysInfo by viewModel.localSystemInfo.collectAsStateWithLifecycle()
    val localTel by viewModel.localTelemetry.collectAsStateWithLifecycle()

    var apiUrl by remember { mutableStateOf(viewModel.localApi.baseUrl) }
    var apiToken by remember { mutableStateOf(viewModel.localApi.apiToken) }
    var showTokenConfig by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshTermuxStatus()
        viewModel.checkLocalServer()
    }

    val steps = listOf(
        InitStepState("Checking environment", localTel.arch != "N/A", "${localTel.osVersion} • ${localTel.arch} • ${termux.freeStorageGb} GB free"),
        InitStepState("Preparing Termux", termux.termuxInstalled, if (termux.termuxInstalled) "com.termux detected" else "Termux not installed yet"),
        InitStepState("Automation Server reachable", serverStatus.reachable, if (serverStatus.reachable) "v${serverStatus.serverVersion} on $apiUrl" else (serverStatus.error ?: "Offline — start setup script")),
        InitStepState("API Token authenticated", serverStatus.authorized, if (serverStatus.authorized) "Bearer token verified" else "Paste token from ~/MoonVM/config/server.token"),
        InitStepState("Installing dependencies", sysInfo?.dependencies?.all { !it.required || it.installed } == true, sysInfo?.let { "${it.dependencies.count { d -> d.installed }}/${it.dependencies.size} tools ready" } ?: "Waiting for server"),
        InitStepState("QEMU Engine ready", sysInfo?.qemuAvailable == true, sysInfo?.qemuVersion ?: "Not detected yet"),
        InitStepState("Storage initialized", sysInfo != null, sysInfo?.storageRoot ?: "~/MoonVM"),
        InitStepState("System Ready", serverStatus.authorized && sysInfo?.qemuAvailable == true, if (serverStatus.authorized && sysInfo?.qemuAvailable == true) "MoonVM is ready." else "Complete pending steps above")
    )
    val allReady = serverStatus.authorized && sysInfo?.qemuAvailable == true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = LuminousCyan, modifier = Modifier.size(32.dp))
            Column {
                Text("Welcome to MoonVM", style = MaterialTheme.typography.headlineMedium)
                Text("Your personal virtual computer platform.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }

        if (allReady) {
            GlassCard(modifier = Modifier.fillMaxWidth(), borderColor = StatusRunning.copy(alpha = 0.6f)) {
                Text("MoonVM is ready.", style = MaterialTheme.typography.titleLarge, color = StatusRunning)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Local Automation Server & QEMU Engine verified on ${sysInfo?.arch}. Select an OS to create your first virtual machine.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onContinueToOsLibrary,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Create Your First Virtual Machine")
                }
            }
        } else {
            Button(
                onClick = {
                    viewModel.refreshTermuxStatus()
                    if (termux.termuxInstalled && termux.runCommandPermissionGranted && !serverStatus.reachable) {
                        viewModel.dispatchTermuxBootstrap()
                    } else {
                        viewModel.checkLocalServer()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (serverStatus.reachable) "Retry Verification" else "Initialize MoonVM")
            }
        }

        // Real 8-step Checklist (never simulates success)
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Environment Initialization Status", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
            Spacer(Modifier.height(8.dp))
            steps.forEach { st ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (st.ok) Icons.Outlined.CheckCircleOutline else Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = if (st.ok) StatusRunning else StatusWarning,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(st.label, style = MaterialTheme.typography.bodySmall)
                        Text(st.detail, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                }
            }
        }

        // Termux action helpers (honest fallback when Android/Termux blocks background RUN_COMMAND)
        if (!allReady) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Termux Bootstrap Helper", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                Spacer(Modifier.height(4.dp))
                Text(termux.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = TerminalBackground,
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            TermuxBridge.ONE_LINE_BOOTSTRAP_CMD,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = LuminousCyan,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            copyToClipboard(context, "MoonVM Termux Bootstrap", TermuxBridge.ONE_LINE_BOOTSTRAP_CMD)
                            viewModel.notify("Copied bootstrap command")
                        }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy command", tint = LuminousCyan)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!termux.termuxInstalled) {
                        OutlinedButton(onClick = { TermuxBridge.openTermuxDownloadPage(context) }, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Outlined.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Get Termux")
                        }
                    } else {
                        OutlinedButton(onClick = { TermuxBridge.openTermuxApp(context) }, modifier = Modifier.height(48.dp)) {
                            Text("Open Termux")
                        }
                    }
                    if (serverStatus.reachable && !serverStatus.authorized) {
                        OutlinedButton(onClick = { viewModel.syncTermuxTokenFromActiveHost() }, modifier = Modifier.height(48.dp)) {
                            Text("Auto-Sync via SSH")
                        }
                        OutlinedButton(onClick = { showTokenConfig = true }, modifier = Modifier.height(48.dp)) {
                            Text("Enter API Token")
                        }
                    } else {
                        TextButton(onClick = { showTokenConfig = !showTokenConfig }, modifier = Modifier.height(48.dp)) {
                            Text("Configure Server Token")
                        }
                    }
                }
                if (serverStatus.authorized && sysInfo?.qemuAvailable == false) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { viewModel.installLocalDependencies() },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusError),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("Install QEMU & Dependencies Now")
                    }
                }
            }
        }

        if (showTokenConfig) {
            GlassCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(value = apiUrl, onValueChange = { apiUrl = it }, label = { Text("Local Automation URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiToken,
                    onValueChange = { apiToken = it },
                    label = { Text("API Token (~/MoonVM/config/server.token)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        viewModel.saveLocalApiConfig(apiUrl, apiToken)
                        showTokenConfig = false
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) { Text("Save & Connect") }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onContinueToDashboard, modifier = Modifier.height(48.dp)) {
                Text("Skip to Dashboard", color = TextSecondary)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
