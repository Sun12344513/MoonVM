package com.example.moonvm.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.localapi.MirrorEntry
import com.example.moonvm.localapi.OsCatalog
import com.example.moonvm.localapi.OsCatalogEntry
import com.example.moonvm.localapi.OsFamily
import kotlinx.coroutines.launch
import com.example.moonvm.monitor.DeviceTelemetry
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
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

private data class OsMirrorLink(
    val title: String,
    val subtitle: String,
    val url: String,
    val browsableDir: Boolean = true
)

private val DIRECT_OS_MIRRORS = listOf(
    OsMirrorLink(
        title = "Debian Cloud (.qcow2 / .img)",
        subtitle = "Direct index: cdimage.debian.org/cdimage/cloud/",
        url = "https://cdimage.debian.org/cdimage/cloud/"
    ),
    OsMirrorLink(
        title = "Ubuntu Cloud Images (.img)",
        subtitle = "Direct index: cloud-images.ubuntu.com/",
        url = "https://cloud-images.ubuntu.com/"
    ),
    OsMirrorLink(
        title = "Windows 10 Official ISO",
        subtitle = "Microsoft software download portal",
        url = "https://www.microsoft.com/software-download/windows10",
        browsableDir = false
    ),
    OsMirrorLink(
        title = "Windows 11 Official ISO",
        subtitle = "Microsoft software download portal",
        url = "https://www.microsoft.com/software-download/windows11",
        browsableDir = false
    ),
    OsMirrorLink(
        title = "Alpine Linux ARM64 Releases",
        subtitle = "Fast lightweight ISOs & tarballs",
        url = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/aarch64/"
    ),
    OsMirrorLink(
        title = "CirrOS Cloud Disk (.img)",
        subtitle = "Tiny Linux test cloud images",
        url = "https://download.cirros-cloud.net/0.6.2/"
    )
)

