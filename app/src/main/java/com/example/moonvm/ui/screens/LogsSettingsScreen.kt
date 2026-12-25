package com.example.moonvm.ui.screens

import android.Manifest
import android.os.Build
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.auth.LocalAccount
import com.example.moonvm.data.ScriptBundleGenerator
import com.example.moonvm.model.LogCategory
import com.example.moonvm.model.LogLevel
import com.example.moonvm.model.UiState
import com.example.moonvm.model.VncScaling
import com.example.moonvm.model.WorkspacePrefs
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.SectionHeader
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
fun SystemLogsScreen(viewModel: MoonVmViewModel) {
    val context = LocalContext.current
    val logs by viewModel.logs.collectAsStateWithLifecycle()

    var selectedCat by remember { mutableStateOf(LogCategory.ALL) }
    var search by remember { mutableStateOf("") }

    val filtered = logs.filter { entry ->
        (selectedCat == LogCategory.ALL || entry.category == selectedCat) &&
            (search.isBlank() || entry.message.contains(search, true) || entry.category.label.contains(search, true))
    }.asReversed()

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionHeader(
            title = "System Logs & Diagnostics",
            subtitle = "Live QEMU, VNC, SSH, SFTP & host events",
            trailing = {
                Row {
                    IconButton(onClick = {
                        val report = viewModel.buildDiagnosticReport()
                        shareText(context, "MoonVM Diagnostic Report", report)
                    }) { Icon(Icons.Outlined.BugReport, "Export diagnostic report", tint = LuminousCyan) }
                    IconButton(onClick = { viewModel.clearLogs() }) {
                        Icon(Icons.Outlined.DeleteSweep, "Clear logs", tint = TextSecondary)
                    }
                }
            }
        )

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Search logs...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LogCategory.entries.forEach { cat ->
                FilterChip(
                    selected = selectedCat == cat,
                    onClick = { selectedCat = cat },
                    label = { Text(cat.label) }
                )
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(filtered, key = { it.id }) { entry ->
                val color = when (entry.level) {
                    LogLevel.ERROR -> StatusError
                    LogLevel.WARN -> StatusWarning
                    LogLevel.INFO -> LuminousCyan
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = TerminalBackground,
                    border = BorderStroke(1.dp, if (entry.level == LogLevel.ERROR) StatusError.copy(alpha = 0.4f) else GlassBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            "${entry.timestamp} [${entry.category.label} / ${entry.level}]",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = color
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            entry.message,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color(0xFFD5E3F0)
                        )
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    copyToClipboard(context, "MoonVM Diagnostics", viewModel.buildDiagnosticReport())
                    viewModel.notify("Diagnostic report copied")
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy Report")
            }
            Button(
                onClick = { shareText(context, "MoonVM Diagnostic Report", viewModel.buildDiagnosticReport()) },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Share, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Download / Share")
            }
        }
    }
}

