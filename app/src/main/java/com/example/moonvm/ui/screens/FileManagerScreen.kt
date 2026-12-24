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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.localapi.RemoteApiFile
import com.example.moonvm.model.FileEntry
import com.example.moonvm.model.TransferStatus
import kotlinx.coroutines.launch
import java.io.File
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

    val scope = rememberCoroutineScope()
    val inAppVms by viewModel.inAppVms.collectAsStateWithLifecycle()

    // Strict separation between HOST (SAF), GUEST (SFTP), and API / IN-APP PATH
    var paneMode by rememberSaveable { mutableStateOf("HOST") }
    var search by rememberSaveable { mutableStateOf("") }
    var showMkdirDialog by remember { mutableStateOf(false) }
    var folderNameInput by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var pendingDownloadEntry by remember { mutableStateOf<FileEntry?>(null) }

    // Custom Termux API / In-App VM path upload & download state
    var pathTargetType by rememberSaveable { mutableStateOf("TERMUX") } // TERMUX or INAPP
    var apiPathInput by rememberSaveable { mutableStateOf("~/MoonVM/Shared") }
    var apiFiles by remember { mutableStateOf<List<RemoteApiFile>>(emptyList()) }
    var apiFilesLoading by remember { mutableStateOf(false) }
    var apiFilesError by remember { mutableStateOf<String?>(null) }
    var pendingApiDownload by remember { mutableStateOf<RemoteApiFile?>(null) }

    var selectedInAppVmId by rememberSaveable { mutableStateOf<String?>(null) }
    var inAppSubPath by rememberSaveable { mutableStateOf("") }
    var inAppFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var pendingInAppDownload by remember { mutableStateOf<File?>(null) }

    fun refreshApiFiles(dir: String = apiPathInput) {
        apiFilesLoading = true
        apiFilesError = null
        scope.launch {
            viewModel.listApiPathFiles(dir)
                .onSuccess { (resolved, list) ->
                    apiPathInput = resolved
                    apiFiles = list
                }
                .onFailure { err ->
                    apiFilesError = err.message ?: "Local API offline"
                }
            apiFilesLoading = false
        }
    }

    fun refreshInAppFiles() {
        inAppFiles = viewModel.inAppVmStore.listFiles(selectedInAppVmId, inAppSubPath)
    }

    LaunchedEffect(paneMode, pathTargetType, selectedInAppVmId, inAppSubPath) {
        if (paneMode == "PATH") {
            if (pathTargetType == "INAPP") refreshInAppFiles()
            else if (apiFiles.isEmpty()) refreshApiFiles(apiPathInput)
        }
    }

    val pickHostFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.setHostTreeUri(uri)
    }

    val pickUploadFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "upload_${System.currentTimeMillis()}"
            if (paneMode == "PATH") {
                if (pathTargetType == "TERMUX") {
                    viewModel.uploadUriToApiPath(uri, apiPathInput, name) { refreshApiFiles(apiPathInput) }
                } else {
                    viewModel.uploadUriToInAppVm(selectedInAppVmId, uri, inAppSubPath, name) { refreshInAppFiles() }
                }
            } else if (activeHost != null) {
                viewModel.uploadUriToGuest(activeHost, uri, name)
            }
        }
    }

    val createDownloadFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) {
            val entry = pendingDownloadEntry
            val apiFile = pendingApiDownload
            val localFile = pendingInAppDownload
            when {
                entry != null && activeHost != null -> viewModel.downloadGuestFileToUri(activeHost, entry, uri)
                apiFile != null -> viewModel.downloadApiFileToUri(apiFile.path, uri)
                localFile != null -> viewModel.downloadInAppFileToUri(localFile, uri)
            }
        }
        pendingDownloadEntry = null
        pendingApiDownload = null
        pendingInAppDownload = null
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
                label = { Text("HOST (SAF)") }
            )
            FilterChip(
                selected = paneMode == "GUEST",
                onClick = {
                    paneMode = "GUEST"
                    if (activeHost != null && guestFiles.isEmpty()) viewModel.listGuestFiles(activeHost)
                },
                label = { Text("GUEST (SFTP)") }
            )
            FilterChip(
                selected = paneMode == "PATH",
                onClick = { paneMode = "PATH" },
                label = { Text("UPLOAD / PATH") },
                modifier = Modifier.testTag("files_path_mode_chip")
            )
            if (paneMode != "PATH") {
                OutlinedButton(onClick = { showMkdirDialog = true }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.CreateNewFolder, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New Folder")
                }
            }
            if ((paneMode == "GUEST" && activeHost != null) || paneMode == "PATH") {
                OutlinedButton(
                    onClick = { pickUploadFile.launch(arrayOf("*/*")) },
                    modifier = Modifier.height(48.dp).testTag("files_upload_to_path_button")
                ) {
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

        if (paneMode == "PATH") {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = pathTargetType == "TERMUX",
                        onClick = { pathTargetType = "TERMUX"; refreshApiFiles(apiPathInput) },
                        label = { Text("Termux API Path") }
                    )
                    FilterChip(
                        selected = pathTargetType == "INAPP",
                        onClick = { pathTargetType = "INAPP"; refreshInAppFiles() },
                        label = { Text("In-App VM Storage") }
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (pathTargetType == "TERMUX") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = apiPathInput,
                            onValueChange = { apiPathInput = it },
                            label = { Text("Target Path (Termux)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { refreshApiFiles(apiPathInput) },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                            modifier = Modifier.height(48.dp)
                        ) { Text("Open") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("~/MoonVM/Shared", "~/MoonVM/ISOs", "~/MoonVM/VirtualDisks", "~").forEach { quick ->
                            FilterChip(
                                selected = apiPathInput == quick,
                                onClick = { apiPathInput = quick; refreshApiFiles(quick) },
                                label = { Text(quick) }
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedInAppVmId == null,
                            onClick = { selectedInAppVmId = null; inAppSubPath = "" },
                            label = { Text("Shared Storage") }
                        )
                        inAppVms.forEach { ivm ->
                            FilterChip(
                                selected = selectedInAppVmId == ivm.id,
                                onClick = { selectedInAppVmId = ivm.id; inAppSubPath = "" },
                                label = { Text(ivm.name) }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = inAppSubPath,
                            onValueChange = { inAppSubPath = it },
                            label = { Text("Subfolder inside VM rootfs") },
                            placeholder = { Text("e.g. shared or home/user") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        if (inAppSubPath.isNotBlank()) {
                            IconButton(onClick = {
                                inAppSubPath = inAppSubPath.substringBeforeLast('/', "").trim('/')
                            }) {
                                Icon(Icons.Outlined.ArrowUpward, "Parent folder", tint = LuminousCyan)
                            }
                        }
                        IconButton(onClick = { refreshInAppFiles() }) {
                            Icon(Icons.Outlined.Refresh, "Refresh", tint = LuminousCyan)
                        }
                    }
                }
            }
        } else {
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
            } else if (paneMode == "PATH") {
                if (pathTargetType == "TERMUX") {
                    when {
                        apiFilesLoading -> item {
                            Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                                CircularProgressIndicator(color = LuminousCyan)
                            }
                        }
                        apiFilesError != null -> item {
                            EmptyWorkstationState(
                                icon = Icons.Outlined.Folder,
                                title = "Termux API Path Unavailable",
                                description = apiFilesError.orEmpty()
                            )
                        }
                        else -> {
                            val filtered = apiFiles.filter { search.isBlank() || it.name.contains(search, true) }
                            if (filtered.isEmpty()) {
                                item {
                                    GlassCard(Modifier.fillMaxWidth()) {
                                        Text("Folder is empty. Tap Upload to send a file to $apiPathInput.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                }
                            } else {
                                items(filtered, key = { it.path }) { rf ->
                                    FileRowCard(
                                        entry = FileEntry(
                                            name = rf.name,
                                            path = rf.path,
                                            isDirectory = rf.isDirectory,
                                            sizeBytes = rf.sizeBytes,
                                            modifiedMs = rf.modifiedMs,
                                            permissions = if (rf.isDirectory) "drwxr-xr-x" else "-rw-r--r--",
                                            isGuest = true
                                        ),
                                        onOpen = { if (rf.isDirectory) refreshApiFiles(rf.path) },
                                        onRename = null,
                                        onDownload = if (!rf.isDirectory) {
                                            {
                                                pendingApiDownload = rf
                                                createDownloadFile.launch(rf.name)
                                            }
                                        } else null,
                                        onDelete = {}
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val filtered = inAppFiles.filter { search.isBlank() || it.name.contains(search, true) }
                    if (filtered.isEmpty()) {
                        item {
                            GlassCard(Modifier.fillMaxWidth()) {
                                Text("No files here yet. Tap Upload to store files directly inside app storage.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    } else {
                        items(filtered, key = { it.absolutePath }) { file ->
                            FileRowCard(
                                entry = FileEntry(
                                    name = file.name,
                                    path = file.absolutePath,
                                    isDirectory = file.isDirectory,
                                    sizeBytes = if (file.isFile) file.length() else 0L,
                                    modifiedMs = file.lastModified(),
                                    permissions = if (file.isDirectory) "drwxr-xr-x" else "-rw-r--r--",
                                    isGuest = false
                                ),
                                onOpen = {
                                    if (file.isDirectory) {
                                        inAppSubPath = listOf(inAppSubPath.trim('/'), file.name).filter { it.isNotBlank() }.joinToString("/")
                                    }
                                },
                                onRename = null,
                                onDownload = if (file.isFile) {
                                    {
                                        pendingInAppDownload = file
                                        createDownloadFile.launch(file.name)
                                    }
                                } else null,
                                onDelete = {
                                    file.deleteRecursively()
                                    refreshInAppFiles()
                                }
                            )
                        }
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
