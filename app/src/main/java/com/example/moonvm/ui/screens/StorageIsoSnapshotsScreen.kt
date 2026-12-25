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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Storage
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.model.DiskFormat
import com.example.moonvm.model.IsoImage
import com.example.moonvm.model.NetworkMode
import com.example.moonvm.model.UiState
import com.example.moonvm.model.VirtualDisk
import com.example.moonvm.model.VmSnapshot
import com.example.moonvm.monitor.DeviceTelemetry
import com.example.moonvm.ui.components.EmptyWorkstationState
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.SectionHeader
import com.example.moonvm.ui.components.StatusPill
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun StorageScreen(viewModel: MoonVmViewModel) {
    val disksState by viewModel.disksState.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val inAppImages by viewModel.inAppImages.collectAsStateWithLifecycle()
    val inAppVms by viewModel.inAppVms.collectAsStateWithLifecycle()
    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val disks = (disksState as? UiState.Success)?.data ?: emptyList()
    val appVmBytes = remember(inAppVms) { viewModel.inAppVmStore.totalStorageBytes() }
    val appImageBytes = remember(inAppImages) { inAppImages.sumOf { it.sizeBytes } }

    var showCreate by remember { mutableStateOf(false) }
    var inspectOutput by remember { mutableStateOf<Pair<String, String>?>(null) }
    var resizeTarget by remember { mutableStateOf<VirtualDisk?>(null) }
    var resizeGb by remember { mutableStateOf("24") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Virtual Disks",
                subtitle = "QCOW2 & RAW image management (confirmation before changes)",
                trailing = {
                    Button(onClick = { showCreate = true }, colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Create")
                    }
                }
            )
        }
        item {
            GlassCard(modifier = Modifier.fillMaxWidth(), borderColor = LuminousCyan.copy(alpha = 0.35f)) {
                Text("App-Private Storage (No Termux)", style = MaterialTheme.typography.titleMedium, color = LuminousCyan)
                Spacer(Modifier.height(4.dp))
                Text(
                    "In-App VMs: ${inAppVms.size} (${DeviceTelemetry.formatBytes(appVmBytes)}) • Stored Images: ${inAppImages.size} (${DeviceTelemetry.formatBytes(appImageBytes)})",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = StatusRunning
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "All ISO, IMG, QCOW2 files, VM disks, and snapshots here live inside MoonVM private storage. Uninstalling MoonVM or clearing app data deletes them automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                if (inAppImages.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        inAppImages.forEach { img ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(img.name, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "${img.extension.uppercase()} • ${DeviceTelemetry.formatBytes(img.sizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = TextMuted
                                    )
                                }
                                IconButton(onClick = { viewModel.deleteInAppImage(img.name) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete ${img.name}", tint = StatusError)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (disks.isEmpty()) {
            item {
                EmptyWorkstationState(
                    icon = Icons.Outlined.Storage,
                    title = "No Virtual Disks",
                    description = "Create a sparse QCOW2 or RAW disk image on your Termux, Linux, or Docker host."
                )
            }
        } else {
            items(disks, key = { it.id }) { disk ->
                val host = hosts.firstOrNull { it.id == disk.hostId } ?: hosts.firstOrNull()
                val usingVm = viewModel.findVmUsingDisk(disk)
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(disk.name, style = MaterialTheme.typography.titleMedium)
                                if (usingVm != null) {
                                    StatusPill("IN USE", StatusWarning, StatusWarningContainer)
                                }
                            }
                            Text("${disk.format} • ${disk.capacityGb} GB virtual • ${DeviceTelemetry.formatBytes(disk.actualBytes)} used", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                            Text(disk.path, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextMuted)
                            Text(
                                if (usingVm != null) "Attached to VM: ${usingVm.name} • Health: ${disk.health}"
                                else "Unattached • Health: ${disk.health}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (usingVm != null) StatusWarning else TextSecondary
                            )
                        }
                        Row {
                            if (host != null) {
                                IconButton(onClick = {
                                    viewModel.inspectDisk(disk, host) { out -> inspectOutput = disk.name to out }
                                }) { Icon(Icons.Outlined.Info, "Inspect disk", tint = LuminousCyan) }
                            }
                            IconButton(
                                onClick = { viewModel.deleteDiskRecord(disk.id) }
                            ) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = if (usingVm != null) "Disk in use" else "Remove record",
                                    tint = if (usingVm != null) TextMuted else StatusError
                                )
                            }
                        }
                    }
                    if (host != null) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = { resizeTarget = disk; resizeGb = (disk.capacityGb + 8L).toString() }) {
                            Text("Resize Disk")
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("debian.qcow2") }
        var path by remember { mutableStateOf("~/MoonVM/VirtualDisks/debian.qcow2") }
        var format by remember { mutableStateOf(DiskFormat.QCOW2) }
        var capGb by remember { mutableStateOf("16") }
        var runOnHost by remember { mutableStateOf(true) }
        val host = hosts.firstOrNull()

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Virtual Disk") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Filename") }, singleLine = true)
                    OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("Host Path") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiskFormat.entries.forEach { f ->
                            FilterChip(selected = format == f, onClick = { format = f }, label = { Text(f.label) })
                        }
                    }
                    OutlinedTextField(value = capGb, onValueChange = { capGb = it.filter(Char::isDigit) }, label = { Text("Capacity (GB)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = runOnHost, onCheckedChange = { runOnHost = it })
                        Text("Run qemu-img create on host now", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(enabled = host != null && name.isNotBlank(), onClick = {
                    if (host != null) {
                        viewModel.createDisk(
                            VirtualDisk(hostId = host.id, name = name.trim(), path = path.trim(), format = format.name, capacityGb = capGb.toLongOrNull() ?: 16L, health = "Created"),
                            host,
                            runOnHost
                        )
                    }
                    showCreate = false
                }) { Text("Create Disk") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    inspectOutput?.let { (diskName, out) ->
        AlertDialog(
            onDismissRequest = { inspectOutput = null },
            title = { Text("qemu-img info: $diskName") },
            text = {
                Surface(shape = RoundedCornerShape(10.dp), color = TerminalBackground, border = BorderStroke(1.dp, GlassBorder)) {
                    Text(out, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = LuminousCyan, modifier = Modifier.padding(12.dp))
                }
            },
            confirmButton = { Button(onClick = { inspectOutput = null }) { Text("Close") } }
        )
    }

    resizeTarget?.let { disk ->
        val host = hosts.firstOrNull { it.id == disk.hostId } ?: hosts.firstOrNull()
        AlertDialog(
            onDismissRequest = { resizeTarget = null },
            title = { Text("Resize '${disk.name}'?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Back up your disk image before resizing. Shrinking may corrupt filesystems.", style = MaterialTheme.typography.bodySmall, color = StatusWarning)
                    OutlinedTextField(value = resizeGb, onValueChange = { resizeGb = it.filter(Char::isDigit) }, label = { Text("New Capacity (GB)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val target = resizeGb.toIntOrNull()
                    if (host != null && target != null && target > 0) viewModel.resizeDisk(disk, host, target)
                    resizeTarget = null
                }) { Text("Confirm Resize") }
            },
            dismissButton = { TextButton(onClick = { resizeTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun IsoLibraryScreen(viewModel: MoonVmViewModel) {
    val context = LocalContext.current
    val isosState by viewModel.isosState.collectAsStateWithLifecycle()
    val vmsState by viewModel.vmsState.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()

    val isos = (isosState as? UiState.Success)?.data ?: emptyList()
    val vms = (vmsState as? UiState.Success)?.data ?: emptyList()
    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()

    var showAdd by remember { mutableStateOf(false) }
    var showDownloadUrl by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf("") }
    var draftPath by remember { mutableStateOf("~/MoonVM/ISO/") }
    var draftSize by remember { mutableStateOf(0L) }
    var draftArch by remember { mutableStateOf("aarch64") }

    val pickIsoMeta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    draftName = c.getString(0) ?: ""
                    draftSize = c.getLong(1)
                    draftPath = "~/MoonVM/ISO/$draftName"
                }
            }
            showAdd = true
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "ISO / Image Library",
                subtitle = "Attach installers or download .iso / .img / .qcow2 files",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { showDownloadUrl = true }, modifier = Modifier.height(48.dp)) { Text("URL") }
                        OutlinedButton(onClick = { pickIsoMeta.launch(arrayOf("*/*")) }, modifier = Modifier.height(48.dp)) { Text("Pick") }
                        Button(onClick = { showAdd = true }, colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue), modifier = Modifier.height(48.dp)) { Text("Add") }
                    }
                }
            )
        }
        if (isos.isEmpty()) {
            item {
                EmptyWorkstationState(
                    icon = Icons.Outlined.Album,
                    title = "No ISO Images Registered",
                    description = "Register an ISO already stored on your Termux/Linux host, or pick a local ISO file to register its metadata."
                )
            }
        } else {
            items(isos, key = { it.id }) { iso ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(iso.filename, style = MaterialTheme.typography.titleMedium)
                            Text("${iso.architecture} • ${DeviceTelemetry.formatBytes(iso.sizeBytes)}", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                            Text(iso.path, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextMuted)
                        }
                        IconButton(onClick = { viewModel.deleteIso(iso.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, "Delete ISO record", tint = StatusError)
                        }
                    }
                    if (vms.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            vms.forEach { vm ->
                                val attached = vm.isoPath == iso.path
                                FilterChip(
                                    selected = attached,
                                    onClick = { viewModel.attachIsoToVm(vm.id, if (attached) null else iso.path) },
                                    label = { Text(if (attached) "Eject: ${vm.name}" else "Attach: ${vm.name}") }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Register ISO Image") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = draftName, onValueChange = { draftName = it }, label = { Text("ISO Filename") }, singleLine = true)
                    OutlinedTextField(value = draftPath, onValueChange = { draftPath = it }, label = { Text("Host Path") }, singleLine = true)
                    OutlinedTextField(value = draftArch, onValueChange = { draftArch = it }, label = { Text("Architecture") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = draftName.isNotBlank() && hosts.isNotEmpty(), onClick = {
                    val host = hosts.first()
                    viewModel.saveIso(IsoImage(hostId = host.id, filename = draftName.trim(), path = draftPath.trim(), sizeBytes = draftSize, architecture = draftArch.trim()))
                    showAdd = false
                }) { Text("Save ISO") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }

    if (showDownloadUrl) {
        var dlUrl by remember { mutableStateOf("") }
        var dlName by remember { mutableStateOf("") }
        var saveToDisks by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showDownloadUrl = false },
            title = { Text("Download .iso / .img / .qcow2") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dlUrl,
                        onValueChange = {
                            dlUrl = it
                            if (it.endsWith(".img", ignoreCase = true) || it.endsWith(".qcow2", ignoreCase = true)) saveToDisks = true
                            else if (it.endsWith(".iso", ignoreCase = true)) saveToDisks = false
                        },
                        label = { Text("HTTPS URL") },
                        placeholder = { Text("https://.../image.img") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = dlName,
                        onValueChange = { dlName = it },
                        label = { Text("Filename (optional)") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !saveToDisks, onClick = { saveToDisks = false }, label = { Text("ISOs") })
                        FilterChip(selected = saveToDisks, onClick = { saveToDisks = true }, label = { Text("VirtualDisks") })
                    }
                }
            },
            confirmButton = {
                Button(enabled = dlUrl.trim().startsWith("https://"), onClick = {
                    viewModel.downloadImageUrlToLocal(dlUrl, dlName, saveToDisks)
                    showDownloadUrl = false
                }) { Text("Download") }
            },
            dismissButton = { TextButton(onClick = { showDownloadUrl = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun SnapshotsScreen(viewModel: MoonVmViewModel) {
    val snapsState by viewModel.snapshotsState.collectAsStateWithLifecycle()
    val vmsState by viewModel.vmsState.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()

    val snaps = (snapsState as? UiState.Success)?.data ?: emptyList()
    val vms = (vmsState as? UiState.Success)?.data ?: emptyList()
    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()

    var showCreate by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf<VmSnapshot?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Snapshots",
                subtitle = "Create & revert QEMU QCOW2 checkpoints",
                trailing = {
                    Button(onClick = { showCreate = true }, enabled = vms.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue)) {
                        Text("Snapshot")
                    }
                }
            )
        }
        if (snaps.isEmpty()) {
            item {
                EmptyWorkstationState(
                    icon = Icons.Outlined.PhotoCamera,
                    title = "No Snapshots Yet",
                    description = "Capture a clean VM state before OS upgrades or risky experiments."
                )
            }
        } else {
            items(snaps, key = { it.id }) { snap ->
                val vm = vms.firstOrNull { it.id == snap.vmId }
                val host = hosts.firstOrNull { it.id == (snap.hostId ?: vm?.hostId) }
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(snap.name, style = MaterialTheme.typography.titleMedium)
                            Text("VM: ${vm?.name ?: snap.vmId} • ${snap.sizeNote}", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                            if (snap.description.isNotBlank()) Text(snap.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Row {
                            IconButton(onClick = { confirmRestore = snap }) {
                                Icon(Icons.Outlined.Restore, "Restore snapshot", tint = StatusWarning)
                            }
                            IconButton(onClick = { viewModel.deleteSnapshot(snap, vm, host) }) {
                                Icon(Icons.Outlined.DeleteOutline, "Delete snapshot", tint = StatusError)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate && vms.isNotEmpty()) {
        var selectedVm by remember { mutableStateOf(vms.first()) }
        var name by remember { mutableStateOf("clean-boot") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Snapshot") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        vms.forEach { vm ->
                            FilterChip(selected = selectedVm.id == vm.id, onClick = { selectedVm = vm }, label = { Text(vm.name) })
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Snapshot Name") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") })
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val host = hosts.firstOrNull { it.id == selectedVm.hostId } ?: hosts.firstOrNull()
                    if (host != null) viewModel.createSnapshot(selectedVm, host, name.trim(), desc.trim())
                    showCreate = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    confirmRestore?.let { snap ->
        val vm = vms.firstOrNull { it.id == snap.vmId }
        val host = hosts.firstOrNull { it.id == (snap.hostId ?: vm?.hostId) }
        AlertDialog(
            onDismissRequest = { confirmRestore = null },
            title = { Text("Revert to '${snap.name}'?") },
            text = { Text("All disk changes made after this snapshot was captured will be permanently discarded. Stop the VM before reverting.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusWarning),
                    onClick = {
                        if (vm != null && host != null) viewModel.restoreSnapshot(snap, vm, host)
                        confirmRestore = null
                    }
                ) { Text("Revert VM") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun NetworkScreen(viewModel: MoonVmViewModel) {
    val vmsState by viewModel.vmsState.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val vms = (vmsState as? UiState.Success)?.data ?: emptyList()
    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Network Configuration",
                subtitle = "Rootless SLIRP forwarding on Termux; Bridge/TAP on Linux"
            )
        }
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Lan, null, tint = LuminousCyan)
                    Column {
                        Text("Android Termux Networking", style = MaterialTheme.typography.titleMedium)
                        Text("Uses QEMU user-mode (SLIRP) with zero root privileges. Bridge/TAP require Linux CAP_NET_ADMIN.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill("USER/SLIRP: READY", StatusRunning, StatusRunningContainer)
                    StatusPill("BRIDGE/TAP: LINUX ONLY", StatusWarning, StatusWarningContainer)
                }
            }
        }
        items(vms, key = { it.id }) { vm ->
            val host = hosts.firstOrNull { it.id == vm.hostId }
            var forwardsDraft by remember(vm.portForwards) { mutableStateOf(vm.portForwards ?: "") }
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(vm.name, style = MaterialTheme.typography.titleMedium)
                Text("Mode: ${vm.networkModeEnum().label} • Host: ${host?.name ?: "Unassigned"}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = forwardsDraft,
                    onValueChange = { forwardsDraft = it },
                    label = { Text("Forwarded Ports (e.g. 2222:22,8080:80)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NetworkMode.entries.forEach { nm ->
                        FilterChip(
                            selected = vm.networkModeEnum() == nm,
                            onClick = { viewModel.saveVm(vm.copy(networkMode = nm.name), existingId = vm.id) },
                            label = { Text(nm.name) }
                        )
                    }
                    Button(onClick = {
                        viewModel.saveVm(vm.copy(portForwards = forwardsDraft.trim().ifEmpty { null }), existingId = vm.id)
                    }) { Text("Save Ports") }
                }
            }
        }
    }
}
