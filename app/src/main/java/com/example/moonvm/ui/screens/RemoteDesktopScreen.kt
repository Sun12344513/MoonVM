package com.example.moonvm.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.model.UiState
import com.example.moonvm.model.VncScaling
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.StatusPill
import com.example.moonvm.ui.components.copyToClipboard
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.moonvm.vnc.VncConnectionState
import com.example.moonvm.vnc.X11KeySyms
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun RemoteDesktopScreen(
    viewModel: MoonVmViewModel,
    prefillHost: String? = null,
    prefillPort: Int? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vncState by viewModel.vncState.collectAsStateWithLifecycle()
    val frameVersion by viewModel.vncFrameVersion.collectAsStateWithLifecycle()
    val vncClipboard by viewModel.vncClipboard.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val vmsState by viewModel.vmsState.collectAsStateWithLifecycle()

    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val vms = (vmsState as? UiState.Success)?.data ?: emptyList()

    var hostInput by remember(prefillHost) { mutableStateOf(prefillHost ?: hosts.firstOrNull()?.address ?: "127.0.0.1") }
    var portInput by remember(prefillPort) { mutableStateOf((prefillPort ?: vms.firstOrNull()?.vncPort?.toInt() ?: 5900).toString()) }
    var passwordInput by remember { mutableStateOf("") }

    var scaling by remember { mutableStateOf(VncScaling.FIT) }
    var rightClickMode by remember { mutableStateOf(false) }
    var ctrlSticky by remember { mutableStateOf(false) }
    var altSticky by remember { mutableStateOf(false) }
    var shiftSticky by remember { mutableStateOf(false) }
    var superSticky by remember { mutableStateOf(false) }

    var showKeyboardPanel by remember { mutableStateOf(false) }
    var showFunctionKeys by remember { mutableStateOf(false) }
    var showClipboardDialog by remember { mutableStateOf(false) }
    var typeBuffer by remember { mutableStateOf("") }
    var clipboardDraft by remember { mutableStateOf("") }

    var zoom by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    fun activeModifiers(): List<Int> = buildList {
        if (ctrlSticky) add(X11KeySyms.CTRL_L)
        if (altSticky) add(X11KeySyms.ALT_L)
        if (shiftSticky) add(X11KeySyms.SHIFT_L)
        if (superSticky) add(X11KeySyms.SUPER_L)
    }

    fun sendKeySymWithSticky(keySym: Int) {
        val mods = activeModifiers()
        if (mods.isNotEmpty()) {
            viewModel.rfbClient.sendKeyCombo(scope, mods, keySym)
            ctrlSticky = false; altSticky = false; shiftSticky = false; superSticky = false
        } else {
            viewModel.rfbClient.tapKey(scope, keySym)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Status & Connection Header
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = SlateSurface,
            border = BorderStroke(1.dp, GlassBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                when (val s = vncState) {
                    is VncConnectionState.Connected -> {
                        Column(modifier = Modifier.weight(1f)) {
                            StatusPill("${s.desktopName} (${s.width}x${s.height})", StatusRunning, StatusRunningContainer)
                        }
                        Row {
                            IconButton(onClick = {
                                viewModel.connectVnc(s.host, s.port, passwordInput.ifEmpty { null })
                            }) { Icon(Icons.Outlined.Refresh, "Reconnect", tint = LuminousCyan) }
                            IconButton(onClick = { viewModel.disconnectVnc() }) {
                                Icon(Icons.Outlined.Close, "Disconnect", tint = StatusError)
                            }
                        }
                    }
                    is VncConnectionState.Connecting -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = LuminousCyan, strokeWidth = 2.dp)
                            Text("Connecting to ${s.target}...", style = MaterialTheme.typography.bodySmall, color = LuminousCyan)
                        }
                    }
                    is VncConnectionState.Error -> {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusPill("ERROR", StatusError, StatusErrorContainer)
                                Spacer(Modifier.width(8.dp))
                                Text(s.message, style = MaterialTheme.typography.bodySmall, color = StatusError, maxLines = 2)
                            }
                            Text(
                                "Make sure the VM status is RUNNING in the VMs tab before connecting to VNC.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                    VncConnectionState.Disconnected -> {
                        StatusPill("DISCONNECTED", StatusWarning, StatusWarningContainer)
                    }
                }
            }
        }

        // Main Display Viewport OR Connect Panel
        if (vncState is VncConnectionState.Connected) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black, RoundedCornerShape(14.dp))
            ) {
                val bmp = viewModel.rfbClient.framebuffer
                val conn = vncState as VncConnectionState.Connected
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(conn.width, conn.height, scaling, zoom, panOffset) {
                            detectTransformGestures { _, pan, zoomChange, _ ->
                                zoom = (zoom * zoomChange).coerceIn(0.6f, 4f)
                                panOffset += pan
                            }
                        }
                        .pointerInput(conn.width, conn.height, rightClickMode, scaling, zoom, panOffset) {
                            fun mapTapToGuestCoords(tapOffset: Offset): Pair<Int, Int> {
                                val cW = size.width.toFloat()
                                val cH = size.height.toFloat()
                                val (drawW, drawH) = when (scaling) {
                                    VncScaling.STRETCH -> cW * zoom to cH * zoom
                                    VncScaling.ORIGINAL -> conn.width * zoom to conn.height * zoom
                                    VncScaling.FIT -> {
                                        val ratio = minOf(cW / conn.width, cH / conn.height) * zoom
                                        conn.width * ratio to conn.height * ratio
                                    }
                                }
                                val safeW = drawW.coerceAtLeast(1f)
                                val safeH = drawH.coerceAtLeast(1f)
                                val left = (cW - safeW) / 2f + panOffset.x
                                val top = (cH - safeH) / 2f + panOffset.y
                                val gx = (((tapOffset.x - left) / safeW) * conn.width).toInt().coerceIn(0, conn.width - 1)
                                val gy = (((tapOffset.y - top) / safeH) * conn.height).toInt().coerceIn(0, conn.height - 1)
                                return gx to gy
                            }
                            detectTapGestures(
                                onTap = { tapOffset ->
                                    val (gx, gy) = mapTapToGuestCoords(tapOffset)
                                    val btnMask = if (rightClickMode) 4 else 1
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, btnMask)
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, 0)
                                    if (rightClickMode) rightClickMode = false
                                },
                                onLongPress = { tapOffset ->
                                    val (gx, gy) = mapTapToGuestCoords(tapOffset)
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, 4)
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, 0)
                                }
                            )
                        }
                ) {
                    // Observe frameVersion to redraw on every RFB FramebufferUpdate
                    @Suppress("UNUSED_EXPRESSION")
                    frameVersion
                    if (bmp != null && !bmp.isRecycled) {
                        val cW = size.width
                        val cH = size.height
                        val (drawW, drawH) = when (scaling) {
                            VncScaling.STRETCH -> cW * zoom to cH * zoom
                            VncScaling.ORIGINAL -> bmp.width * zoom to bmp.height * zoom
                            VncScaling.FIT -> {
                                val ratio = minOf(cW / bmp.width, cH / bmp.height) * zoom
                                bmp.width * ratio to bmp.height * ratio
                            }
                        }
                        val left = ((cW - drawW) / 2f + panOffset.x).toInt()
                        val top = ((cH - drawH) / 2f + panOffset.y).toInt()
                        synchronized(bmp) {
                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstOffset = IntOffset(left, top),
                                dstSize = IntSize(drawW.toInt().coerceAtLeast(1), drawH.toInt().coerceAtLeast(1))
                            )
                        }
                    }
                }
            }
        } else {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.DesktopWindows, null, tint = LuminousCyan)
                    Column {
                        Text("Native RFB/VNC Remote Desktop", style = MaterialTheme.typography.titleMedium)
                        Text("Connects directly over TCP to your QEMU -vnc port (no screenshots, no WebView).", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (vms.isNotEmpty()) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        vms.forEach { vm ->
                            val hostAddr = hosts.firstOrNull { it.id == vm.hostId }?.address ?: "127.0.0.1"
                            FilterChip(
                                selected = hostInput == hostAddr && portInput == vm.vncPort.toString(),
                                onClick = { hostInput = hostAddr; portInput = vm.vncPort.toString() },
                                label = { Text("${vm.name} (:${vm.vncPort})") }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = hostInput, onValueChange = { hostInput = it }, label = { Text("VNC Host") }, singleLine = true, modifier = Modifier.weight(2f))
                    OutlinedTextField(value = portInput, onValueChange = { portInput = it.filter(Char::isDigit) }, label = { Text("Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = { passwordInput = it },
                    label = { Text("VNC Password (optional if None auth)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        viewModel.connectVnc(hostInput.trim(), portInput.toIntOrNull() ?: 5900, passwordInput.ifEmpty { null })
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("vnc_connect_button")
                ) {
                    Text("Connect to Live Desktop")
                }
            }
            Spacer(Modifier.weight(1f))
        }

        // Collapsible Direct Text Input / Android Keyboard Bar
        if (showKeyboardPanel) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SlateSurfaceElevated,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Row(
                    modifier = Modifier.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = typeBuffer,
                        onValueChange = { typeBuffer = it },
                        placeholder = { Text("Type text to send to guest...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        typeBuffer.forEach { ch -> sendKeySymWithSticky(X11KeySyms.fromChar(ch)) }
                        typeBuffer = ""
                    }) { Icon(Icons.Outlined.Send, "Send text", tint = LuminousCyan) }
                }
            }
        }

        // Optional F1-F12 & Arrows Panel
        if (showFunctionKeys) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SlateSurfaceElevated,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..12).forEach { n ->
                            OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.fKey(n)) }, modifier = Modifier.height(48.dp)) {
                                Text("F$n")
                            }
                        }
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.LEFT) }, modifier = Modifier.height(48.dp)) { Text("←") }
                        OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.UP) }, modifier = Modifier.height(48.dp)) { Text("↑") }
                        OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.DOWN) }, modifier = Modifier.height(48.dp)) { Text("↓") }
                        OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.RIGHT) }, modifier = Modifier.height(48.dp)) { Text("→") }
                        OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.HOME) }, modifier = Modifier.height(48.dp)) { Text("Home") }
                        OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.END) }, modifier = Modifier.height(48.dp)) { Text("End") }
                        OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.PAGE_UP) }, modifier = Modifier.height(48.dp)) { Text("PgUp") }
                        OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.PAGE_DOWN) }, modifier = Modifier.height(48.dp)) { Text("PgDn") }
                        OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.DELETE) }, modifier = Modifier.height(48.dp)) { Text("Del") }
                    }
                }
            }
        }

        // Floating Android Remote Desktop Toolbar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = SlateSurface,
            border = BorderStroke(1.dp, GlassBorder)
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(selected = showKeyboardPanel, onClick = { showKeyboardPanel = !showKeyboardPanel }, label = { Text("Keys") }, leadingIcon = { Icon(Icons.Outlined.Keyboard, null, Modifier.size(16.dp)) })
                FilterChip(selected = rightClickMode, onClick = { rightClickMode = !rightClickMode }, label = { Text("R-Click") }, leadingIcon = { Icon(Icons.Outlined.Mouse, null, Modifier.size(16.dp)) })
                FilterChip(selected = ctrlSticky, onClick = { ctrlSticky = !ctrlSticky }, label = { Text("Ctrl") })
                FilterChip(selected = altSticky, onClick = { altSticky = !altSticky }, label = { Text("Alt") })
                FilterChip(selected = shiftSticky, onClick = { shiftSticky = !shiftSticky }, label = { Text("Shift") })
                FilterChip(selected = superSticky, onClick = { superSticky = !superSticky }, label = { Text("Super") })
                OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.TAB) }, modifier = Modifier.height(48.dp)) { Text("Tab") }
                OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.ESCAPE) }, modifier = Modifier.height(48.dp)) { Text("Esc") }
                OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.RETURN) }, modifier = Modifier.height(48.dp)) { Text("Enter") }
                OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.BACKSPACE) }, modifier = Modifier.height(48.dp)) { Text("Bksp") }
                FilterChip(selected = showFunctionKeys, onClick = { showFunctionKeys = !showFunctionKeys }, label = { Text("F1-12/Arr") })
                OutlinedButton(
                    onClick = {
                        viewModel.rfbClient.sendKeyCombo(scope, listOf(X11KeySyms.CTRL_L, X11KeySyms.ALT_L), X11KeySyms.DELETE)
                    },
                    modifier = Modifier.height(48.dp)
                ) { Text("Ctrl+Alt+Del", color = StatusWarning) }
                IconButton(onClick = { showClipboardDialog = true }) {
                    Icon(Icons.Outlined.ContentPaste, contentDescription = "Clipboard sync", tint = LuminousCyan)
                }
                IconButton(onClick = {
                    scaling = when (scaling) {
                        VncScaling.FIT -> VncScaling.ORIGINAL
                        VncScaling.ORIGINAL -> VncScaling.STRETCH
                        VncScaling.STRETCH -> VncScaling.FIT
                    }
                    zoom = 1f; panOffset = Offset.Zero
                }) {
                    Icon(Icons.Outlined.AspectRatio, contentDescription = "Cycle scaling (${scaling.label})", tint = LuminousCyan)
                }
                IconButton(onClick = { zoom = 1f; panOffset = Offset.Zero }) {
                    Icon(Icons.Outlined.Fullscreen, contentDescription = "Reset zoom", tint = TextSecondary)
                }
            }
        }
    }

    if (showClipboardDialog) {
        AlertDialog(
            onDismissRequest = { showClipboardDialog = false },
            title = { Text("VNC Clipboard Sync") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!vncClipboard.isNullOrEmpty()) {
                        Text("Guest Clipboard: $vncClipboard", style = MaterialTheme.typography.bodySmall, color = LuminousCyan)
                        TextButton(onClick = {
                            copyToClipboard(context, "Guest Clipboard", vncClipboard.orEmpty())
                            viewModel.notify("Copied guest clipboard")
                        }) { Text("Copy to Android") }
                    }
                    OutlinedTextField(
                        value = clipboardDraft,
                        onValueChange = { clipboardDraft = it },
                        label = { Text("Send text to guest clipboard") },
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.rfbClient.sendClipboard(scope, clipboardDraft)
                    viewModel.notify("Sent to guest clipboard")
                    showClipboardDialog = false
                }) { Text("Send") }
            },
            dismissButton = { TextButton(onClick = { showClipboardDialog = false }) { Text("Close") } }
        )
    }
}
