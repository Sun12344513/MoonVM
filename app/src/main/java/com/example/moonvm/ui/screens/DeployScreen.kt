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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.localapi.DeployExecResult
import com.example.moonvm.localapi.DeployRecord
import com.example.moonvm.localvm.SelfHostSite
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
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

private data class DebugTerminalTab(
    val id: String,
    val title: String,
    val lines: MutableList<String>
)

private data class DeployTargetVm(
    val id: String,
    val name: String
)

private fun autoDeployCommandsFor(projectType: String, tunnelMode: String): List<String> {
    val list = mutableListOf<String>()
    when (projectType) {
        "NODE" -> {
            list.add("apt-get update && apt-get install -y git curl nodejs npm")
            list.add("npm install --no-audit --no-fund")
        }
        "PYTHON" -> {
            list.add("apt-get update && apt-get install -y git curl python3 python3-pip")
            list.add("if [ -f requirements.txt ]; then pip3 install -r requirements.txt; fi")
        }
        "DOCKER" -> {
            list.add("apt-get update && apt-get install -y git curl ca-certificates docker.io")
            list.add("service docker start || systemctl start docker || true")
        }
        "DOCKER_COMPOSE" -> {
            list.add("apt-get update && apt-get install -y git curl ca-certificates docker.io docker-compose-v2")
            list.add("service docker start || systemctl start docker || true")
        }
        else -> {
            list.add("apt-get update && apt-get install -y git curl")
        }
    }
    if (tunnelMode == "TRY_CLOUDFLARE" || tunnelMode == "CLOUDFLARE_TOKEN") {
        list.add("command -v cloudflared >/dev/null || echo 'Install cloudflared or Docker for Cloudflare Tunnel'")
    }
    return list
}

@Composable
private fun deployFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = TerminalBackground,
    unfocusedContainerColor = TerminalBackground,
    focusedBorderColor = LuminousCyan,
    unfocusedBorderColor = GlassBorder,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedLabelColor = LuminousCyan,
    unfocusedLabelColor = TextSecondary,
    cursorColor = LuminousCyan
)

@Composable
private fun deployChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = Color(0xFF151F2E),
    labelColor = TextPrimary,
    selectedContainerColor = ElectricBlue,
    selectedLabelColor = Color.White
)

