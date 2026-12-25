package com.example.moonvm.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.moonvm.auth.LocalAccount
import com.example.moonvm.localvm.InAppConsoleEngine
import com.example.moonvm.localvm.InAppImageFile
import com.example.moonvm.localvm.InAppVm
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import java.io.File

@Composable
fun CreateInAppVmDialog(
    storedImages: List<InAppImageFile> = emptyList(),
    onDismiss: () -> Unit,
    onCreate: (name: String, osPreset: String, arch: String, cpuCores: Int, ramMb: Int, diskGb: Int, audio: Boolean, attachedImagePath: String?) -> Unit
) {
    var name by remember { mutableStateOf("Debian-Local") }
    var osPreset by remember { mutableStateOf("Debian 12 (In-App)") }
    var arch by remember { mutableStateOf("aarch64") }
    var cpu by remember { mutableStateOf("2") }
    var ram by remember { mutableStateOf("1024") }
    var disk by remember { mutableStateOf("8") }
    var audio by remember { mutableStateOf(true) }
    var selectedImagePath by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Local Workspace (Storage Profile)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Note: Native libqemu*.so binaries are not bundled in this APK, so this creates an app-private storage workspace (filesDir) only — NOT a booted OS kernel. Use Termux or an External Linux host to boot real QEMU VMs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("VM Name") }, singleLine = true)
                Text("OS Preset", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Debian 12 (In-App)", "Ubuntu 24.04 (In-App)", "Alpine 3.21 (In-App)", "Windows 10 Workspace").forEach { p ->
                        FilterChip(selected = osPreset == p, onClick = { osPreset = p }, label = { Text(p) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = cpu, onValueChange = { cpu = it.filter(Char::isDigit) }, label = { Text("vCPU") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = ram, onValueChange = { ram = it.filter(Char::isDigit) }, label = { Text("RAM MB") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = disk, onValueChange = { disk = it.filter(Char::isDigit) }, label = { Text("Quota GB") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = arch, onValueChange = { arch = it }, label = { Text("Architecture") }, singleLine = true)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable VM Audio", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = audio, onCheckedChange = { audio = it })
                }
                if (storedImages.isNotEmpty()) {
                    Text("Attach App-Stored ISO / IMG (optional)", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedImagePath == null,
                            onClick = { selectedImagePath = null },
                            label = { Text("None") }
                        )
                        storedImages.forEach { img ->
                            FilterChip(
                                selected = selectedImagePath == img.path,
                                onClick = { selectedImagePath = img.path },
                                label = { Text(img.name.take(22)) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                modifier = Modifier.height(48.dp).testTag("create_inapp_vm_confirm"),
                onClick = {
                    onCreate(
                        name.trim(),
                        osPreset,
                        arch.trim().ifBlank { "aarch64" },
                        (cpu.toIntOrNull() ?: 2).coerceIn(1, 16),
                        (ram.toIntOrNull() ?: 1024).coerceIn(128, 16384),
                        (disk.toIntOrNull() ?: 8).coerceIn(1, 256),
                        audio,
                        selectedImagePath
                    )
                    onDismiss()
                }
            ) { Text("Create Workspace") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
fun InAppVmConsoleDialog(
    vm: InAppVm,
    rootDir: File,
    accounts: List<LocalAccount>,
    onDismiss: () -> Unit
) {
    val engine = remember(vm.id) { InAppConsoleEngine(vm, rootDir) { accounts } }
    var currentUser by remember(vm.id) { mutableStateOf(vm.defaultUser) }
    var cwd by remember(vm.id) {
        mutableStateOf(File(rootDir, "home/${vm.defaultUser}").apply { mkdirs() })
    }
    var commandInput by remember { mutableStateOf("") }
    val lines = remember(vm.id) {
        mutableStateListOf(
            "[Workspace Storage Only — NOT a real QEMU/kernel boot]",
            "Profile: ${vm.name} (${vm.osPreset}, ${vm.architecture})",
            "Real OS execution requires native libqemu*.so (not bundled) or optional Termux / Linux SSH host.",
            "Type 'help' for local file/user commands."
        )
    }
    val scroll = rememberScrollState()
    LaunchedEffect(lines.size) { scroll.animateScrollTo(scroll.maxValue) }

    fun runCmd(raw: String) {
        val p = engine.prompt(cwd, currentUser)
        lines.add("$p$raw")
        val res = engine.execute(raw, cwd, currentUser)
        if (res.clearScreen) {
            lines.clear()
        } else if (res.output.isNotEmpty()) {
            lines.add(res.output)
        }
        cwd = res.nextCwd
        currentUser = res.nextUser
        commandInput = ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Terminal, null, tint = LuminousCyan)
                    Text("${vm.name} Console", style = MaterialTheme.typography.titleMedium)
                }
                IconButton(onClick = { lines.clear() }) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear console", tint = TextSecondary)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Local filesDir Workspace (No Kernel/QEMU) • Active Profile: $currentUser",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = TerminalBackground,
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 300.dp)
                ) {
                    Column(
                        modifier = Modifier.verticalScroll(scroll).padding(10.dp)
                    ) {
                        Text(
                            lines.joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color(0xFFD5E3F0)
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ls -la", "pwd", "uname -a", "users", "su root", "free", "df", "help").forEach { quick ->
                        OutlinedButton(
                            onClick = { runCmd(quick) },
                            modifier = Modifier.height(48.dp)
                        ) { Text(quick, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = { commandInput = it },
                        label = { Text(engine.prompt(cwd, currentUser)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { runCmd(commandInput) }),
                        modifier = Modifier.weight(1f).testTag("inapp_console_input")
                    )
                    Button(
                        onClick = { runCmd(commandInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Icon(Icons.Outlined.Close, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Close")
            }
        }
    )
}
