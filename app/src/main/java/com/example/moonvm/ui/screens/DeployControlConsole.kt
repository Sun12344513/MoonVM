package com.example.moonvm.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.moonvm.localapi.DeployCommandBlock
import com.example.moonvm.localapi.DeployEnvVar
import com.example.moonvm.localapi.DeployFileEntry
import com.example.moonvm.localapi.DeployGitInfo
import com.example.moonvm.localapi.DeployPortsInfo
import com.example.moonvm.localapi.DeployRecord
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.StatusPill
import com.example.moonvm.ui.components.copyToClipboard
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ConsoleTab(val label: String) {
    OVERVIEW("Overview"),
    FILES("Files"),
    TERMINAL("Terminal"),
    LOGS("Logs"),
    PREVIEW("Preview"),
    ENV_GIT("Env & Git")
}

private data class RootTermTab(
    val id: String,
    val title: String,
    var cwd: String,
    val lines: MutableList<String>
)

@Composable
private fun consoleChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = Color(0xFF151F2E),
    labelColor = TextPrimary,
    selectedContainerColor = ElectricBlue,
    selectedLabelColor = Color.White
)

@Composable
private fun consoleFieldColors() = OutlinedTextFieldDefaults.colors(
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
fun DeployControlConsole(
    deploy: DeployRecord,
    viewModel: MoonVmViewModel,
    onBack: () -> Unit,
    onDeleted: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(ConsoleTab.OVERVIEW) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(deploy.id) {
        while (true) {
            viewModel.refreshDeploys()
            delay(2500L)
        }
    }

    val statusColor = when (deploy.status) {
        "RUNNING" -> StatusRunning
        "CLONING", "PROVISIONING", "INSTALLING", "BUILDING", "DEPLOYING" -> LuminousCyan
        "ERROR" -> StatusError
        else -> TextSecondary
    }
    val statusContainer = when (deploy.status) {
        "RUNNING" -> StatusRunningContainer
        "ERROR" -> StatusErrorContainer
        else -> StatusWarningContainer
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("console_back_button")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    deploy.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${deploy.type} • ${deploy.effectiveRuntime} • :${deploy.port}" + if (deploy.runAsRoot) " • root" else "",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = LuminousCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StatusPill(label = deploy.status, dotColor = statusColor, containerColor = statusContainer)
        }

        // Quick controls row
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (deploy.status == "RUNNING") {
                OutlinedButton(
                    onClick = { viewModel.stopDeploy(deploy.id) },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.Stop, null, Modifier.size(16.dp), tint = StatusWarning)
                    Spacer(Modifier.width(4.dp))
                    Text("Stop", color = TextPrimary)
                }
            }
            Button(
                onClick = { viewModel.restartDeploy(deploy.id) },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                modifier = Modifier.height(48.dp)
            ) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (deploy.status == "RUNNING") "Restart" else "Start")
            }
            OutlinedButton(
                onClick = { viewModel.rebuildDeploy(deploy.id) },
                modifier = Modifier.height(48.dp)
            ) {
                Icon(Icons.Outlined.Build, null, Modifier.size(16.dp), tint = LuminousCyan)
                Spacer(Modifier.width(4.dp))
                Text("Rebuild", color = TextPrimary)
            }
            IconButton(onClick = { showDeleteConfirm = true }) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete deployment", tint = StatusError)
            }
        }

        // 6-tab pill strip
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ConsoleTab.entries.forEach { tab ->
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    label = { Text(tab.label) },
                    colors = consoleChipColors(),
                    modifier = Modifier.testTag("console_tab_${tab.name.lowercase()}")
                )
            }
        }

        AnimatedContent(
            targetState = activeTab,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "console_tab_switch",
            modifier = Modifier.weight(1f)
        ) { tab ->
            when (tab) {
                ConsoleTab.OVERVIEW -> OverviewTab(
                    deploy = deploy,
                    viewModel = viewModel,
                    onOpenPreview = { activeTab = ConsoleTab.PREVIEW },
                    onOpenLogs = { activeTab = ConsoleTab.LOGS },
                    onCopy = { label, value ->
                        copyToClipboard(context, label, value)
                        viewModel.notify("Copied $label")
                    }
                )
                ConsoleTab.FILES -> FilesTab(deploy = deploy, viewModel = viewModel)
                ConsoleTab.TERMINAL -> RootTerminalTab(deploy = deploy, viewModel = viewModel)
                ConsoleTab.LOGS -> LogsTab(deploy = deploy, onCopy = { text ->
                    copyToClipboard(context, "Deploy Logs", text)
                    viewModel.notify("Copied logs")
                })
                ConsoleTab.PREVIEW -> PreviewTab(deploy = deploy)
                ConsoleTab.ENV_GIT -> EnvAndGitTab(deploy = deploy, viewModel = viewModel)
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = Color(0xFF151C28),
            title = { Text("Delete Deployment?", color = TextPrimary) },
            text = {
                Text(
                    "Stops '${deploy.name}' and deletes its project workspace folder on the host.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteDeploy(deploy.id)
                        onDeleted()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError, contentColor = Color.White),
                    modifier = Modifier.height(48.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }, modifier = Modifier.height(48.dp)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun OverviewTab(
    deploy: DeployRecord,
    viewModel: MoonVmViewModel,
    onOpenPreview: () -> Unit,
    onOpenLogs: () -> Unit,
    onCopy: (String, String) -> Unit
) {
    var editingBlocks by remember(deploy.id) { mutableStateOf(false) }
    var draftBlocks by remember(deploy.id, deploy.commandBlocks) {
        mutableStateOf(
            if (deploy.commandBlocks.isNotEmpty()) deploy.commandBlocks
            else defaultDeployBlocksFor(deploy.type, deploy.tunnelMode)
        )
    }
    var draftUpScript by remember(deploy.id, deploy.customUpScript) { mutableStateOf(deploy.customUpScript) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!deploy.error.isNullOrBlank()) {
            GlassCard(modifier = Modifier.fillMaxWidth(), borderColor = StatusError.copy(alpha = 0.6f)) {
                Text("Last Error", style = MaterialTheme.typography.titleSmall, color = StatusError)
                Spacer(Modifier.height(4.dp))
                Text(deploy.error, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onOpenLogs, modifier = Modifier.height(48.dp)) {
                    Text("Inspect Live Logs", color = LuminousCyan)
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Access Endpoints", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                EndpointRow("Local", deploy.localUrl, TextPrimary, onCopy)
                EndpointRow("LAN", deploy.lanUrl, TextPrimary, onCopy)
                if (!deploy.publicUrl.isNullOrBlank()) {
                    EndpointRow("Public URL", deploy.publicUrl, StatusRunning, onCopy)
                }
                Button(
                    onClick = onOpenPreview,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Open WebView Preview")
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Runtime & Root", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                Text("Repository: ${deploy.repoUrl}", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                Text("Branch: ${deploy.branch}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("Workspace: ${deploy.dir}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextSecondary)
                Text("Runtime: ${deploy.effectiveRuntime} • Exposure: ${deploy.tunnelMode} (${deploy.tunnelStatus})", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                Text("App PID: ${deploy.pid ?: "-"} • Tunnel PID: ${deploy.tunnelPid ?: "-"}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Execute commands as root", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Switch(
                        checked = deploy.runAsRoot,
                        onCheckedChange = { viewModel.setDeployRoot(deploy.id, it) }
                    )
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Deploy Command Blocks (${draftBlocks.size})", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                    TextButton(onClick = { editingBlocks = !editingBlocks }, modifier = Modifier.height(48.dp)) {
                        Text(if (editingBlocks) "Close" else "Edit", color = LuminousCyan)
                    }
                }
                if (editingBlocks) {
                    DeployCommandBlockBuilder(
                        blocks = draftBlocks,
                        onChange = { draftBlocks = it },
                        onAutoFill = { draftBlocks = defaultDeployBlocksFor(deploy.type, deploy.tunnelMode) }
                    )
                    if (deploy.tunnelMode == "CUSTOM_UP" || draftUpScript.isNotBlank()) {
                        Text("Custom Up Command (multi-line)", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                        MultiLineShellEditor(
                            value = draftUpScript,
                            onValueChange = { draftUpScript = it },
                            placeholder = "cloudflared tunnel --no-autoupdate \\\n  --url http://127.0.0.1:\$PORT"
                        )
                    }
                    Button(
                        onClick = {
                            viewModel.saveDeployBlocks(deploy.id, draftBlocks, draftUpScript) {
                                if (it.isSuccess) editingBlocks = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Outlined.Save, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Command Blocks")
                    }
                } else {
                    draftBlocks.forEach { blk ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = TerminalBackground,
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "${blk.title} (${blk.kind})${if (!blk.enabled) " [disabled]" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (blk.enabled) LuminousCyan else TextMuted
                                )
                                Text(
                                    blk.script,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun EndpointRow(label: String, url: String, color: Color, onCopy: (String, String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(url, style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { onCopy(label, url) }) {
            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy $label", tint = LuminousCyan)
        }
    }
}

@Composable
private fun FilesTab(deploy: DeployRecord, viewModel: MoonVmViewModel) {
    val scope = rememberCoroutineScope()
    var subPath by remember(deploy.id) { mutableStateOf("") }
    var entries by remember(deploy.id) { mutableStateOf<List<DeployFileEntry>>(emptyList()) }
    var loading by remember(deploy.id) { mutableStateOf(false) }
    var errorText by remember(deploy.id) { mutableStateOf<String?>(null) }
    var searchQuery by remember(deploy.id) { mutableStateOf("") }

    var editingFilePath by remember(deploy.id) { mutableStateOf<String?>(null) }
    var editingContent by remember(deploy.id) { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf<String?>(null) } // "FILE" | "DIR"
    var newEntryName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<DeployFileEntry?>(null) }

    fun loadDir(path: String) {
        scope.launch {
            loading = true
            errorText = null
            viewModel.listDeployFiles(deploy.id, path)
                .onSuccess { (resolved, list) ->
                    subPath = resolved
                    entries = list
                }
                .onFailure { errorText = it.message }
            loading = false
        }
    }

    LaunchedEffect(deploy.id) { loadDir("") }

    if (editingFilePath != null) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { editingFilePath = null }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close editor", tint = TextPrimary)
                }
                Text(
                    editingFilePath.orEmpty(),
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = LuminousCyan,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Button(
                    onClick = {
                        val path = editingFilePath ?: return@Button
                        scope.launch {
                            viewModel.writeDeployFile(deploy.id, path, editingContent)
                                .onSuccess {
                                    viewModel.notify("Saved $path")
                                    editingFilePath = null
                                    loadDir(subPath)
                                }
                                .onFailure { viewModel.notify("Save failed: ${it.message}") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.Save, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save")
                }
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = TerminalBackground,
                border = BorderStroke(1.dp, GlassBorder),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                BasicTextField(
                    value = editingContent,
                    onValueChange = { editingContent = it },
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMonoFamily,
                        color = TextPrimary
                    ),
                    cursorBrush = SolidColor(LuminousCyan),
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)
                )
            }
        }
        return
    }

    val filtered = entries.filter {
        searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true)
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "/${subPath.ifBlank { "" }}",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                color = LuminousCyan,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subPath.isNotBlank()) {
                TextButton(
                    onClick = { loadDir(subPath.substringBeforeLast('/', "")) },
                    modifier = Modifier.height(48.dp)
                ) { Text("Up", color = TextPrimary) }
            }
            IconButton(onClick = { newEntryName = ""; showCreateDialog = "FILE" }) {
                Icon(Icons.Outlined.NoteAdd, contentDescription = "New file", tint = LuminousCyan)
            }
            IconButton(onClick = { newEntryName = ""; showCreateDialog = "DIR" }) {
                Icon(Icons.Outlined.CreateNewFolder, contentDescription = "New folder", tint = LuminousCyan)
            }
            IconButton(onClick = { loadDir(subPath) }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh files", tint = TextPrimary)
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Filter files...", color = TextMuted) },
            singleLine = true,
            colors = consoleFieldColors(),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        if (loading) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = LuminousCyan)
            }
        } else if (errorText != null) {
            Text(errorText.orEmpty(), color = StatusError, style = MaterialTheme.typography.bodySmall)
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filtered, key = { it.relativePath }) { entry ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF141D2B),
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (entry.isDirectory) {
                                    loadDir(entry.relativePath)
                                } else {
                                    scope.launch {
                                        viewModel.readDeployFile(deploy.id, entry.relativePath)
                                            .onSuccess { content ->
                                                editingFilePath = entry.relativePath
                                                editingContent = content
                                            }
                                            .onFailure { viewModel.notify("Open failed: ${it.message}") }
                                    }
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                contentDescription = null,
                                tint = if (entry.isDirectory) StatusWarning else LuminousCyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!entry.isDirectory) {
                                    Text("${entry.sizeBytes} bytes", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                            }
                            IconButton(onClick = { deleteTarget = entry }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = StatusError)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog != null) {
        val isDir = showCreateDialog == "DIR"
        AlertDialog(
            onDismissRequest = { showCreateDialog = null },
            containerColor = Color(0xFF151C28),
            title = { Text(if (isDir) "New Folder" else "New File", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newEntryName,
                    onValueChange = { newEntryName = it },
                    label = { Text(if (isDir) "Folder name" else "File name (e.g. app.js)") },
                    singleLine = true,
                    colors = consoleFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = newEntryName.isNotBlank(),
                    onClick = {
                        val rel = if (subPath.isBlank()) newEntryName.trim() else "$subPath/${newEntryName.trim()}"
                        showCreateDialog = null
                        scope.launch {
                            val r = if (isDir) viewModel.mkdirDeploy(deploy.id, rel)
                            else viewModel.writeDeployFile(deploy.id, rel, "")
                            r.onSuccess {
                                loadDir(subPath)
                                if (!isDir) {
                                    editingFilePath = rel
                                    editingContent = ""
                                }
                            }.onFailure { viewModel.notify("Failed: ${it.message}") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                    modifier = Modifier.height(48.dp)
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = null }, modifier = Modifier.height(48.dp)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = Color(0xFF151C28),
            title = { Text("Delete ${target.name}?", color = TextPrimary) },
            text = { Text("Removes '${target.relativePath}' from the deployed project.", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        deleteTarget = null
                        scope.launch {
                            viewModel.deleteDeployFile(deploy.id, target.relativePath)
                                .onSuccess { loadDir(subPath) }
                                .onFailure { viewModel.notify("Delete failed: ${it.message}") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError, contentColor = Color.White),
                    modifier = Modifier.height(48.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }, modifier = Modifier.height(48.dp)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun RootTerminalTab(deploy: DeployRecord, viewModel: MoonVmViewModel) {
    var nextIdx by remember(deploy.id) { mutableIntStateOf(2) }
    val tabs = remember(deploy.id) {
        mutableStateListOf(
            RootTermTab(
                id = "rt1",
                title = "Root 1",
                cwd = "",
                lines = mutableStateListOf(
                    "Connected to ${deploy.name} (${deploy.effectiveRuntime})",
                    "Workspace: ${deploy.dir}",
                    "Mode: ${if (deploy.runAsRoot) "root" else "user"}"
                )
            )
        )
    }
    var activeId by remember(deploy.id) { mutableStateOf("rt1") }
    var cmdInput by remember(deploy.id) { mutableStateOf("") }
    var busy by remember(deploy.id) { mutableStateOf(false) }

    val active = tabs.firstOrNull { it.id == activeId } ?: tabs.first()

    fun send(cmd: String) {
        val clean = cmd.trim()
        if (clean.isEmpty() || busy) return
        active.lines.add("${if (deploy.runAsRoot) "#" else "$"} $clean")
        cmdInput = ""
        busy = true
        viewModel.execDeployCommand(deploy.id, clean, deploy.runAsRoot, active.title, active.cwd) { res ->
            busy = false
            res.onSuccess { out ->
                if (out.output.isNotBlank()) active.lines.add(out.output)
                if (out.exitCode != 0) active.lines.add("[exit ${out.exitCode}]")
            }.onFailure { err ->
                active.lines.add("[ERROR] ${err.message}")
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { t ->
                FilterChip(
                    selected = t.id == active.id,
                    onClick = { activeId = t.id },
                    label = { Text(t.title) },
                    colors = consoleChipColors()
                )
            }
            OutlinedButton(
                onClick = {
                    val id = "rt$nextIdx"
                    val title = "Root $nextIdx"
                    nextIdx += 1
                    tabs.add(RootTermTab(id, title, "", mutableStateListOf("New session $title")))
                    activeId = id
                },
                modifier = Modifier.height(48.dp)
            ) {
                Icon(Icons.Outlined.Add, null, Modifier.size(16.dp), tint = LuminousCyan)
                Spacer(Modifier.width(4.dp))
                Text("New Tab", color = TextPrimary)
            }
            TextButton(onClick = { active.lines.clear() }, modifier = Modifier.height(48.dp)) {
                Text("Clear", color = TextSecondary)
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("ls -la", "pwd", "whoami", "git status", "git pull", "docker ps", "ps aux | head -n 15").forEach { quick ->
                OutlinedButton(onClick = { send(quick) }, modifier = Modifier.height(48.dp)) {
                    Text(quick, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = LuminousCyan)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TerminalBackground,
            border = BorderStroke(1.dp, GlassBorder),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                Text(
                    active.lines.joinToString("\n"),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = Color(0xFFD5E3F0)
                )
            }
        }

        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MultiLineShellEditor(
                value = cmdInput,
                onValueChange = { cmdInput = it },
                placeholder = "Send root command to ${deploy.name}...",
                minHeightDp = 52,
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = cmdInput.isNotBlank() && !busy,
                onClick = { send(cmdInput) },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(52.dp).testTag("console_terminal_send")
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                else Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Run command")
            }
        }
    }
}

@Composable
private fun LogsTab(deploy: DeployRecord, onCopy: (String) -> Unit) {
    var filter by remember { mutableStateOf("ALL") }
    var search by remember { mutableStateOf("") }
    var clearedCount by remember(deploy.id) { mutableIntStateOf(0) }

    val entries = deploy.logEntries.drop(clearedCount.coerceAtMost(deploy.logEntries.size))
    val filtered = entries.filter { e ->
        val matchesSource = when (filter) {
            "ALL" -> true
            "ERROR" -> e.level == "ERROR" || e.message.contains("ERROR", true)
            else -> e.source == filter
        }
        matchesSource && (search.isBlank() || e.message.contains(search, true))
    }

    val rawFallback = if (deploy.logEntries.isEmpty()) deploy.logs.joinToString("\n")
    else filtered.joinToString("\n") { "${it.ts} [${it.source}/${it.level}] ${it.message}" }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ALL", "BUILD", "RUNTIME", "TUNNEL", "SYSTEM", "ERROR").forEach { key ->
                FilterChip(
                    selected = filter == key,
                    onClick = { filter = key },
                    label = { Text(key) },
                    colors = consoleChipColors()
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search logs...", color = TextMuted) },
                singleLine = true,
                colors = consoleFieldColors(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { onCopy(rawFallback) }) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy logs", tint = LuminousCyan)
            }
            TextButton(onClick = { clearedCount = deploy.logEntries.size }, modifier = Modifier.height(48.dp)) {
                Text("Clear", color = TextSecondary)
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TerminalBackground,
            border = BorderStroke(1.dp, GlassBorder),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            LazyColumn(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (deploy.logEntries.isEmpty()) {
                    item {
                        Text(
                            deploy.logs.joinToString("\n").ifBlank { "No logs yet." },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color(0xFFD5E3F0)
                        )
                    }
                } else {
                    items(filtered) { e ->
                        val c = when (e.level) {
                            "ERROR" -> StatusError
                            "WARN" -> StatusWarning
                            else -> if (e.source == "TUNNEL") StatusRunning else LuminousCyan
                        }
                        Text(
                            "${e.ts} [${e.source}] ${e.message}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = if (e.level == "INFO") Color(0xFFD5E3F0) else c
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PreviewTab(deploy: DeployRecord) {
    val context = LocalContext.current
    var urlText by remember(deploy.id, deploy.publicUrl) {
        mutableStateOf(deploy.publicUrl ?: deploy.localUrl)
    }
    var reloadNonce by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = urlText == deploy.localUrl,
                onClick = { urlText = deploy.localUrl; reloadNonce++ },
                label = { Text("Local") },
                colors = consoleChipColors()
            )
            FilterChip(
                selected = urlText == deploy.lanUrl,
                onClick = { urlText = deploy.lanUrl; reloadNonce++ },
                label = { Text("LAN") },
                colors = consoleChipColors()
            )
            if (!deploy.publicUrl.isNullOrBlank()) {
                FilterChip(
                    selected = urlText == deploy.publicUrl,
                    onClick = { urlText = deploy.publicUrl; reloadNonce++ },
                    label = { Text("Public URL") },
                    colors = consoleChipColors()
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(
                value = urlText,
                onValueChange = { urlText = it },
                singleLine = true,
                colors = consoleFieldColors(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { reloadNonce++ }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Reload", tint = LuminousCyan)
            }
            IconButton(onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(urlText)))
                }
            }) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open externally", tint = TextPrimary)
            }
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0E141D),
            border = BorderStroke(1.dp, GlassBorder),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        loadUrl(urlText)
                    }
                },
                update = { wv ->
                    val tagKey = "$urlText#$reloadNonce"
                    if (wv.tag != tagKey) {
                        wv.tag = tagKey
                        wv.loadUrl(urlText)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun EnvAndGitTab(deploy: DeployRecord, viewModel: MoonVmViewModel) {
    val scope = rememberCoroutineScope()
    val envRows = remember(deploy.id) { mutableStateListOf<DeployEnvVar>() }
    val revealedKeys = remember(deploy.id) { mutableStateListOf<String>() }
    var gitInfo by remember(deploy.id) { mutableStateOf(DeployGitInfo()) }
    var portsInfo by remember(deploy.id) { mutableStateOf(DeployPortsInfo(port = deploy.port)) }
    var newKey by remember { mutableStateOf("") }
    var newVal by remember { mutableStateOf("") }

    fun refreshAll() {
        scope.launch {
            viewModel.getDeployEnv(deploy.id).onSuccess {
                envRows.clear()
                envRows.addAll(it)
            }
            viewModel.getDeployGit(deploy.id).onSuccess { gitInfo = it }
            viewModel.getDeployPorts(deploy.id).onSuccess { portsInfo = it }
        }
    }

    LaunchedEffect(deploy.id) { refreshAll() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // .env editor
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(".env Variables (${envRows.size})", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                    Button(
                        onClick = {
                            scope.launch {
                                viewModel.saveDeployEnv(deploy.id, envRows.toList())
                                    .onSuccess { viewModel.notify("Saved $it .env variable(s)") }
                                    .onFailure { viewModel.notify("Failed: ${it.message}") }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.Save, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save .env")
                    }
                }
                envRows.forEachIndexed { idx, row ->
                    val visible = revealedKeys.contains(row.key)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            row.key,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = LuminousCyan,
                            modifier = Modifier.weight(0.4f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        OutlinedTextField(
                            value = row.value,
                            onValueChange = { envRows[idx] = row.copy(value = it) },
                            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            colors = consoleFieldColors(),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(0.6f)
                        )
                        IconButton(onClick = {
                            if (visible) revealedKeys.remove(row.key) else revealedKeys.add(row.key)
                        }) {
                            Icon(
                                if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = "Toggle visibility",
                                tint = TextSecondary
                            )
                        }
                        IconButton(onClick = { envRows.removeAt(idx) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete variable", tint = StatusError)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = newKey,
                        onValueChange = { newKey = it.uppercase().filter { ch -> ch.isLetterOrDigit() || ch == '_' } },
                        placeholder = { Text("KEY", color = TextMuted) },
                        singleLine = true,
                        colors = consoleFieldColors(),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(0.4f)
                    )
                    OutlinedTextField(
                        value = newVal,
                        onValueChange = { newVal = it },
                        placeholder = { Text("VALUE", color = TextMuted) },
                        singleLine = true,
                        colors = consoleFieldColors(),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(0.6f)
                    )
                    IconButton(
                        enabled = newKey.isNotBlank(),
                        onClick = {
                            envRows.add(DeployEnvVar(newKey.trim(), newVal))
                            newKey = ""
                            newVal = ""
                        }
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add variable", tint = LuminousCyan)
                    }
                }
            }
        }

        // Git controls
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Git • ${gitInfo.branch}", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                viewModel.runDeployGitAction(deploy.id, "pull")
                                    .onSuccess { viewModel.notify("git pull done"); refreshAll() }
                                    .onFailure { viewModel.notify("git pull failed: ${it.message}") }
                            }
                        },
                        modifier = Modifier.height(48.dp)
                    ) { Text("Git Pull", color = LuminousCyan) }
                }
                if (gitInfo.branches.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        gitInfo.branches.take(10).forEach { br ->
                            FilterChip(
                                selected = br == gitInfo.branch,
                                onClick = {
                                    if (br != gitInfo.branch) {
                                        scope.launch {
                                            viewModel.runDeployGitAction(deploy.id, "checkout", br)
                                                .onSuccess { viewModel.notify("Switched to $br"); refreshAll() }
                                                .onFailure { viewModel.notify("Checkout failed: ${it.message}") }
                                        }
                                    }
                                },
                                label = { Text(br) },
                                colors = consoleChipColors()
                            )
                        }
                    }
                }
                Text(gitInfo.status.ifBlank { "Clean" }, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextSecondary)
                if (gitInfo.commits.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = TerminalBackground,
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            gitInfo.commits.joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color(0xFFD5E3F0),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // Ports & Processes
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Listening Ports & Processes", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                    IconButton(onClick = { refreshAll() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = TextPrimary)
                    }
                }
                Text("Target Port: :${portsInfo.port} • App PID: ${portsInfo.appPid ?: "-"} • Tunnel PID: ${portsInfo.tunnelPid ?: "-"}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextPrimary)
                if (portsInfo.sockets.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = TerminalBackground,
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp)
                    ) {
                        Text(
                            portsInfo.sockets,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = StatusRunning,
                            modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp)
                        )
                    }
                }
                if (portsInfo.processes.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = TerminalBackground,
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp)
                    ) {
                        Text(
                            portsInfo.processes,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color(0xFFD5E3F0),
                            modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