@Composable
fun OsLibraryScreen(
    viewModel: MoonVmViewModel,
    onNavigate: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val serverStatus by viewModel.localServerStatus.collectAsStateWithLifecycle()
    val sysInfo by viewModel.localSystemInfo.collectAsStateWithLifecycle()
    val localTasks by viewModel.localTasks.collectAsStateWithLifecycle()
    val localTel by viewModel.localTelemetry.collectAsStateWithLifecycle()
    val inAppImages by viewModel.inAppImages.collectAsStateWithLifecycle()
    val inAppDl by viewModel.inAppDownloadState.collectAsStateWithLifecycle()

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importImageUriToAppStorage(uri)
        }
    }

    val hostArch = sysInfo?.arch ?: localTel.arch
    var familyFilter by rememberSaveable { mutableStateOf("IMG") }
    var archOnlyNative by rememberSaveable { mutableStateOf(false) }
    var selectedEntry by remember { mutableStateOf<OsCatalogEntry?>(null) }
    var showUrlDownloadDialog by remember { mutableStateOf(false) }
    var browseMirrorUrl by remember { mutableStateOf<String?>(null) }

    val catalog = remember(familyFilter, archOnlyNative, hostArch) {
        OsCatalog.compatibleWith(hostArch, includeSlowEmulation = !archOnlyNative)
            .filter {
                when (familyFilter) {
                    "ALL" -> true
                    "IMG" -> it.imageFormat.lowercase() != "iso"
                    "ISO" -> it.imageFormat.lowercase() == "iso" && it.family == OsFamily.LINUX
                    else -> it.family.name == familyFilter
                }
            }
    }

    val activeDownloads = localTasks.filter { it.type == "DOWNLOAD_ISO" && it.status == "RUNNING" }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "OS Library",
                subtitle = "Download .ISO installers or .IMG / .QCOW2 disk images directly to Termux",
                trailing = {
                    OutlinedButton(
                        onClick = { showUrlDownloadDialog = true },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.CloudDownload, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("URL (.img/.iso)")
                    }
                }
            )
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth(), borderColor = LuminousCyan.copy(alpha = 0.35f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("App-Stored Images (No Termux)", style = MaterialTheme.typography.titleMedium, color = LuminousCyan)
                        Text(
                            "ISO, IMG & QCOW2 files saved inside MoonVM storage (${DeviceTelemetry.formatBytes(inAppImages.sumOf { it.sizeBytes })} used). Automatically deleted if you uninstall MoonVM or clear app data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.height(48.dp).testTag("import_app_image_button")
                    ) {
                        Icon(Icons.Outlined.UploadFile, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import")
                    }
                }
                if (inAppDl.active) {
                    Spacer(Modifier.height(8.dp))
                    Text("Saving ${inAppDl.filename} — ${inAppDl.progressPct}%", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                    LinearProgressIndicator(
                        progress = { (inAppDl.progressPct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(5.dp),
                        color = LuminousCyan
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (inAppDl.totalBytes > 0) "${DeviceTelemetry.formatBytes(inAppDl.downloadedBytes)} / ${DeviceTelemetry.formatBytes(inAppDl.totalBytes)}"
                            else DeviceTelemetry.formatBytes(inAppDl.downloadedBytes),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = TextMuted
                        )
                        TextButton(onClick = { viewModel.cancelInAppImageDownload() }, modifier = Modifier.height(48.dp)) {
                            Text("Cancel", color = StatusError)
                        }
                    }
                } else if (!inAppDl.error.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(inAppDl.error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = StatusError)
                }
                if (inAppImages.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        inAppImages.forEach { img ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, GlassBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(img.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${img.extension.uppercase()} • ${DeviceTelemetry.formatBytes(img.sizeBytes)}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                            color = LuminousCyan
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
        }

        if (activeDownloads.isNotEmpty()) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Active ISO Downloads (${activeDownloads.size})", style = MaterialTheme.typography.titleSmall, color = LuminousCyan)
                    Spacer(Modifier.height(6.dp))
                    activeDownloads.forEach { t ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text("${t.title} — ${t.progressPct}%", style = MaterialTheme.typography.labelSmall)
                            LinearProgressIndicator(
                                progress = { (t.progressPct / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = LuminousCyan
                            )
                            Text(
                                "${t.message} • ${DeviceTelemetry.formatBytes(t.speedBps)}/s" +
                                    (t.etaSec?.let { " • ETA ${it}s" } ?: ""),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Direct Cloud Mirror Directories", style = MaterialTheme.typography.titleMedium, color = LuminousCyan)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Jump directly to official OS directories (Debian Cloud, Ubuntu Cloud, Windows 10/11, Alpine, CirrOS) to browse or download .img / .qcow2 / .iso immediately.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DIRECT_OS_MIRRORS.forEach { mirror ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mirror.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(mirror.subtitle, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (mirror.browsableDir) {
                                        OutlinedButton(
                                            onClick = { browseMirrorUrl = mirror.url },
                                            modifier = Modifier.height(48.dp).testTag("browse_mirror_${mirror.title.take(10).lowercase().replace(' ', '_')}")
                                        ) {
                                            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Browse")
                                        }
                                    }
                                    IconButton(onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mirror.url)))
                                        }.onFailure { viewModel.notify("No browser found") }
                                    }) {
                                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open ${mirror.title}", tint = LuminousCyan)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = familyFilter == "IMG", onClick = { familyFilter = "IMG" }, label = { Text("Cloud IMG/QCOW2 (Default)") })
                FilterChip(selected = familyFilter == "ISO", onClick = { familyFilter = "ISO" }, label = { Text("ISOs (Slow)") })
                FilterChip(selected = familyFilter == OsFamily.WINDOWS.name, onClick = { familyFilter = OsFamily.WINDOWS.name }, label = { Text("Windows") })
                FilterChip(selected = familyFilter == "ALL", onClick = { familyFilter = "ALL" }, label = { Text("All (${OsCatalog.entries.size})") })
                FilterChip(selected = archOnlyNative, onClick = { archOnlyNative = !archOnlyNative }, label = { Text("Native Arch Only") })
            }
        }

        items(catalog, key = { it.id }) { entry ->
            val isArmHost = hostArch.lowercase().contains("arm") || hostArch.lowercase().contains("aarch64")
            val isNative = (isArmHost && entry.architecture == "aarch64") || (!isArmHost && entry.architecture == "x86_64")
            GlassCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${entry.imageFormat.uppercase()} • ${entry.family.label} • ${entry.architecture} • min ${entry.minRamMb} MB • ${entry.minDiskGb} GB",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = LuminousCyan
                        )
                    }
                    StatusPill(
                        label = if (isNative) "NATIVE" else "TCG EMU",
                        dotColor = if (isNative) StatusRunning else StatusWarning,
                        containerColor = if (isNative) StatusRunningContainer else StatusWarningContainer
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (entry.verifiedOfficial) {
                        StatusPill(
                            label = "VERIFIED",
                            dotColor = StatusRunning,
                            containerColor = StatusRunningContainer
                        )
                    }
                    Text(
                        entry.sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                entry.defaultLogin?.let { login ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Login: $login",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = if (login.contains("required", ignoreCase = true)) StatusWarning else StatusRunning
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(entry.installNote, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { selectedEntry = entry },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.CloudDownload, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                entry.requiresUserSuppliedIso -> "Configure (BYO ISO)"
                                entry.isDesktopPreset -> "Create VM"
                                entry.imageFormat.lowercase() != "iso" -> "Download ${entry.imageFormat.uppercase()}"
                                else -> "Create & Auto-Install"
                            }
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    selectedEntry?.let { entry ->
        val isDiskImage = entry.imageFormat.lowercase() != "iso"
        val isDesktop = entry.isDesktopPreset
        var vmName by remember(entry.id) { mutableStateOf(entry.name.substringBefore(" (").take(24)) }
        var ramMb by remember(entry.id) { mutableStateOf(entry.recommendedRamMb.toString()) }
        var cpuCores by remember(entry.id) { mutableStateOf("2") }
        var diskGb by remember(entry.id) { mutableStateOf(entry.minDiskGb.toString()) }
        var customUrl by remember(entry.id) { mutableStateOf("") }

        val availRamMb = ((sysInfo?.ramFreeBytes ?: localTel.ramAvailableBytes ?: 0L) / 1048576L)
        val reqRam = ramMb.toIntOrNull() ?: entry.recommendedRamMb
        val ramWarn = availRamMb > 0L && reqRam > availRamMb
        val freeDiskGb = ((sysInfo?.diskFreeBytes ?: localTel.storageFreeBytes ?: 0L) / 1073741824L)
        val diskWarn = freeDiskGb in 1..3

        AlertDialog(
            onDismissRequest = { selectedEntry = null },
            title = { Text(if (isDesktop) "Create ${entry.name}" else if (isDiskImage) "Download ${entry.name}" else "Create ${entry.name} VM") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isDesktop) {
                        OutlinedTextField(value = vmName, onValueChange = { vmName = it }, label = { Text("VM Name") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = cpuCores, onValueChange = { cpuCores = it.filter(Char::isDigit) }, label = { Text("vCPU") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = ramMb, onValueChange = { ramMb = it.filter(Char::isDigit) }, label = { Text("RAM (MB)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = diskGb, onValueChange = { diskGb = it.filter(Char::isDigit) }, label = { Text("Overlay Disk (GB)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                        entry.defaultLogin?.let { login ->
                            Text("Auto-login: $login", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = StatusRunning)
                        }
                        if (entry.architecture == "x86_64" && hostArch.lowercase().contains("arm")) {
                            Text("Note: AMD64 runs under TCG software emulation on ARM64 phones (slower than ARM64).", style = MaterialTheme.typography.labelSmall, color = StatusWarning)
                        }
                        if (ramWarn) {
                            Text("Warning: Requested $reqRam MB exceeds available RAM ($availRamMb MB). Lower RAM if QEMU fails to start.", style = MaterialTheme.typography.bodySmall, color = StatusError)
                        }
                        if (diskWarn) {
                            Text("Warning: Low host storage ($freeDiskGb GB free).", style = MaterialTheme.typography.bodySmall, color = StatusWarning)
                        }
                        Text("Pipeline: Base QCOW2 → SHA-512 Check → Overlay Disk → Cloud-Init XFCE4 → Boot to Desktop", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    } else if (isDiskImage) {
                        Text(
                            "Downloads ${entry.isoFilename} directly to ~/MoonVM/VirtualDisks/ and registers a ready-to-boot VM (no slow ISO setup).",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        entry.defaultLogin?.let { login ->
                            Text(
                                "Default Login: $login",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = if (login.contains("required", ignoreCase = true)) StatusWarning else StatusRunning
                            )
                        }
                        Text(
                            "Source: ${entry.sourceLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = LuminousCyan
                        )
                        Text(
                            entry.installNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    } else {
                        OutlinedTextField(value = vmName, onValueChange = { vmName = it }, label = { Text("VM Name") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = cpuCores, onValueChange = { cpuCores = it.filter(Char::isDigit) }, label = { Text("vCPU") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = ramMb, onValueChange = { ramMb = it.filter(Char::isDigit) }, label = { Text("RAM (MB)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = diskGb, onValueChange = { diskGb = it.filter(Char::isDigit) }, label = { Text("QCOW2 Disk (GB)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                        if (entry.requiresUserSuppliedIso) {
                            OutlinedTextField(
                                value = customUrl,
                                onValueChange = { customUrl = it },
                                label = { Text("Official HTTPS ISO URL") },
                                placeholder = { Text("https://...") },
                                singleLine = true
                            )
                        }
                        if (ramWarn) {
                            Text(
                                "Warning: Requested $reqRam MB exceeds available RAM ($availRamMb MB).",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusError
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Memory, null, tint = LuminousCyan, modifier = Modifier.size(16.dp))
                            Text("Step pipeline: Download ISO → SHA-256 → Create QCOW2 → Attach & Boot", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!entry.requiresUserSuppliedIso && !entry.officialIsoUrl.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = {
                                viewModel.downloadImageToAppStorage(entry.officialIsoUrl, entry.isoFilename)
                                selectedEntry = null
                            },
                            modifier = Modifier.height(48.dp)
                        ) { Text("Save in App") }
                    }
                    Button(
                        enabled = isDiskImage || (vmName.isNotBlank() && (!entry.requiresUserSuppliedIso || customUrl.startsWith("https://"))),
                        modifier = Modifier.height(48.dp),
                        onClick = {
                            val resolvedUrl = customUrl.takeIf { it.isNotBlank() } ?: entry.officialIsoUrl
                            if (!serverStatus.authorized && !resolvedUrl.isNullOrBlank()) {
                                viewModel.downloadImageToAppStorage(resolvedUrl, entry.isoFilename)
                                selectedEntry = null
                            } else {
                                viewModel.startOsAutoInstall(
                                    entry = entry,
                                    vmName = vmName,
                                    cpuCores = (cpuCores.toIntOrNull() ?: 2).coerceIn(1, 16),
                                    ramMb = reqRam.coerceIn(256, 16384),
                                    diskGb = (diskGb.toIntOrNull() ?: entry.minDiskGb).coerceIn(4, 256),
                                    customUrl = customUrl.takeIf { it.isNotBlank() }
                                )
                                selectedEntry = null
                                onNavigate(if (isDesktop) "vms" else "automation")
                            }
                        }
                    ) { Text(if (!serverStatus.authorized) "Save in App" else if (isDesktop) "Create VM" else if (isDiskImage) "Download ${entry.imageFormat.uppercase()}" else "Create VM") }
                }
            },
            dismissButton = { TextButton(onClick = { selectedEntry = null }) { Text("Cancel") } }
        )
    }

    if (showUrlDownloadDialog) {
        var dlUrl by remember { mutableStateOf("") }
        var dlName by remember { mutableStateOf("") }
        var saveInApp by remember { mutableStateOf(!serverStatus.authorized) }
        var saveToDisks by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showUrlDownloadDialog = false },
            title = { Text("Download Image (.img / .qcow2 / .iso)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dlUrl,
                        onValueChange = {
                            dlUrl = it
                            if (it.endsWith(".iso", ignoreCase = true)) saveToDisks = false
                            else if (it.endsWith(".img", ignoreCase = true) || it.endsWith(".qcow2", ignoreCase = true)) saveToDisks = true
                        },
                        label = { Text("HTTPS Image URL") },
                        placeholder = { Text("https://.../disk.img or .iso") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = dlName,
                        onValueChange = { dlName = it },
                        label = { Text("Filename (optional)") },
                        placeholder = { Text("Auto-detected from URL") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = saveInApp,
                            onClick = { saveInApp = true },
                            label = { Text("App Storage") }
                        )
                        FilterChip(
                            selected = !saveInApp,
                            onClick = { saveInApp = false },
                            label = { Text("Termux API") }
                        )
                    }
                    if (!saveInApp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = saveToDisks,
                                onClick = { saveToDisks = true },
                                label = { Text("VirtualDisks") }
                            )
                            FilterChip(
                                selected = !saveToDisks,
                                onClick = { saveToDisks = false },
                                label = { Text("ISOs") }
                            )
                        }
                    }
                    Text(
                        if (saveInApp) "Saves inside MoonVM app storage (filesDir). Deleted automatically if the app or app data is cleared."
                        else "Saves directly to ~/MoonVM/${if (saveToDisks) "VirtualDisks" else "ISOs"}/ via Termux Local API.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = dlUrl.trim().startsWith("https://"),
                    onClick = {
                        if (saveInApp) {
                            viewModel.downloadImageToAppStorage(dlUrl, dlName)
                            showUrlDownloadDialog = false
                        } else {
                            viewModel.downloadImageUrlToLocal(dlUrl, dlName, saveToDisks)
                            showUrlDownloadDialog = false
                            onNavigate("automation")
                        }
                    }
                ) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDownloadDialog = false }) { Text("Cancel") }
            }
        )
    }
    browseMirrorUrl?.let { startUrl ->
        var currentUrl by remember(startUrl) { mutableStateOf(startUrl) }
        val urlHistory = remember(startUrl) { mutableStateListOf<String>() }
        var entries by remember(startUrl) { mutableStateOf<List<MirrorEntry>>(emptyList()) }
        var loading by remember(startUrl) { mutableStateOf(false) }
        var errMsg by remember(startUrl) { mutableStateOf<String?>(null) }

        fun loadDir(url: String) {
            loading = true
            errMsg = null
            scope.launch {
                viewModel.browseMirrorDirectory(url)
                    .onSuccess { (resolved, list) ->
                        currentUrl = resolved
                        entries = list
                    }
                    .onFailure { err ->
                        errMsg = err.message ?: "Failed to fetch mirror index (make sure Termux Local API is online & updated)"
                    }
                loading = false
            }
        }

        LaunchedEffect(startUrl) { loadDir(startUrl) }

        AlertDialog(
            onDismissRequest = { browseMirrorUrl = null },
            title = { Text("Mirror Directory Browser") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (urlHistory.isNotEmpty()) {
                            IconButton(onClick = {
                                val prev = urlHistory.removeAt(urlHistory.lastIndex)
                                loadDir(prev)
                            }) {
                                Icon(Icons.Outlined.ArrowUpward, contentDescription = "Parent directory", tint = LuminousCyan)
                            }
                        }
                        Text(
                            currentUrl,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = LuminousCyan,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    when {
                        loading -> Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(color = LuminousCyan, modifier = Modifier.size(28.dp))
                        }
                        errMsg != null -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(errMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = StatusError)
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                                    }
                                },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open in Browser")
                            }
                        }
                        entries.isEmpty() -> Text("No downloadable files found in this directory.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        else -> Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            entries.forEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                    border = BorderStroke(1.dp, GlassBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (item.isDir) {
                                                urlHistory.add(currentUrl)
                                                loadDir(item.url)
                                            } else {
                                                val isIso = item.name.endsWith(".iso", ignoreCase = true)
                                                viewModel.downloadImageUrlToLocal(item.url, item.name, saveToDisks = !isIso)
                                                browseMirrorUrl = null
                                                onNavigate("automation")
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            if (item.isDir) Icons.Outlined.Folder else Icons.Outlined.CloudDownload,
                                            contentDescription = null,
                                            tint = if (item.isDir) LuminousCyan else StatusRunning,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            item.name,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                        }
                    },
                    modifier = Modifier.height(48.dp)
                ) { Text("Open in Browser") }
            },
            dismissButton = {
                TextButton(onClick = { browseMirrorUrl = null }, modifier = Modifier.height(48.dp)) { Text("Close") }
            }
        )
    }
}