@Composable
fun SettingsScreen(
    viewModel: MoonVmViewModel,
    accountStore: com.example.moonvm.auth.AppAccountStore,
    activeUid: String,
    isGoogleAccount: Boolean,
    userEmail: String,
    userName: String,
    onSignOut: () -> Unit,
    onDeleteFirebaseAccount: () -> Unit = {},
    onKillAllExit: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefsState by viewModel.prefsState.collectAsStateWithLifecycle()
    val localServerStatus by viewModel.localServerStatus.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val backgroundEnabled by viewModel.backgroundEnabled.collectAsStateWithLifecycle()
    val audioState by viewModel.audioState.collectAsStateWithLifecycle()
    val currentPrefs = (prefsState as? UiState.Success)?.data ?: WorkspacePrefs()
    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()

    var scaling by remember(currentPrefs.defaultScaling) { mutableStateOf(currentPrefs.scalingEnum()) }
    var fontSize by remember(currentPrefs.terminalFontSp) { mutableStateOf(currentPrefs.terminalFontSp.toFloat()) }
    var warnMb by remember(currentPrefs.lowMemoryWarnMb) { mutableStateOf(currentPrefs.lowMemoryWarnMb.toString()) }
    var retention by remember(currentPrefs.logRetentionLines) { mutableStateOf(currentPrefs.logRetentionLines.toString()) }
    var localApiUrl by remember { mutableStateOf(viewModel.localApi.baseUrl) }
    var localApiToken by remember { mutableStateOf(viewModel.localApi.apiToken) }
    var scriptIdx by remember { mutableIntStateOf(0) }

    var showAppSignInDialog by remember { mutableStateOf(false) }
    var showEditAccountDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var showKillAllDialog by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.setBackgroundRunning(true)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionHeader(
            title = "Settings & Scripts",
            subtitle = "Synced workspace preferences & self-hosting scripts"
        )

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("App Account", style = MaterialTheme.typography.titleMedium, color = com.example.ui.theme.TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(userName.ifBlank { "MoonVM User" }, style = MaterialTheme.typography.bodyMedium, color = com.example.ui.theme.TextPrimary)
            if (userEmail.isNotBlank()) {
                Text(userEmail, style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
            }
            Text(
                if (isGoogleAccount) "Google Account" else "Local Account",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { showEditAccountDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                    modifier = Modifier.height(48.dp).testTag("settings_edit_account_button")
                ) {
                    Text("Edit Profile")
                }
                OutlinedButton(
                    onClick = { showAppSignInDialog = true },
                    modifier = Modifier.height(48.dp).testTag("settings_sign_in_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Login, null, Modifier.size(16.dp), tint = LuminousCyan)
                    Spacer(Modifier.width(6.dp))
                    Text("Switch", color = com.example.ui.theme.TextPrimary)
                }
                OutlinedButton(onClick = { viewModel.setShowWizard(true) }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.RocketLaunch, null, Modifier.size(16.dp), tint = LuminousCyan)
                    Spacer(Modifier.width(6.dp))
                    Text("Setup Wizard", color = com.example.ui.theme.TextPrimary)
                }
                OutlinedButton(onClick = onSignOut, modifier = Modifier.height(48.dp).testTag("settings_sign_out_button")) {
                    Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(16.dp), tint = StatusWarning)
                    Spacer(Modifier.width(6.dp))
                    Text("Sign Out", color = StatusWarning)
                }
                OutlinedButton(
                    onClick = { showDeleteAccountDialog = true },
                    modifier = Modifier.height(48.dp).testTag("settings_delete_account_button")
                ) {
                    Icon(Icons.Outlined.DeleteForever, null, Modifier.size(16.dp), tint = StatusError)
                    Spacer(Modifier.width(6.dp))
                    Text("Delete Account", color = StatusError)
                }
            }
        }

        if (showEditAccountDialog) {
            EditAppAccountDialog(
                accountStore = accountStore,
                activeUid = activeUid,
                isGoogleAccount = isGoogleAccount,
                currentUsername = userName,
                currentEmail = userEmail,
                onDismiss = { showEditAccountDialog = false },
                onNotify = { viewModel.notify(it) }
            )
        }

        // VM Guest Accounts (root / administrator / user inside Virtual Machines — NOT app login)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Per-VM Accounts", style = MaterialTheme.typography.titleMedium, color = com.example.ui.theme.TextPrimary)
                Text(
                    "root, administrator, and user accounts are created separately inside each VM card under the VMs tab -> Users.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        // Background Running & VM Audio
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Background Running & VM Audio", style = MaterialTheme.typography.titleMedium, color = com.example.ui.theme.TextPrimary)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Background Running", style = MaterialTheme.typography.titleSmall, color = com.example.ui.theme.TextPrimary)
                    Text(
                        if (backgroundEnabled) "ON — Foreground keep-alive service active"
                        else "OFF — App may pause when minimized",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (backgroundEnabled) StatusRunning else TextSecondary
                    )
                }
                Switch(
                    checked = backgroundEnabled,
                    onCheckedChange = { wantOn ->
                        if (wantOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.setBackgroundRunning(wantOn)
                        }
                    },
                    modifier = Modifier.testTag("settings_background_switch")
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("VM Audio (${audioState.statusText})", style = MaterialTheme.typography.titleSmall, color = com.example.ui.theme.TextPrimary)
                    Text("Termux PulseAudio TCP :${audioState.port}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (audioState.connected) viewModel.toggleVmAudio(false)
                            else viewModel.startRemoteVmAudio(hosts.firstOrNull())
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.VolumeUp, null, Modifier.size(16.dp), tint = LuminousCyan)
                        Spacer(Modifier.width(4.dp))
                        Text(if (audioState.connected) "Off" else "Start", color = com.example.ui.theme.TextPrimary)
                    }
                    OutlinedButton(
                        onClick = { viewModel.audioPlayer.setMuted(!audioState.muted) },
                        modifier = Modifier.height(48.dp)
                    ) { Text(if (audioState.muted) "Unmute" else "Mute", color = com.example.ui.theme.TextPrimary) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Audio Volume: ${(audioState.volume * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
            Slider(
                value = audioState.volume,
                onValueChange = { viewModel.audioPlayer.setVolume(it) },
                valueRange = 0f..1f
            )
        }

        // Kill All & Exit App (+ Termux)
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = StatusError.copy(alpha = 0.55f)
        ) {
            Text("Kill All & Exit (+ Termux)", style = MaterialTheme.typography.titleMedium, color = StatusError)
            Spacer(Modifier.height(4.dp))
            Text(
                "Stops all running VMs, PulseAudio, Termux Automation Server, background service, disconnects VNC/SSH/Audio, and closes MoonVM immediately.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { showKillAllDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = StatusError),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("settings_kill_all_button")
            ) {
                Icon(Icons.Outlined.PowerSettingsNew, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Kill All & Exit App (+ Termux)")
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Local Termux Automation Server", style = MaterialTheme.typography.titleMedium, color = com.example.ui.theme.TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    localServerStatus.authorized -> "Connected (v${localServerStatus.serverVersion}) • WS: ${if (localServerStatus.wsConnected) "LIVE" else "idle"}"
                    localServerStatus.reachable -> "Reachable (v${localServerStatus.serverVersion}) — token required"
                    else -> localServerStatus.error ?: "Offline"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (localServerStatus.authorized) LuminousCyan else TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = localApiUrl,
                onValueChange = { localApiUrl = it },
                label = { Text("Server URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = localApiToken,
                onValueChange = { localApiToken = it },
                label = { Text("Bearer Token (~/MoonVM/config/server.token)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.saveLocalApiConfig(localApiUrl, localApiToken) },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)
                ) { Text("Save & Connect") }
                OutlinedButton(onClick = { viewModel.syncTermuxTokenFromActiveHost() }) { Text("Auto-Sync SSH") }
                OutlinedButton(onClick = { viewModel.setShowWizard(true) }) { Text("Initialize UI") }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Workstation Preferences", style = MaterialTheme.typography.titleMedium, color = com.example.ui.theme.TextPrimary)
            Spacer(Modifier.height(10.dp))
            Text("Default VNC Scaling", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VncScaling.entries.forEach { s ->
                    FilterChip(selected = scaling == s, onClick = { scaling = s }, label = { Text(s.label) })
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("SSH Terminal Font Size: ${fontSize.toInt()} sp", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 9f..20f)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = warnMb, onValueChange = { warnMb = it.filter(Char::isDigit) }, label = { Text("RAM Warn (MB)") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = retention, onValueChange = { retention = it.filter(Char::isDigit) }, label = { Text("Log Lines") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    viewModel.savePreferences(
                        currentPrefs.copy(
                            setupCompleted = true,
                            defaultScaling = scaling.name,
                            terminalFontSp = fontSize.toLong().coerceIn(9L, 24L),
                            lowMemoryWarnMb = (warnMb.toLongOrNull() ?: 768L).coerceIn(128L, 8192L),
                            logRetentionLines = (retention.toLongOrNull() ?: 2000L).coerceIn(100L, 10000L)
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)
            ) { Text("Save & Sync Preferences") }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Deployment Scripts & Configs", style = MaterialTheme.typography.titleMedium, color = com.example.ui.theme.TextPrimary)
            Text("Real scripts for Android Termux, Debian 12+, Ubuntu LTS & Docker.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ScriptBundleGenerator.allAssets.forEachIndexed { i, asset ->
                    FilterChip(selected = scriptIdx == i, onClick = { scriptIdx = i }, label = { Text(asset.filename) })
                }
            }
            val asset = ScriptBundleGenerator.allAssets[scriptIdx]
            Spacer(Modifier.height(6.dp))
            Text(asset.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            Surface(shape = RoundedCornerShape(10.dp), color = TerminalBackground, border = BorderStroke(1.dp, GlassBorder), modifier = Modifier.fillMaxWidth()) {
                Text(asset.content, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = Color(0xFFD5E3F0), modifier = Modifier.padding(10.dp))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    copyToClipboard(context, asset.filename, asset.content)
                    viewModel.notify("Copied ${asset.filename}")
                }) { Text("Copy Script") }
                Button(onClick = { shareText(context, asset.filename, asset.content) }) { Text("Export / Share") }
            }
        }
        Spacer(Modifier.height(20.dp))
    }

    // Per-VM accounts are now managed inside each VM card.

    if (showAppSignInDialog) {
        AppEmailAuthDialog(
            onDismiss = { showAppSignInDialog = false },
            onAuthenticated = {
                showAppSignInDialog = false
                viewModel.notify("Signed in to MoonVM app")
            }
        )
    }

    // Per-VM accounts are deleted inside each VM card.

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            shape = RoundedCornerShape(26.dp),
            containerColor = Color(0xFF151C28),
            title = { Text("Delete Account?", color = com.example.ui.theme.TextPrimary) },
            text = {
                Text(
                    if (isGoogleAccount) "Permanently deletes '$userEmail' from Firebase Auth and signs you out."
                    else "Permanently deletes local account '@$userName' from this device and signs you out.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAccountDialog = false
                        onDeleteFirebaseAccount()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError, contentColor = Color.White),
                    modifier = Modifier.height(48.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountDialog = false }, modifier = Modifier.height(48.dp)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showKillAllDialog) {
        AlertDialog(
            onDismissRequest = { showKillAllDialog = false },
            shape = RoundedCornerShape(26.dp),
            containerColor = Color(0xFF151C28),
            title = { Text("Kill All & Exit MoonVM?", color = com.example.ui.theme.TextPrimary) },
            text = {
                Text(
                    "All running VMs, Termux server/QEMU/PulseAudio processes, audio stream, and background service will be terminated and MoonVM will close.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showKillAllDialog = false
                        onKillAllExit()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError, contentColor = Color.White),
                    modifier = Modifier.height(48.dp)
                ) { Text("Kill All & Exit") }
            },
            dismissButton = {
                TextButton(onClick = { showKillAllDialog = false }, modifier = Modifier.height(48.dp)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun EditAppAccountDialog(
    accountStore: com.example.moonvm.auth.AppAccountStore,
    activeUid: String,
    isGoogleAccount: Boolean,
    currentUsername: String,
    currentEmail: String,
    onDismiss: () -> Unit,
    onNotify: (String) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) } // 0=Username, 1=Password, 2=Email
    var newUsername by remember { mutableStateOf(currentUsername) }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var newEmail by remember { mutableStateOf(currentEmail) }
    var emailOtp by remember { mutableStateOf<String?>(null) }
    var emailOtpInput by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    val uCheck = remember(newUsername) { com.example.moonvm.auth.AccountValidator.validateUsername(newUsername) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        containerColor = Color(0xFF151C28),
        title = { Text("Edit Profile", color = com.example.ui.theme.TextPrimary) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = tab == 0, onClick = { tab = 0; errMsg = null }, label = { Text("Username") })
                    if (!isGoogleAccount) {
                        FilterChip(selected = tab == 1, onClick = { tab = 1; errMsg = null }, label = { Text("Password") })
                        FilterChip(selected = tab == 2, onClick = { tab = 2; errMsg = null }, label = { Text("Email") })
                    }
                }

                when (tab) {
                    0 -> {
                        OutlinedTextField(
                            value = newUsername,
                            onValueChange = { newUsername = it.take(20); errMsg = null },
                            label = { Text("New Username") },
                            isError = newUsername.isNotBlank() && !uCheck.valid,
                            supportingText = {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        if (newUsername.isNotBlank() && !uCheck.valid) uCheck.error.orEmpty() else "3–20 chars",
                                        color = if (newUsername.isNotBlank() && !uCheck.valid) StatusError else TextSecondary
                                    )
                                    Text("${newUsername.length}/20", color = TextSecondary)
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    1 -> {
                        OutlinedTextField(
                            value = currentPassword,
                            onValueChange = { currentPassword = it; errMsg = null },
                            label = { Text("Current Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = { newPassword = it; errMsg = null },
                            label = { Text("New Password (min 6)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it; errMsg = null },
                            label = { Text("Confirm New Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    2 -> {
                        OutlinedTextField(
                            value = newEmail,
                            onValueChange = { newEmail = it.trim(); emailOtp = null; emailOtpInput = ""; errMsg = null },
                            label = { Text("New Email") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (emailOtp != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = TerminalBackground,
                                border = BorderStroke(1.dp, LuminousCyan.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("LOCAL CONFIRMATION CODE", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    Text(
                                        emailOtp.orEmpty(),
                                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                                        color = LuminousCyan
                                    )
                                    Text(
                                        "No SMTP server configured — enter this code to confirm.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = emailOtpInput,
                                onValueChange = { emailOtpInput = it.filter(Char::isDigit).take(6); errMsg = null },
                                label = { Text("Enter 6-digit OTP") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (errMsg != null) {
                    Text(errMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = StatusError)
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                modifier = Modifier.height(48.dp),
                onClick = {
                    when (tab) {
                        0 -> {
                            accountStore.updateUsername(activeUid, newUsername)
                                .onSuccess {
                                    onNotify("Username updated to @${it.username}")
                                    onDismiss()
                                }
                                .onFailure { errMsg = it.message }
                        }
                        1 -> {
                            if (newPassword != confirmPassword) {
                                errMsg = "Passwords do not match."
                                return@Button
                            }
                            accountStore.updatePassword(activeUid, currentPassword, newPassword)
                                .onSuccess {
                                    onNotify("Password updated")
                                    onDismiss()
                                }
                                .onFailure { errMsg = it.message }
                        }
                        2 -> {
                            val eErr = com.example.moonvm.auth.AccountValidator.validateEmail(newEmail)
                            if (eErr != null) {
                                errMsg = eErr
                                return@Button
                            }
                            if (emailOtp == null) {
                                emailOtp = accountStore.generateEmailOtp()
                                errMsg = null
                                return@Button
                            }
                            if (emailOtpInput.trim() != emailOtp) {
                                errMsg = "Incorrect verification code."
                                return@Button
                            }
                            accountStore.updateEmail(activeUid, newEmail)
                                .onSuccess {
                                    onNotify("Email updated to ${it.email}")
                                    onDismiss()
                                }
                                .onFailure { errMsg = it.message }
                        }
                    }
                }
            ) {
                Text(if (tab == 2 && emailOtp == null) "Send Code" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
