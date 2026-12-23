package com.example.moonvm.ui.screens

import android.provider.OpenableColumns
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.moonvm.model.FileEntry
import com.example.moonvm.model.TransferStatus
import com.example.moonvm.model.UiState
import com.example.moonvm.monitor.DeviceTelemetry
import com.example.moonvm.ui.components.EmptyWorkstationState
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.SectionHeader
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun FileManagerScreen(viewModel: MoonVmViewModel) {
    val context = LocalContext.current
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val selectedHostId by viewModel.selectedHostId.collectAsStateWithLifecycle()
    val hostTreeUri by viewModel.hostTreeUri.collectAsStateWithLifecycle()
    val hostFiles by viewModel.hostFiles.collectAsStateWithLifecycle()
    val hostFolderStack by viewModel.hostFolderStack.collectAsStateWithLifecycle()
    val guestDir by viewModel.guestDir.collectAsStateWithLifecycle()
    val guestFiles by viewModel.guestFiles.collectAsStateWithLifecycle()
    val guestLoading by viewModel.guestFilesLoading.collectAsStateWithLifecycle()
    val guestError by viewModel.guestFilesError.collectAsStateWithLifecycle()
    val transfers by viewModel.transfers.collectAsStateWithLifecycle()

    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val activeHost = hosts.firstOrNull { it.id == selectedHostId } ?: hosts.firstOrNull()

    // Strict separation between HOST FILES (SAF) and GUEST FILES (SFTP)
    var paneMode by remember { mutableStateOf("HOST") }
    var search by remember { mutableStateOf("") }
    var showMkdirDialog by remember { mutableStateOf(false) }
    var folderNameInput by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var pendingDownloadEntry by remember { mutableStateOf<FileEntry?>(null) }

    val pickHostFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.setHostTreeUri(uri)
    }

    val pickUploadFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && activeHost != null) {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "upload_${System.currentTimeMillis()}"
            viewModel.uploadUriToGuest(activeHost, uri, name)
        }
    }

    val createDownloadFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val entry = pendingDownloadEntry
        if (uri != null && entry != null && activeHost != null) {
            viewModel.downloadGuestFileToUri(activeHost, entry, uri)
        }
        pendingDownloadEntry = null
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionHeader(
            title = "File Manager",
            subtitle = "Strictly separated HOST (Android SAF) and GUEST (SFTP)"
        )

        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = paneMode == "HOST",
                onClick = { paneMode = "HOST" },
                label = { Text("HOST FILES (SAF)") }
            )
            FilterChip(
                selected = paneMode == "GUEST",
                onClick = {
                    paneMode = "GUEST"
                    if (activeHost != null && guestFiles.isEmpty()) viewModel.listGuestFiles(activeHost)
                },
                label = { Text("GUEST FILES (SFTP)") }
            )
            OutlinedButton(onClick = { showMkdirDialog = true }, modifier = Modifier.height(48.dp)) {
                Icon(Icons.Outlined.CreateNewFolder, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("New Folder")
            }
            if (paneMode == "GUEST" && activeHost != null) {
                OutlinedButton(onClick = { pickUploadFile.launch(arrayOf("*/*")) }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.UploadFile, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Upload")
                }
            } else {
                OutlinedButton(onClick = { pickHostFolder.launch(null) }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pick Folder")
                }
            }
        }

        // Breadcrumb bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = SlateSurface,
            border = BorderStroke(1.dp, GlassBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (paneMode == "HOST") {
                        val rootName = hostTreeUri?.lastPathSegment?.replace(":", " / ") ?: "No SAF folder selected"
                        val sub = if (hostFolderStack.isNotEmpty()) " / " + hostFolderStack.joinToString(" / ") { it.second } else ""
                        rootName + sub
                    } else {
                        "${activeHost?.name ?: "Host"} : ${guestDir.ifBlank { "~" }}"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = LuminousCyan,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Row {
                    if (paneMode == "HOST" && hostFolderStack.isNotEmpty()) {
                        IconButton(onClick = { viewModel.navigateHostUp() }) {
                            Icon(Icons.Outlined.ArrowUpward, "Parent folder", tint = TextSecondary)
                        }
                    }
                    if (paneMode == "GUEST" && activeHost != null && guestDir.contains("/") && guestDir != "/") {
                        IconButton(onClick = {
                            val parent = guestDir.substringBeforeLast("/", "/").ifBlank { "/" }
                            viewModel.listGuestFiles(activeHost, parent)
                        }) { Icon(Icons.Outlined.ArrowUpward, "Parent directory", tint = TextSecondary) }
                    }
                    IconButton(onClick = {
                        if (paneMode == "HOST") viewModel.refreshHostFiles()
                        else activeHost?.let { viewModel.listGuestFiles(it) }
                    }) { Icon(Icons.Outlined.Refresh, "Refresh", tint = LuminousCyan) }
                }
            }
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Search current folder...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        // Active Transfer Queue
        if (transfers.isNotEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Transfers (${transfers.size})", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                Spacer(Modifier.height(6.dp))
                transfers.take(3).forEach { tx ->
                    val pct = if (tx.totalBytes > 0L) (tx.bytesTransferred.toFloat() / tx.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${tx.direction}: ${tx.filename}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), maxLines = 1)
                            val col = when (tx.status) {
                                TransferStatus.COMPLETED -> StatusRunning
                                TransferStatus.FAILED, TransferStatus.CANCELLED -> StatusError
                                else -> StatusWarning
                            }
                            Text(tx.status.name, style = MaterialTheme.typography.labelSmall, color = col)
                            if (tx.status == TransferStatus.TRANSFERRING) {
                                IconButton(onClick = { viewModel.cancelTransfer(tx.id) }) {
                                    Icon(Icons.Outlined.Close, "Cancel transfer", Modifier.size(16.dp), tint = StatusError)
                                }
                            } else if ((tx.status == TransferStatus.FAILED || tx.status == TransferStatus.CANCELLED) && activeHost != null) {
                                TextButton(onClick = { viewModel.retryTransfer(tx.id, activeHost) }) {
                                    Text("Retry", color = LuminousCyan)
                                }
                            }
                        }
                        LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth().height(4.dp), color = LuminousCyan)
                        val etaText = if (tx.status == TransferStatus.TRANSFERRING && tx.totalBytes > tx.bytesTransferred) {
                            " • ETA ${DeviceTelemetry.formatEta(tx.totalBytes - tx.bytesTransferred, tx.speedBytesPerSec)}"
                        } else ""
                        Text(
                            "${DeviceTelemetry.formatBytes(tx.bytesTransferred)} / ${DeviceTelemetry.formatBytes(tx.totalBytes)} • ${DeviceTelemetry.formatBytes(tx.speedBytesPerSec)}/s$etaText",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
            }
        }

        // File List
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (paneMode == "HOST") {
                if (hostTreeUri == null) {
                    item {
                        EmptyWorkstationState(
                            icon = Icons.Outlined.FolderOpen,
                            title = "Select Allowed Host Directory",
                            description = "Pick Download or Termux-shared storage via Android SAF (zero broad permissions). In Termux, run `termux-setup-storage` first.",
                            action = {
                                Button(onClick = { pickHostFolder.launch(null) }, colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)) {
                                    Text("Select Directory")
                                }
                            }
                        )
                    }
                } else {
                    val filtered = hostFiles.filter { search.isBlank() || it.name.contains(search, true) }
                    items(filtered, key = { it.path }) { entry ->
                        FileRowCard(
                            entry = entry,
                            onOpen = { if (entry.isDirectory) viewModel.openHostSubfolder(entry) },
                            onRename = null,
                            onDownload = null,
                            onDelete = { viewModel.deleteHostFile(entry) }
                        )
                    }
                }
            } else {
                if (guestLoading) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(color = LuminousCyan)
                        }
                    }
                } else if (guestError != null) {
                    item {
                        EmptyWorkstationState(
                            icon = Icons.Outlined.Folder,
                            title = "SFTP Unavailable",
                            description = guestError.orEmpty()
                        )
                    }
                } else if (activeHost == null) {
                    item {
                        EmptyWorkstationState(
                            icon = Icons.Outlined.Folder,
                            title = "No Host Selected",
                            description = "Add an SSH host on the Dashboard first to browse Guest SFTP files."
                        )
                    }
                } else {
                    val filtered = guestFiles.filter { search.isBlank() || it.name.contains(search, true) }
                    if (filtered.isEmpty()) {
                        item {
                            GlassCard(Modifier.fillMaxWidth()) {
                                Text("Directory is empty. Tap Refresh or Upload.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    } else {
                        items(filtered, key = { it.path }) { entry ->
                            FileRowCard(
                                entry = entry,
                                onOpen = { if (entry.isDirectory) viewModel.listGuestFiles(activeHost, entry.path) },
                                onRename = { renameTarget = entry; renameInput = entry.name },
                                onDownload = if (!entry.isDirectory) {
                                    { pendingDownloadEntry = entry; createDownloadFile.launch(entry.name) }
                                } else null,
                                onDelete = { viewModel.deleteGuestEntry(activeHost, entry) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showMkdirDialog) {
        AlertDialog(
            onDismissRequest = { showMkdirDialog = false },
            title = { Text("Create Folder (${paneMode})") },
            text = { OutlinedTextField(value = folderNameInput, onValueChange = { folderNameInput = it }, label = { Text("Folder Name") }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    if (folderNameInput.isNotBlank()) {
                        if (paneMode == "HOST") viewModel.createHostFolder(folderNameInput.trim())
                        else activeHost?.let { viewModel.createGuestFolder(it, folderNameInput.trim()) }
                    }
                    folderNameInput = ""
                    showMkdirDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showMkdirDialog = false }) { Text("Cancel") } }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename '${target.name}'") },
            text = { OutlinedTextField(value = renameInput, onValueChange = { renameInput = it }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    if (renameInput.isNotBlank() && activeHost != null) {
                        viewModel.renameGuestEntry(activeHost, target, renameInput.trim())
                    }
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FileRowCard(
    entry: FileEntry,
    onOpen: () -> Unit,
    onRename: (() -> Unit)?,
    onDownload: (() -> Unit)?,
    onDelete: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth(), onClick = if (entry.isDirectory) onOpen else null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile,
                    contentDescription = null,
                    tint = if (entry.isDirectory) LuminousCyan else TextSecondary
                )
                Column {
                    Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text(
                        "${entry.permissions} • ${if (entry.isDirectory) "Folder" else DeviceTelemetry.formatBytes(entry.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = TextMuted
                    )
                }
            }
            Row {
                if (onDownload != null) {
                    IconButton(onClick = onDownload) {
                        Icon(Icons.Outlined.Download, contentDescription = "Download file", tint = LuminousCyan)
                    }
                }
                if (onRename != null) {
                    IconButton(onClick = onRename) {
                        Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = "Rename", tint = TextSecondary)
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = StatusError)
                }
            }
        }
    }
}
