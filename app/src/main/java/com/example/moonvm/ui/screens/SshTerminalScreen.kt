package com.example.moonvm.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.model.AuthMethod
import com.example.moonvm.model.SshSessionMode
import com.example.moonvm.model.UiState
import com.example.moonvm.ssh.SshSafety
import com.example.moonvm.ssh.SshSessionStatus
import com.example.moonvm.ui.components.EmptyWorkstationState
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
fun SshTerminalScreen(viewModel: MoonVmViewModel) {
    val context = LocalContext.current
    val tabs by viewModel.sshTabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeSshTabId.collectAsStateWithLifecycle()
    val bookmarksState by viewModel.bookmarksState.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val prefsState by viewModel.prefsState.collectAsStateWithLifecycle()

    val bookmarks = (bookmarksState as? UiState.Success)?.data ?: emptyList()
    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val fontSize = ((prefsState as? UiState.Success)?.data?.terminalFontSp ?: 12L).toInt()
    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    var showNewDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var commandLine by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var searchTerm by remember { mutableStateOf("") }
    var pendingDangerousCmd by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun sendGuardedCommand(tabId: String, rawCmd: String) {
        val warn = SshSafety.detectDangerousCommand(rawCmd)
        if (warn != null) {
            pendingDangerousCmd = rawCmd to warn
        } else {
            viewModel.sendSshInput(tabId, rawCmd + "\n")
            commandLine = ""
        }
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(activeTab?.output?.length) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Multi-Session Tab Strip: [SSH 01] [Termux] [+]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tabs.forEach { tab ->
                FilterChip(
                    selected = activeTab?.id == tab.id,
                    onClick = { viewModel.selectSshTab(tab.id) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tab.title, maxLines = 1)
                            if (tab.latencyMs != null) {
                                Text("${tab.latencyMs}ms", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                            }
                        }
                    },
                    trailingIcon = {
                        IconButton(onClick = { viewModel.closeSshTab(tab.id) }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close tab", modifier = Modifier.size(16.dp))
                        }
                    }
                )
            }
            OutlinedButton(
                onClick = { showNewDialog = true },
                modifier = Modifier.height(48.dp).testTag("new_ssh_tab_button")
            ) {
                Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("New SSH")
            }
        }

        if (activeTab == null) {
            EmptyWorkstationState(
                icon = Icons.Outlined.Terminal,
                title = "No Active SSH Sessions",
                description = "Launch an independent SSH2 PTY session or open a saved host / bookmark below.",
                action = { Button(onClick = { showNewDialog = true }) { Text("New SSH Connection") } }
            )
            if (hosts.isNotEmpty() || bookmarks.isNotEmpty()) {
                Text("Quick Connect", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
                hosts.forEach { h ->
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val cfg = viewModel.buildSshConfigForHost(h)
                            if (cfg != null) {
                                viewModel.openSshSession(h.name, h.address, h.sshPort.toInt(), h.username, h.authMethodEnum(), cfg.password, cfg.privateKey, cfg.passphrase)
                            } else {
                                showNewDialog = true
                            }
                        }
                    ) {
                        Text(h.name, style = MaterialTheme.typography.titleSmall)
                        Text("${h.username}@${h.address}:${h.sshPort}", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                    }
                }
                bookmarks.forEach { bm ->
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { viewModel.openBookmarkSession(bm) }
                    ) {
                        Text(bm.label, style = MaterialTheme.typography.titleSmall)
                        Text("${bm.username}@${bm.host}:${bm.port}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
            }
        } else {
            // Session toolbar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SlateSurface,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val (dot, bg) = when (activeTab.status) {
                        SshSessionStatus.CONNECTED -> StatusRunning to StatusRunningContainer
                        SshSessionStatus.CONNECTING -> StatusWarning to StatusWarningContainer
                        SshSessionStatus.ERROR -> StatusError to StatusErrorContainer
                        SshSessionStatus.DISCONNECTED -> StatusStopped to StatusStoppedContainer
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(activeTab.status.label.uppercase(), dot, bg)
                        StatusPill(activeTab.mode.label.uppercase(), LuminousCyan, ElectricBlue.copy(alpha = 0.18f))
                    }
                    Row {
                        IconButton(onClick = { showSearch = !showSearch }) {
                            Icon(Icons.Outlined.Search, "Search output", tint = TextSecondary)
                        }
                        IconButton(onClick = {
                            renameText = activeTab.title
                            showRenameDialog = true
                        }) {
                            Icon(Icons.Outlined.Edit, "Rename tab", tint = TextSecondary)
                        }
                        IconButton(onClick = {
                            copyToClipboard(context, activeTab.title, activeTab.output)
                            viewModel.notify("Terminal log copied")
                        }) {
                            Icon(Icons.Outlined.ContentCopy, "Copy log", tint = TextSecondary)
                        }
                        IconButton(onClick = { shareText(context, "SSH Log: ${activeTab.title}", activeTab.output) }) {
                            Icon(Icons.Outlined.Share, "Export log", tint = LuminousCyan)
                        }
                        IconButton(onClick = { viewModel.clearSshTab(activeTab.id) }) {
                            Icon(Icons.Outlined.DeleteSweep, "Clear output", tint = TextSecondary)
                        }
                    }
                }
            }

            if (showSearch) {
                OutlinedTextField(
                    value = searchTerm,
                    onValueChange = { searchTerm = it },
                    placeholder = { Text("Filter terminal lines...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Live PTY Terminal Output
            val shownOutput = if (searchTerm.isBlank()) activeTab.output else {
                activeTab.output.lines().filter { it.contains(searchTerm, true) }.joinToString("\n")
            }

            Surface(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = TerminalBackground,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Box(modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(12.dp)) {
                    SelectionContainer {
                        Text(
                            text = shownOutput.ifEmpty { "(waiting for PTY output...)" },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = fontSize.sp,
                                lineHeight = (fontSize + 5).sp
                            ),
                            color = Color(0xFFD9E6F2)
                        )
                    }
                }
            }

            // Mobile Control Keys Strip
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(onClick = { viewModel.sendSshInput(activeTab.id, "\u0003") }, modifier = Modifier.height(48.dp)) { Text("Ctrl+C") }
                OutlinedButton(onClick = { viewModel.sendSshInput(activeTab.id, "\u0004") }, modifier = Modifier.height(48.dp)) { Text("Ctrl+D") }
                OutlinedButton(onClick = { viewModel.sendSshInput(activeTab.id, "\t") }, modifier = Modifier.height(48.dp)) { Text("Tab") }
                OutlinedButton(onClick = { viewModel.sendSshInput(activeTab.id, "\u001B") }, modifier = Modifier.height(48.dp)) { Text("Esc") }
                OutlinedButton(onClick = { viewModel.sendSshInput(activeTab.id, "\u001B[A") }, modifier = Modifier.height(48.dp)) { Text("↑") }
                OutlinedButton(onClick = { viewModel.sendSshInput(activeTab.id, "\u001B[B") }, modifier = Modifier.height(48.dp)) { Text("↓") }
                OutlinedButton(onClick = { viewModel.disconnectSshTab(activeTab.id) }, modifier = Modifier.height(48.dp)) {
                    Text("Disconnect", color = StatusWarning)
                }
            }

            // Command Input Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = commandLine,
                    onValueChange = { commandLine = it },
                    placeholder = { Text("Enter command...") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        sendGuardedCommand(activeTab.id, commandLine)
                    }),
                    modifier = Modifier.weight(1f).testTag("ssh_command_input")
                )
                Button(
                    onClick = {
                        sendGuardedCommand(activeTab.id, commandLine)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier.height(52.dp)
                ) {
                    Icon(Icons.Outlined.Send, contentDescription = "Send command")
                }
            }
        }
    }

    if (showNewDialog) {
        NewSshSessionDialog(
            defaultHost = hosts.firstOrNull()?.address ?: "127.0.0.1",
            defaultPort = (hosts.firstOrNull()?.sshPort ?: 8022L).toInt(),
            defaultUser = hosts.firstOrNull()?.username ?: "",
            onDismiss = { showNewDialog = false },
            onConnect = { label, host, port, user, auth, pwd, key, pass, timeout, save, mode ->
                viewModel.openSshSession(label, host, port, user, auth, pwd, key, pass, timeout, save, mode)
                showNewDialog = false
            }
        )
    }

    pendingDangerousCmd?.let { (cmd, reason) ->
        if (activeTab != null) {
            AlertDialog(
                onDismissRequest = { pendingDangerousCmd = null },
                title = { Text("Potentially Dangerous Command") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(reason, style = MaterialTheme.typography.bodySmall, color = StatusWarning)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = TerminalBackground,
                            border = BorderStroke(1.dp, GlassBorder)
                        ) {
                            Text(
                                cmd,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = StatusError,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = StatusError),
                        onClick = {
                            viewModel.sendSshInput(activeTab.id, cmd + "\n")
                            commandLine = ""
                            pendingDangerousCmd = null
                        }
                    ) { Text("Run Anyway") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDangerousCmd = null }) { Text("Cancel") }
                }
            )
        }
    }

    if (showRenameDialog && activeTab != null) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename SSH Tab") },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true) },
            confirmButton = {
                Button(onClick = { viewModel.renameSshTab(activeTab.id, renameText); showRenameDialog = false }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun NewSshSessionDialog(
    defaultHost: String,
    defaultPort: Int,
    defaultUser: String,
    onDismiss: () -> Unit,
    onConnect: (String, String, Int, String, AuthMethod, String?, String?, String?, Int, Boolean, SshSessionMode) -> Unit
) {
    var mode by remember { mutableStateOf(SshSessionMode.HOST_SSH) }
    var label by remember { mutableStateOf("SSH Session") }
    var host by remember { mutableStateOf(defaultHost) }
    var port by remember { mutableStateOf(defaultPort.toString()) }
    var username by remember { mutableStateOf(defaultUser) }
    var authMethod by remember { mutableStateOf(AuthMethod.PASSWORD) }
    var password by remember { mutableStateOf("") }
    var privateKey by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var timeout by remember { mutableStateOf("15") }
    var saveBookmark by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New SSH2 Connection") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Session Mode", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SshSessionMode.entries.forEach { m ->
                        FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.label) })
                    }
                }
                OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Tab Label") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Host / IP") }, singleLine = true, modifier = Modifier.weight(2f))
                    OutlinedTextField(value = port, onValueChange = { port = it.filter(Char::isDigit) }, label = { Text("Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuthMethod.entries.forEach { m ->
                        FilterChip(selected = authMethod == m, onClick = { authMethod = m }, label = { Text(m.label) })
                    }
                }
                if (authMethod == AuthMethod.PASSWORD) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (local Keystore)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                } else {
                    OutlinedTextField(
                        value = privateKey,
                        onValueChange = { privateKey = it },
                        label = { Text("OpenSSH Private Key") },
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
                OutlinedTextField(
                    value = timeout,
                    onValueChange = { timeout = it.filter(Char::isDigit) },
                    label = { Text("Timeout (seconds)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = saveBookmark, onCheckedChange = { saveBookmark = it })
                    Text("Save bookmark (no secret uploaded)", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = host.isNotBlank() && username.isNotBlank(),
                onClick = {
                    onConnect(
                        label.ifBlank { "$username@$host" },
                        host.trim(),
                        port.toIntOrNull() ?: 22,
                        username.trim(),
                        authMethod,
                        password.ifEmpty { null },
                        privateKey.ifEmpty { null },
                        passphrase.ifEmpty { null },
                        timeout.toIntOrNull() ?: 15,
                        saveBookmark,
                        mode
                    )
                }
            ) { Text("Connect") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
