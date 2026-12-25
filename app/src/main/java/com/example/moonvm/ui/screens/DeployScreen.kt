package com.example.moonvm.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.localapi.DeployCommandBlock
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

private data class DeployTargetVm(
    val id: String,
    val name: String
)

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
    val autoSetupState by viewModel.autoSetupState.collectAsStateWithLifecycle()

    var activeConsoleDeployId by remember { mutableStateOf<String?>(null) }
    val activeDeploy = activeConsoleDeployId?.let { id -> deploys.firstOrNull { it.id == id } }

    LaunchedEffect(serverStatus.authorized) {
        if (serverStatus.authorized) {
            viewModel.refreshDeploys()
            while (true) {
                delay(3000L)
                viewModel.refreshDeploys()
            }
        }
    }

    AnimatedContent(
        targetState = activeDeploy,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "deploy_console_transition"
    ) { opened ->
        if (opened != null) {
            DeployControlConsole(
                deploy = opened,
                viewModel = viewModel,
                onBack = { activeConsoleDeployId = null },
                onDeleted = { activeConsoleDeployId = null }
            )
            return@AnimatedContent
        }

        val vmTargets = remember(localVms, inAppVms) {
            buildList {
                add(DeployTargetVm("host", "Host"))
                localVms.forEach { add(DeployTargetVm(it.id, it.name)) }
                inAppVms.forEach { add(DeployTargetVm(it.id, it.name)) }
            }
        }

        val hasSsh = viewModel.hasActiveSshHost()
        val sshSummary = viewModel.activeSshSummary()

        var deployMode by remember { mutableStateOf("HOST_API") }
        var selectedVmId by remember { mutableStateOf("host") }
        val selectedVm = vmTargets.firstOrNull { it.id == selectedVmId } ?: vmTargets.first()
        val runAsRoot = remember(selectedVm.id, vmRootMap) {
            viewModel.isVmDeployRootEnabled(selectedVm.id)
        }

        var includeQemuProv by remember { mutableStateOf(false) }
        var repoUrl by remember { mutableStateOf("") }
        var customName by remember { mutableStateOf("") }
        var branch by remember { mutableStateOf("") }
        var projectType by remember { mutableStateOf("AUTO") }
        var runtimeMode by remember { mutableStateOf("AUTO_DETECT") }
        var portText by remember { mutableStateOf("8080") }
        var tunnelMode by remember { mutableStateOf("TRY_CLOUDFLARE") }
        var cfToken by remember { mutableStateOf("") }
        var customUpScript by remember {
            mutableStateOf("cloudflared tunnel --no-autoupdate \\\n  --url http://127.0.0.1:\$PORT")
        }
        var commandBlocks by remember {
            mutableStateOf<List<DeployCommandBlock>>(emptyList())
        }

        val deviceLanIp = remember { viewModel.getDeviceLanIp() }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionHeader(
                    title = "Web Deploy",
                    subtitle = "SSH-automated real Linux root deploy & 6-tab control console",
                    trailing = {
                        IconButton(onClick = { viewModel.refreshDeploys() }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh deployments", tint = LuminousCyan)
                        }
                    }
                )
            }

            // SSH & Root Environment Automation Card
            item {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = if (serverStatus.authorized) StatusRunning.copy(alpha = 0.45f)
                    else if (hasSsh) LuminousCyan.copy(alpha = 0.45f)
                    else StatusWarning.copy(alpha = 0.45f)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Termux SSH Automation", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    sshSummary,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = if (hasSsh) LuminousCyan else TextSecondary
                                )
                            }
                            StatusPill(
                                label = when {
                                    serverStatus.authorized -> "API READY"
                                    hasSsh -> "SSH READY"
                                    else -> "NO SSH"
                                },
                                dotColor = when {
                                    serverStatus.authorized -> StatusRunning
                                    hasSsh -> LuminousCyan
                                    else -> StatusWarning
                                },
                                containerColor = when {
                                    serverStatus.authorized -> StatusRunningContainer
                                    else -> StatusWarningContainer
                                }
                            )
                        }

                        val isServerOutdated = serverStatus.authorized &&
                            serverStatus.serverVersion != MoonVmViewModel.REQUIRED_SERVER_VERSION
                        if (isServerOutdated) {
                            Text(
                                "Server v${serverStatus.serverVersion} outdated — auto-upgrades to v${MoonVmViewModel.REQUIRED_SERVER_VERSION} on Deploy",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = StatusWarning
                            )
                        }
                        if (serverStatus.authorized) {
                            Text(
                                "v${serverStatus.serverVersion} • git=${deployEnv.hasGit} • node=${deployEnv.hasNode} • py=${deployEnv.hasPython} • debian=${deployEnv.hasDebianRootfs} • docker=${deployEnv.hasDocker} • qemu=${deployEnv.hasQemu} • cf=${deployEnv.hasCloudflared}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextSecondary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Include QEMU tools (for Docker kernel root)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(checked = includeQemuProv, onCheckedChange = { includeQemuProv = it })
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (hasSsh) {
                                Button(
                                    enabled = !deployBusy && !autoSetupState.running,
                                    onClick = {
                                        viewModel.autoProvisionDeployEnvOverSsh(
                                            installDebianRootfs = true,
                                            installQemuTools = includeQemuProv
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                                    modifier = Modifier.height(48.dp).testTag("deploy_auto_provision_button")
                                ) {
                                    if (deployBusy || autoSetupState.running) {
                                        CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Provisioning...")
                                    } else {
                                        Text("Auto-Install Root Env")
                                    }
                                }
                                OutlinedButton(
                                    enabled = !deployBusy && !autoSetupState.running,
                                    onClick = { viewModel.upgradeTermuxServerOverSsh() },
                                    modifier = Modifier.height(48.dp).testTag("deploy_update_server_button")
                                ) {
                                    Text(
                                        if (serverStatus.authorized && serverStatus.serverVersion != MoonVmViewModel.REQUIRED_SERVER_VERSION)
                                            "Update Server"
                                        else
                                            "Sync Server",
                                        color = LuminousCyan
                                    )
                                }
                            }
                            if (!hasSsh) {
                                Button(
                                    onClick = { viewModel.launchTermuxBootstrapDirect() },
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                                    modifier = Modifier.height(48.dp).testTag("deploy_run_in_termux_button")
                                ) {
                                    Icon(Icons.Outlined.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Run in Termux")
                                }
                            }
                            OutlinedButton(
                                onClick = { onNavigate("auto_setup") },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(if (hasSsh) "Open Auto Setup" else "Connect Termux SSH", color = TextPrimary)
                            }
                        }
                        if (autoSetupState.running && autoSetupState.activeLabel.isNotBlank()) {
                            Text(
                                autoSetupState.activeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = LuminousCyan
                            )
                        }
                    }
                }
            }

            // Mode selector
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = deployMode == "HOST_API",
                        onClick = { deployMode = "HOST_API" },
                        label = { Text("Termux SSH Root Deploy") },
                        colors = deployChipColors()
                    )
                    FilterChip(
                        selected = deployMode == "IN_APP",
                        onClick = { deployMode = "IN_APP" },
                        label = { Text("In-App Static (No Termux)") },
                        colors = deployChipColors()
                    )
                }
            }

            // Deploy Builder Form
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
                                Text("Root on ${selectedVm.name}", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Text("Commands run with root privileges on this project.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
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
                                if (clean.startsWith("https://github.com/") && commandBlocks.isEmpty()) {
                                    commandBlocks = defaultDeployBlocksFor(projectType, tunnelMode)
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
                                value = customName,
                                onValueChange = { customName = it },
                                label = { Text("Name (opt.)") },
                                singleLine = true,
                                colors = deployFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1.1f)
                            )
                            OutlinedTextField(
                                value = branch,
                                onValueChange = { branch = it.trim() },
                                label = { Text("Branch (opt.)") },
                                singleLine = true,
                                colors = deployFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = portText,
                                onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                                label = { Text("Port") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                colors = deployFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(0.8f).testTag("deploy_port_input")
                            )
                        }

                        val portPreview = (portText.toIntOrNull() ?: 8080).coerceIn(1024, 65535)

                        if (deployMode == "IN_APP") {
                            Text(
                                "Runs inside MoonVM (Static HTML/CSS/JS): http://127.0.0.1:$portPreview • LAN: http://$deviceLanIp:$portPreview",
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
                            Text("Stack / Project Type", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "AUTO" to "Auto",
                                    "STATIC" to "Static",
                                    "NODE" to "Node.js",
                                    "PYTHON" to "Python",
                                    "DOCKER" to "Docker",
                                    "DOCKER_COMPOSE" to "Compose"
                                ).forEach { (key, label) ->
                                    FilterChip(
                                        selected = projectType == key,
                                        onClick = { projectType = key },
                                        label = { Text(label) },
                                        colors = deployChipColors()
                                    )
                                }
                            }

                            Text("Linux Root Environment", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "AUTO_DETECT" to "Auto Select",
                                    "PROOT_DEBIAN_ROOT" to "Debian Root (Fast)",
                                    "QEMU_DEBIAN_ROOT" to "QEMU Debian 12 (Docker)"
                                ).forEach { (key, label) ->
                                    FilterChip(
                                        selected = runtimeMode == key,
                                        onClick = { runtimeMode = key },
                                        label = { Text(label) },
                                        colors = deployChipColors()
                                    )
                                }
                            }
                            if (projectType == "DOCKER" || projectType == "DOCKER_COMPOSE" || runtimeMode == "QEMU_DEBIAN_ROOT") {
                                Text(
                                    "Docker daemon requires a real Linux kernel (QEMU Debian 12 VM or Linux host with Docker). Fast Debian rootfs runs Node.js, Python & Static apps directly.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StatusWarning
                                )
                            }

                            Text("Exposure / Up Mode", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "LOCAL" to "Local / LAN",
                                    "TRY_CLOUDFLARE" to "TryCloudflare",
                                    "CLOUDFLARE_TOKEN" to "Cloudflare Token",
                                    "CUSTOM_UP" to "Custom Up"
                                ).forEach { (key, label) ->
                                    FilterChip(
                                        selected = tunnelMode == key,
                                        onClick = { tunnelMode = key },
                                        label = { Text(label) },
                                        colors = deployChipColors()
                                    )
                                }
                            }

                            when (tunnelMode) {
                                "TRY_CLOUDFLARE" -> Text(
                                    "cloudflared tunnel --no-autoupdate --url http://127.0.0.1:$portPreview",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = TextSecondary
                                )
                                "CLOUDFLARE_TOKEN" -> {
                                    Text(
                                        "Token is never logged or persisted to disk.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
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
                                "CUSTOM_UP" -> {
                                    Text(
                                        "Multi-line Custom Up Script (Enter keeps continuation > inside one command):",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                    MultiLineShellEditor(
                                        value = customUpScript,
                                        onValueChange = { customUpScript = it },
                                        placeholder = "cloudflared tunnel --no-autoupdate \\\n  --url http://127.0.0.1:\$PORT",
                                        modifier = Modifier.testTag("deploy_custom_up_editor")
                                    )
                                }
                                else -> Text(
                                    "http://127.0.0.1:$portPreview • LAN: http://${deployEnv.lanIp}:$portPreview",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = TextSecondary
                                )
                            }

                            DeployCommandBlockBuilder(
                                blocks = commandBlocks,
                                onChange = { commandBlocks = it },
                                onAutoFill = { commandBlocks = defaultDeployBlocksFor(projectType, tunnelMode) }
                            )

                            Button(
                                enabled = (serverStatus.authorized || hasSsh) && !deployBusy && repoUrl.isNotBlank(),
                                onClick = {
                                    viewModel.startDeploy(
                                        repoUrl = repoUrl,
                                        branch = branch,
                                        type = projectType,
                                        port = portPreview,
                                        tunnelMode = tunnelMode,
                                        cloudflareToken = cfToken,
                                        runAsRoot = runAsRoot,
                                        commandBlocks = commandBlocks,
                                        runtimeMode = runtimeMode,
                                        customUpScript = if (tunnelMode == "CUSTOM_UP") customUpScript else "",
                                        name = customName,
                                        targetVmId = selectedVm.id,
                                        targetVmName = selectedVm.name,
                                        onStarted = { dep ->
                                            activeConsoleDeployId = dep.id
                                        }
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
                                    Text("Deploy Now", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            if (deploys.isNotEmpty()) {
                item {
                    Text(
                        "Deployments (${deploys.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                }
                items(deploys, key = { it.id }) { dep ->
                    DeploySummaryCard(
                        dep = dep,
                        onOpenConsole = { activeConsoleDeployId = dep.id },
                        onCopy = { label, value ->
                            copyToClipboard(context, label, value)
                            viewModel.notify("Copied $label")
                        },
                        onStop = { viewModel.stopDeploy(dep.id) },
                        onRestart = { viewModel.restartDeploy(dep.id) },
                        onDelete = { viewModel.deleteDeploy(dep.id) }
                    )
                }
            }

            if (selfHostSites.isNotEmpty()) {
                item {
                    Text(
                        "In-App Static Sites (${selfHostSites.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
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

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun DeploySummaryCard(
    dep: DeployRecord,
    onOpenConsole: () -> Unit,
    onCopy: (String, String) -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onDelete: () -> Unit
) {
    val pillColor = when (dep.status) {
        "RUNNING" -> StatusRunning
        "CLONING", "PROVISIONING", "INSTALLING", "BUILDING", "DEPLOYING" -> LuminousCyan
        "ERROR" -> StatusError
        else -> TextSecondary
    }
    val pillContainer = when (dep.status) {
        "RUNNING" -> StatusRunningContainer
        "ERROR" -> StatusErrorContainer
        else -> StatusWarningContainer
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpenConsole
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(dep.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        "${dep.type} • ${dep.effectiveRuntime} • :${dep.port}" + if (dep.runAsRoot) " • root" else "",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = LuminousCyan
                    )
                }
                StatusPill(label = dep.status, dotColor = pillColor, containerColor = pillContainer)
            }

            if (!dep.publicUrl.isNullOrBlank()) {
                OutlinedButton(
                    onClick = { onCopy("Public URL", dep.publicUrl) },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.CloudUpload, null, Modifier.size(14.dp), tint = StatusRunning)
                    Spacer(Modifier.width(6.dp))
                    Text(dep.publicUrl, style = MaterialTheme.typography.labelSmall, color = StatusRunning)
                }
            } else {
                Text(
                    "${dep.localUrl} • LAN: ${dep.lanUrl}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = TextSecondary
                )
            }

            if (!dep.error.isNullOrBlank()) {
                Text(dep.error, style = MaterialTheme.typography.bodySmall, color = StatusError)
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onOpenConsole,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                    modifier = Modifier.height(48.dp).testTag("open_console_${dep.id}")
                ) {
                    Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Control Console")
                }
                if (dep.status == "RUNNING") {
                    OutlinedButton(onClick = onStop, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Outlined.Stop, null, Modifier.size(16.dp), tint = StatusWarning)
                        Spacer(Modifier.width(4.dp))
                        Text("Stop", color = TextPrimary)
                    }
                } else {
                    OutlinedButton(onClick = onRestart, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp), tint = StatusRunning)
                        Spacer(Modifier.width(4.dp))
                        Text("Start", color = TextPrimary)
                    }
                }
                IconButton(onClick = onOpenConsole) {
                    Icon(Icons.Outlined.Terminal, contentDescription = "Open Root Terminal", tint = LuminousCyan)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete deployment", tint = StatusError)
                }
            }
        }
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