@Composable
fun DeployScreen(
    viewModel: MoonVmViewModel,
    onNavigate: (String) -> Unit
) {
    val context = LocalContext.current
    val serverStatus by viewModel.localServerStatus.collectAsStateWithLifecycle()
    val deploys by viewModel.deploys.collectAsStateWithLifecycle()
    val deployEnv by viewModel.deployEnv.collectAsStateWithLifecycle()
    val deployBusy by viewModel.deployBusy.collectAsStateWithLifecycle()
    val selfHostSites by viewModel.selfHostSites.collectAsStateWithLifecycle()
    val localVms by viewModel.localVms.collectAsStateWithLifecycle()
    val inAppVms by viewModel.inAppVms.collectAsStateWithLifecycle()
    val vmRootMap by viewModel.vmDeployRootMap.collectAsStateWithLifecycle()

    val vmTargets = remember(localVms, inAppVms) {
        buildList {
            add(DeployTargetVm("host", "Host"))
            localVms.forEach { add(DeployTargetVm(it.id, it.name)) }
            inAppVms.forEach { add(DeployTargetVm(it.id, it.name)) }
        }
    }

    var deployMode by remember { mutableStateOf(if (serverStatus.authorized) "HOST_API" else "IN_APP") }
    var selectedVmId by remember { mutableStateOf("host") }
    val selectedVm = vmTargets.firstOrNull { it.id == selectedVmId } ?: vmTargets.first()
    val runAsRoot = remember(selectedVm.id, vmRootMap) {
        viewModel.isVmDeployRootEnabled(selectedVm.id)
    }

    var repoUrl by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }
    var projectType by remember { mutableStateOf("AUTO") }
    var portText by remember { mutableStateOf("8080") }
    var tunnelMode by remember { mutableStateOf("LOCAL") }
    var cfToken by remember { mutableStateOf("") }
    val customCommands = remember { mutableStateListOf("") }
    var selectedDeployForDebug by remember { mutableStateOf<String?>(null) }

    val deviceLanIp = remember { viewModel.getDeviceLanIp() }

    LaunchedEffect(serverStatus.authorized) {
        if (serverStatus.authorized) {
            viewModel.refreshDeploys()
            while (true) {
                delay(3000L)
                viewModel.refreshDeploys()
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Web Deploy",
                subtitle = "Self-host inside MoonVM or deploy full stack on a Linux / Termux host",
                trailing = {
                    IconButton(onClick = { viewModel.refreshDeploys() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh deployments", tint = LuminousCyan)
                    }
                }
            )
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = deployMode == "IN_APP",
                    onClick = { deployMode = "IN_APP" },
                    label = { Text("In-App Self-Host (No Termux)") },
                    colors = deployChipColors()
                )
                FilterChip(
                    selected = deployMode == "HOST_API",
                    onClick = { deployMode = "HOST_API" },
                    label = { Text("Host API (Full Stack)") },
                    colors = deployChipColors()
                )
            }
        }

        if (deployMode == "HOST_API" && !serverStatus.authorized) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Host API Offline", style = MaterialTheme.typography.titleMedium, color = StatusWarning)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Connect a Linux / Termux host for Node.js, Python, Docker, Cloudflare Tunnel, and sudo/root commands. Or switch to In-App Self-Host for Static sites with zero Termux.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { onNavigate("auto_setup") },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("Open Auto Setup / Connect Host", color = LuminousCyan)
                    }
                }
            }
        } else if (deployMode == "HOST_API") {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Host Capabilities", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "LAN: ${deployEnv.lanIp} • git=${deployEnv.hasGit} • node=${deployEnv.hasNode} • py=${deployEnv.hasPython} • docker=${deployEnv.hasDocker} • cloudflared=${deployEnv.hasCloudflared} • root=${deployEnv.isRoot} • sudo=${deployEnv.hasSudo}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = TextPrimary
                    )
                }
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (deployMode == "IN_APP") "In-App Static Deploy" else "New GitHub Deployment",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )

                    Text("Target VM", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        vmTargets.forEach { vm ->
                            FilterChip(
                                selected = selectedVm.id == vm.id,
                                onClick = { selectedVmId = vm.id },
                                label = { Text(vm.name) },
                                colors = deployChipColors()
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Root on ${selectedVm.name}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                            Text(
                                "Saved separately for each VM.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = runAsRoot,
                            onCheckedChange = { viewModel.setVmDeployRoot(selectedVm.id, it) }
                        )
                    }

                    OutlinedTextField(
                        value = repoUrl,
                        onValueChange = { next ->
                            val clean = next.trim()
                            repoUrl = clean
                            // Auto-fill setup commands when user pastes a GitHub repo and list is empty
                            if (clean.startsWith("https://github.com/") && customCommands.all { it.isBlank() }) {
                                customCommands.clear()
                                customCommands.addAll(autoDeployCommandsFor(projectType, tunnelMode))
                            }
                        },
                        label = { Text("GitHub Repo URL") },
                        placeholder = { Text("https://github.com/owner/repo", color = TextSecondary) },
                        singleLine = true,
                        colors = deployFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("deploy_repo_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = branch,
                            onValueChange = { branch = it.trim() },
                            label = { Text("Branch (optional)") },
                            singleLine = true,
                            colors = deployFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1.3f)
                        )
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                            label = { Text("Port") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            colors = deployFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(0.9f).testTag("deploy_port_input")
                        )
                    }

                    val portPreview = (portText.toIntOrNull() ?: 8080).coerceIn(1024, 65535)

                    if (deployMode == "IN_APP") {
                        Text(
                            "Runs directly inside MoonVM (Static HTML/CSS/JS): http://127.0.0.1:$portPreview • LAN: http://$deviceLanIp:$portPreview",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = TextSecondary
                        )
                        Button(
                            enabled = repoUrl.isNotBlank(),
                            onClick = {
                                viewModel.deploySelfHostStatic(
                                    repoUrl = repoUrl,
                                    branch = branch,
                                    port = portPreview,
                                    targetVmId = selectedVm.id,
                                    targetVmName = selectedVm.name
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("deploy_inapp_start_button")
                        ) {
                            Icon(Icons.Outlined.RocketLaunch, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Deploy In-App", fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Text("Project Type", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("AUTO" to "Auto", "STATIC" to "Static", "NODE" to "Node.js", "PYTHON" to "Python", "DOCKER" to "Docker", "DOCKER_COMPOSE" to "Compose").forEach { (key, label) ->
                                FilterChip(
                                    selected = projectType == key,
                                    onClick = { projectType = key },
                                    label = { Text(label) },
                                    colors = deployChipColors()
                                )
                            }
                        }

                        Text("Exposure / Tunnel", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "LOCAL" to "Localhost / IP",
                                "TRY_CLOUDFLARE" to "TryCloudflare",
                                "CLOUDFLARE_TOKEN" to "Cloudflare Token"
                            ).forEach { (key, label) ->
                                FilterChip(
                                    selected = tunnelMode == key,
                                    onClick = { tunnelMode = key },
                                    label = { Text(label) },
                                    colors = deployChipColors()
                                )
                            }
                        }

                        Text(
                            when (tunnelMode) {
                                "TRY_CLOUDFLARE" -> "cloudflared tunnel --no-autoupdate --url http://127.0.0.1:$portPreview"
                                "CLOUDFLARE_TOKEN" -> "docker run cloudflare/cloudflared:latest tunnel --no-autoupdate run --token [REDACTED]"
                                else -> "http://127.0.0.1:$portPreview • LAN: http://${deployEnv.lanIp}:$portPreview"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = TextSecondary
                        )

                        if (tunnelMode == "CLOUDFLARE_TOKEN") {
                            OutlinedTextField(
                                value = cfToken,
                                onValueChange = { cfToken = it },
                                label = { Text("Cloudflare Tunnel Token") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                colors = deployFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().testTag("deploy_cf_token")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Pre-Start Commands", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = {
                                        customCommands.clear()
                                        customCommands.addAll(autoDeployCommandsFor(projectType, tunnelMode))
                                    },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Auto Fill", color = StatusRunning)
                                }
                                TextButton(onClick = { customCommands.add("") }, modifier = Modifier.height(48.dp)) {
                                    Icon(Icons.Outlined.Add, null, Modifier.size(16.dp), tint = LuminousCyan)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add", color = LuminousCyan)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "+ git" to "apt-get update && apt-get install -y git curl",
                                "+ docker" to "apt-get update && apt-get install -y docker.io docker-compose-v2",
                                "+ node" to "apt-get update && apt-get install -y nodejs npm",
                                "+ python3" to "apt-get update && apt-get install -y python3 python3-pip"
                            ).forEach { (label, cmd) ->
                                OutlinedButton(
                                    onClick = {
                                        if (customCommands.size == 1 && customCommands[0].isBlank()) {
                                            customCommands[0] = cmd
                                        } else if (!customCommands.contains(cmd)) {
                                            customCommands.add(cmd)
                                        }
                                    },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                                }
                            }
                        }

                        customCommands.forEachIndexed { idx, cmd ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = cmd,
                                    onValueChange = { customCommands[idx] = it },
                                    label = { Text("[${idx + 1}] Command") },
                                    singleLine = true,
                                    colors = deployFieldColors(),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                if (customCommands.size > 1) {
                                    IconButton(onClick = { customCommands.removeAt(idx) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove step", tint = StatusError)
                                    }
                                }
                            }
                        }

                        Button(
                            enabled = serverStatus.authorized && !deployBusy && repoUrl.isNotBlank(),
                            onClick = {
                                viewModel.startDeploy(
                                    repoUrl = repoUrl,
                                    branch = branch,
                                    type = projectType,
                                    port = portPreview,
                                    tunnelMode = tunnelMode,
                                    cloudflareToken = cfToken,
                                    runAsRoot = runAsRoot,
                                    commands = customCommands.toList(),
                                    targetVmId = selectedVm.id,
                                    targetVmName = selectedVm.name
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("deploy_start_button")
                        ) {
                            if (deployBusy) {
                                CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.RocketLaunch, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Clone & Deploy", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        if (selfHostSites.isNotEmpty()) {
            item {
                Text("In-App Hosted Sites (${selfHostSites.size})", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
            }
            items(selfHostSites, key = { it.id }) { site ->
                SelfHostCard(
                    site = site,
                    onCopy = { label, value ->
                        copyToClipboard(context, label, value)
                        viewModel.notify("Copied $label")
                    },
                    onStart = { viewModel.startSelfHostSite(site.id) },
                    onStop = { viewModel.stopSelfHostSite(site.id) },
                    onDelete = { viewModel.deleteSelfHostSite(site.id) }
                )
            }
        }

        if (deploys.isNotEmpty()) {
            item {
                Text("Host API Deployments (${deploys.size})", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
            }
            items(deploys, key = { it.id }) { dep ->
                DeployCard(
                    dep = dep,
                    isDebugExpanded = selectedDeployForDebug == dep.id,
                    onToggleDebug = {
                        selectedDeployForDebug = if (selectedDeployForDebug == dep.id) null else dep.id
                    },
                    onToggleRoot = { enabled ->
                        viewModel.setDeployRoot(dep.id, enabled)
                    },
                    onCopy = { label, value ->
                        copyToClipboard(context, label, value)
                        viewModel.notify("Copied $label")
                    },
                    onStop = { viewModel.stopDeploy(dep.id) },
                    onDelete = {
                        if (selectedDeployForDebug == dep.id) selectedDeployForDebug = null
                        viewModel.deleteDeploy(dep.id)
                    },
                    onExec = { cmd, tabName, onOut ->
                        viewModel.execDeployCommand(dep.id, cmd, dep.runAsRoot, tabName, onOut)
                    }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SelfHostCard(
    site: SelfHostSite,
    onCopy: (String, String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit
) {
    val pillColor = when (site.status) {
        "RUNNING" -> StatusRunning
        "DEPLOYING" -> LuminousCyan
        "ERROR" -> StatusError
        else -> TextSecondary
    }
    val pillContainer = when (site.status) {
        "RUNNING" -> StatusRunningContainer
        "ERROR" -> StatusErrorContainer
        else -> StatusWarningContainer
    }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(site.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("IN-APP STATIC • :${site.port} • ${site.targetVmName}", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                }
                StatusPill(label = site.status, dotColor = pillColor, containerColor = pillContainer)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                OutlinedButton(onClick = { onCopy("Local URL", site.localUrl) }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(14.dp), tint = LuminousCyan)
                    Spacer(Modifier.width(4.dp))
                    Text(site.localUrl, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
                OutlinedButton(onClick = { onCopy("LAN URL", site.lanUrl) }, modifier = Modifier.height(48.dp)) {
                    Text(site.lanUrl, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
            }
            if (!site.error.isNullOrBlank()) {
                Text(site.error, style = MaterialTheme.typography.bodySmall, color = StatusError)
            }
            if (site.logs.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = TerminalBackground,
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp, max = 120.dp)
                ) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
                        Text(
                            site.logs.joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color(0xFFD5E3F0)
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (site.status == "RUNNING") {
                    OutlinedButton(onClick = onStop, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Outlined.Stop, null, Modifier.size(16.dp), tint = StatusWarning)
                        Spacer(Modifier.width(4.dp))
                        Text("Stop", color = TextPrimary)
                    }
                } else {
                    Button(
                        onClick = onStart,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Start")
                    }
                }
                IconButton(onClick = { onCopy("Site Logs", site.logs.joinToString("\n")) }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy logs", tint = LuminousCyan)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete site", tint = StatusError)
                }
            }
        }
    }
}

@Composable
private fun DeployCard(
    dep: DeployRecord,
    isDebugExpanded: Boolean,
    onToggleDebug: () -> Unit,
    onToggleRoot: (Boolean) -> Unit,
    onCopy: (String, String) -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit,
    onExec: (cmd: String, tabName: String, onDone: (Result<DeployExecResult>) -> Unit) -> Unit
) {
    val pillColor = when (dep.status) {
        "RUNNING" -> StatusRunning
        "DEPLOYING" -> LuminousCyan
        "ERROR" -> StatusError
        else -> TextSecondary
    }
    val pillContainer = when (dep.status) {
        "RUNNING" -> StatusRunningContainer
        "ERROR" -> StatusErrorContainer
        else -> StatusWarningContainer
    }

    var nextTabIdx by remember(dep.id) { mutableIntStateOf(2) }
    val tabs = remember(dep.id) {
        mutableStateListOf(
            DebugTerminalTab("t1", "Terminal 1", mutableStateListOf("Connected to ${dep.name} (${dep.dir})"))
        )
    }
    var activeTabId by remember(dep.id) { mutableStateOf("t1") }
    var cmdInput by remember(dep.id) { mutableStateOf("") }
    var isRunningCmd by remember(dep.id) { mutableStateOf(false) }

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    fun runInActiveTab(cmd: String) {
        if (cmd.isBlank() || isRunningCmd) return
        val tab = activeTab
        tab.lines.add("${if (dep.runAsRoot) "#" else "$"} $cmd")
        isRunningCmd = true
        cmdInput = ""
        onExec(cmd, tab.title) { res ->
            isRunningCmd = false
            res.onSuccess { out ->
                if (out.output.isNotBlank()) tab.lines.add(out.output)
                tab.lines.add("[exit ${out.exitCode}]")
            }.onFailure { err ->
                tab.lines.add("[ERROR] ${err.message}")
            }
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(dep.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("${dep.type} • :${dep.port} • VM: ${dep.targetVmName}", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                }
                StatusPill(label = dep.status, dotColor = pillColor, containerColor = pillContainer)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Root on ${dep.targetVmName}: ${if (dep.runAsRoot) "ON (sudo)" else "OFF (user)"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (dep.runAsRoot) StatusWarning else TextSecondary
                )
                Switch(checked = dep.runAsRoot, onCheckedChange = onToggleRoot)
            }

            Text(dep.repoUrl, style = MaterialTheme.typography.labelSmall, color = TextSecondary)

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                OutlinedButton(onClick = { onCopy("Local URL", dep.localUrl) }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(14.dp), tint = LuminousCyan)
                    Spacer(Modifier.width(4.dp))
                    Text(dep.localUrl, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
                OutlinedButton(onClick = { onCopy("LAN URL", dep.lanUrl) }, modifier = Modifier.height(48.dp)) {
                    Text(dep.lanUrl, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
                if (!dep.publicUrl.isNullOrBlank()) {
                    OutlinedButton(onClick = { onCopy("Cloudflare URL", dep.publicUrl) }, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Outlined.CloudUpload, null, Modifier.size(14.dp), tint = StatusRunning)
                        Spacer(Modifier.width(4.dp))
                        Text(dep.publicUrl, style = MaterialTheme.typography.labelSmall, color = StatusRunning)
                    }
                }
            }

            if (!dep.error.isNullOrBlank()) {
                Text(dep.error, style = MaterialTheme.typography.bodySmall, color = StatusError)
            }

            if (dep.logs.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = TerminalBackground,
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 140.dp)
                ) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
                        Text(
                            dep.logs.joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color(0xFFD5E3F0)
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onToggleDebug,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2A3C), contentColor = TextPrimary),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.Terminal, null, Modifier.size(16.dp), tint = LuminousCyan)
                    Spacer(Modifier.width(6.dp))
                    Text(if (isDebugExpanded) "Hide Terminals" else "Debug Terminals")
                }
                if (dep.status == "RUNNING" || dep.status == "DEPLOYING") {
                    OutlinedButton(onClick = onStop, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Outlined.Stop, null, Modifier.size(16.dp), tint = StatusWarning)
                        Spacer(Modifier.width(4.dp))
                        Text("Stop", color = TextPrimary)
                    }
                }
                IconButton(onClick = { onCopy("Deploy Logs", dep.logs.joinToString("\n")) }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy logs", tint = LuminousCyan)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete deployment", tint = StatusError)
                }
            }

            if (isDebugExpanded) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEach { tab ->
                        FilterChip(
                            selected = tab.id == activeTab.id,
                            onClick = { activeTabId = tab.id },
                            label = { Text(tab.title) },
                            colors = deployChipColors()
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val newId = "t$nextTabIdx"
                            val title = "Terminal $nextTabIdx"
                            nextTabIdx += 1
                            tabs.add(DebugTerminalTab(newId, title, mutableStateListOf("New session $title on ${dep.name}")))
                            activeTabId = newId
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(14.dp), tint = LuminousCyan)
                        Spacer(Modifier.width(2.dp))
                        Text("New Terminal", color = TextPrimary, style = MaterialTheme.typography.labelSmall)
                    }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("git status", "git pull", "git log -n 5 --oneline", "ls -la", "pwd").forEach { quick ->
                        OutlinedButton(onClick = { runInActiveTab(quick) }, modifier = Modifier.height(48.dp)) {
                            Text(quick, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = LuminousCyan)
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = TerminalBackground,
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 200.dp)
                ) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp)) {
                        Text(
                            activeTab.lines.joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color(0xFFD5E3F0)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = cmdInput,
                        onValueChange = { cmdInput = it },
                        label = { Text("${activeTab.title} (${if (dep.runAsRoot) "root" else "user"})") },
                        singleLine = true,
                        colors = deployFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = cmdInput.isNotBlank() && !isRunningCmd,
                        onClick = { runInActiveTab(cmdInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = "Run command")
                    }
                }
            }
        }
    }
}
