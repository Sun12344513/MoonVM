package com.example.moonvm.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardAlt
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.model.UiState
import com.example.moonvm.model.VncScaling
import com.example.moonvm.ui.components.GlassCard
import com.example.moonvm.ui.components.StatusPill
import com.example.moonvm.ui.components.VirtualPcKeyboard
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

private const val LOCAL_KB_SENTINEL = " "

private enum class VncAspectPreset(val label: String, val ratio: Float? = null) {
    FIT("Fit"),
    ORIGINAL("Original"),
    STRETCH("Stretch"),
    R_1_1("1:1", 1f / 1f),
    R_2_1("2:1", 2f / 1f),
    R_16_9("16:9", 16f / 9f),
    R_16_10("16:10", 16f / 10f),
    R_4_3("4:3", 4f / 3f),
    CUSTOM("Custom")
}

private fun computeVncDrawSize(
    cW: Float,
    cH: Float,
    guestW: Int,
    guestH: Int,
    preset: VncAspectPreset,
    customW: Float,
    customH: Float,
    zoom: Float
): Pair<Float, Float> {
    val gW = guestW.coerceAtLeast(1).toFloat()
    val gH = guestH.coerceAtLeast(1).toFloat()
    return when (preset) {
        VncAspectPreset.STRETCH -> (cW * zoom) to (cH * zoom)
        VncAspectPreset.ORIGINAL -> (gW * zoom) to (gH * zoom)
        VncAspectPreset.FIT -> {
            val scale = minOf(cW / gW, cH / gH) * zoom
            (gW * scale) to (gH * scale)
        }
        VncAspectPreset.CUSTOM -> {
            val ratio = (customW.coerceAtLeast(0.1f) / customH.coerceAtLeast(0.1f)).coerceIn(0.2f, 6f)
            val baseW = minOf(cW, cH * ratio)
            val baseH = baseW / ratio
            (baseW * zoom) to (baseH * zoom)
        }
        else -> {
            val ratio = preset.ratio ?: (gW / gH)
            val baseW = minOf(cW, cH * ratio)
            val baseH = baseW / ratio
            (baseW * zoom) to (baseH * zoom)
        }
    }
}

@Composable
fun RemoteDesktopScreen(
    viewModel: MoonVmViewModel,
    prefillHost: String? = null,
    prefillPort: Int? = null,
    isFullscreen: Boolean = false,
    onFullscreenChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val localKbFocusRequester = remember { FocusRequester() }

    val vncState by viewModel.vncState.collectAsStateWithLifecycle()
    val frameVersion by viewModel.vncFrameVersion.collectAsStateWithLifecycle()
    val vncClipboard by viewModel.vncClipboard.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val vmsState by viewModel.vmsState.collectAsStateWithLifecycle()
    val audioState by viewModel.audioState.collectAsStateWithLifecycle()
    var showAudioDialog by remember { mutableStateOf(false) }

    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    val vms = (vmsState as? UiState.Success)?.data ?: emptyList()

    var hostInput by remember(prefillHost) { mutableStateOf(prefillHost ?: hosts.firstOrNull()?.address ?: "127.0.0.1") }
    var portInput by remember(prefillPort) { mutableStateOf((prefillPort ?: vms.firstOrNull()?.vncPort?.toInt() ?: 5900).toString()) }
    var passwordInput by remember { mutableStateOf("") }

    var aspectPreset by remember { mutableStateOf(VncAspectPreset.FIT) }
    var customRatioWText by remember { mutableStateOf("16") }
    var customRatioHText by remember { mutableStateOf("9") }
    var lockView by remember { mutableStateOf(true) }
    var showSizeDialog by remember { mutableStateOf(false) }

    var rightClickMode by remember { mutableStateOf(false) }
    var ctrlSticky by remember { mutableStateOf(false) }
    var altSticky by remember { mutableStateOf(false) }
    var shiftSticky by remember { mutableStateOf(false) }
    var superSticky by remember { mutableStateOf(false) }

    var localKbActive by remember { mutableStateOf(false) }
    var showPcKeyboard by remember { mutableStateOf(false) }
    var showFullscreenBar by remember { mutableStateOf(true) }
    var showFullscreenToolbar by remember { mutableStateOf(false) }
    var showClipboardDialog by remember { mutableStateOf(false) }
    var clipboardDraft by remember { mutableStateOf("") }
    var localInputValue by remember { mutableStateOf(TextFieldValue(LOCAL_KB_SENTINEL, TextRange(LOCAL_KB_SENTINEL.length))) }

    var zoom by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    val customRatioW = (customRatioWText.toFloatOrNull() ?: 16f).coerceIn(1f, 4096f)
    val customRatioH = (customRatioHText.toFloatOrNull() ?: 9f).coerceIn(1f, 4096f)
    val sizeBadgeLabel = if (aspectPreset == VncAspectPreset.CUSTOM) {
        "${customRatioWText.ifBlank { "16" }}:${customRatioHText.ifBlank { "9" }}"
    } else {
        aspectPreset.label
    }

    val isConnected = vncState is VncConnectionState.Connected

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

    fun sendCharToGuest(ch: Char) {
        when (ch) {
            '\n', '\r' -> sendKeySymWithSticky(X11KeySyms.RETURN)
            '\t' -> sendKeySymWithSticky(X11KeySyms.TAB)
            '\b' -> sendKeySymWithSticky(X11KeySyms.BACKSPACE)
            else -> sendKeySymWithSticky(X11KeySyms.fromChar(ch))
        }
    }

    fun resetView() {
        aspectPreset = VncAspectPreset.FIT
        zoom = 1f
        panOffset = Offset.Zero
        lockView = true
    }

    fun setLocalKb(enabled: Boolean) {
        if (enabled) {
            showPcKeyboard = false
            localInputValue = TextFieldValue(LOCAL_KB_SENTINEL, TextRange(LOCAL_KB_SENTINEL.length))
            localKbActive = true
        } else {
            localKbActive = false
            keyboardController?.hide()
            focusManager.clearFocus()
        }
    }

    fun setPcKb(enabled: Boolean) {
        if (enabled) {
            if (localKbActive) setLocalKb(false)
            showPcKeyboard = true
        } else {
            showPcKeyboard = false
        }
    }

    LaunchedEffect(localKbActive) {
        if (localKbActive) {
            runCatching { localKbFocusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    LaunchedEffect(isConnected) {
        if (!isConnected) {
            showPcKeyboard = false
            if (localKbActive) setLocalKb(false)
            if (isFullscreen) onFullscreenChange(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            keyboardController?.hide()
        }
    }

    BackHandler(enabled = showPcKeyboard || localKbActive || isFullscreen) {
        when {
            showPcKeyboard -> setPcKb(false)
            localKbActive -> setLocalKb(false)
            isFullscreen -> onFullscreenChange(false)
        }
    }

    val zoomLabel = remember(zoom) {
        val rounded = (zoom * 100).toInt() / 100f
        if (rounded == rounded.toInt().toFloat()) "${rounded.toInt()}x" else "${(zoom * 10).toInt() / 10f}x"
    }

    val rootModifier = Modifier
        .fillMaxSize()
        .background(if (isFullscreen && isConnected) Color.Black else ObsidianCanvas)
        .then(if (localKbActive && isConnected) Modifier.imePadding() else Modifier)
        .padding(if (isFullscreen && isConnected) 0.dp else 6.dp)

    Column(
        modifier = rootModifier,
        verticalArrangement = Arrangement.spacedBy(if (isFullscreen && isConnected) 0.dp else 6.dp)
    ) {
        // Hidden focusable input that streams native Android soft keyboard keys immediately to VNC
        if (isConnected) {
            BasicTextField(
                value = localInputValue,
                onValueChange = { incoming ->
                    val t = incoming.text
                    if (t.isEmpty()) {
                        sendKeySymWithSticky(X11KeySyms.BACKSPACE)
                    } else if (t.startsWith(LOCAL_KB_SENTINEL)) {
                        t.removePrefix(LOCAL_KB_SENTINEL).forEach { sendCharToGuest(it) }
                    } else {
                        if (t.length < LOCAL_KB_SENTINEL.length) {
                            sendKeySymWithSticky(X11KeySyms.BACKSPACE)
                        }
                        t.forEach { sendCharToGuest(it) }
                    }
                    localInputValue = TextFieldValue(LOCAL_KB_SENTINEL, TextRange(LOCAL_KB_SENTINEL.length))
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(
                    onSend = { sendKeySymWithSticky(X11KeySyms.RETURN) },
                    onDone = { sendKeySymWithSticky(X11KeySyms.RETURN) },
                    onGo = { sendKeySymWithSticky(X11KeySyms.RETURN) }
                ),
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0.01f)
                    .focusRequester(localKbFocusRequester)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val sym = when (ev.key) {
                            Key.DirectionUp -> X11KeySyms.UP
                            Key.DirectionDown -> X11KeySyms.DOWN
                            Key.DirectionLeft -> X11KeySyms.LEFT
                            Key.DirectionRight -> X11KeySyms.RIGHT
                            Key.Enter, Key.NumPadEnter -> X11KeySyms.RETURN
                            Key.Backspace -> X11KeySyms.BACKSPACE
                            Key.Delete -> X11KeySyms.DELETE
                            Key.Escape -> X11KeySyms.ESCAPE
                            Key.Tab -> X11KeySyms.TAB
                            Key.MoveHome -> X11KeySyms.HOME
                            Key.MoveEnd -> X11KeySyms.END
                            Key.PageUp -> X11KeySyms.PAGE_UP
                            Key.PageDown -> X11KeySyms.PAGE_DOWN
                            else -> return@onPreviewKeyEvent false
                        }
                        sendKeySymWithSticky(sym)
                        true
                    }
                    .testTag("vnc_local_kb_hidden_input")
            )
        }

        // Compact Status & Connection Header (hidden during fullscreen so display gets maximum space)
        if (!isFullscreen || !isConnected) {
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
                    when (val s = vncState) {
                        is VncConnectionState.Connected -> {
                            Box(modifier = Modifier.weight(1f)) {
                                StatusPill("${s.desktopName} (${s.width}x${s.height})", StatusRunning, StatusRunningContainer)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OverlayMiniPill(
                                    label = "$sizeBadgeLabel $zoomLabel",
                                    active = aspectPreset != VncAspectPreset.FIT || zoom != 1f,
                                    onClick = { showSizeDialog = true },
                                    modifier = Modifier.testTag("vnc_size_pill")
                                )
                                Spacer(Modifier.width(2.dp))
                                IconButton(
                                    onClick = { lockView = !lockView },
                                    modifier = Modifier.testTag("vnc_lock_toggle")
                                ) {
                                    Icon(
                                        if (lockView) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                        if (lockView) "Screen locked (tap to unlock pan/zoom)" else "Screen unlocked (tap to lock)",
                                        tint = if (lockView) LuminousCyan else StatusWarning
                                    )
                                }
                                IconButton(
                                    onClick = { showAudioDialog = true },
                                    modifier = Modifier.testTag("vnc_audio_button")
                                ) {
                                    Icon(
                                        if (audioState.connected && !audioState.muted) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff,
                                        "VM Audio",
                                        tint = if (audioState.connected && !audioState.muted) StatusRunning else TextSecondary
                                    )
                                }
                                IconButton(
                                    onClick = { onFullscreenChange(true) },
                                    modifier = Modifier.testTag("vnc_fullscreen_enter")
                                ) {
                                    Icon(Icons.Outlined.Fullscreen, "Enter fullscreen", tint = LuminousCyan)
                                }
                                IconButton(onClick = {
                                    viewModel.connectVnc(s.host, s.port, passwordInput.ifEmpty { null })
                                }) { Icon(Icons.Outlined.Refresh, "Reconnect", tint = LuminousCyan) }
                                IconButton(onClick = { viewModel.disconnectVnc() }) {
                                    Icon(Icons.Outlined.Close, "Disconnect", tint = StatusError)
                                }
                            }
                        }
                        is VncConnectionState.Connecting -> {
                            Row(
                                modifier = Modifier.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = LuminousCyan, strokeWidth = 2.dp)
                                Text("Connecting to ${s.target}...", style = MaterialTheme.typography.bodySmall, color = LuminousCyan)
                            }
                        }
                        is VncConnectionState.Error -> {
                            Column(modifier = Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                            Box(modifier = Modifier.padding(vertical = 4.dp)) {
                                StatusPill("DISCONNECTED", StatusWarning, StatusWarningContainer)
                            }
                        }
                    }
                }
            }
        }

        // Main Display Viewport OR Connect Panel
        if (vncState is VncConnectionState.Connected) {
            val conn = vncState as VncConnectionState.Connected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black, if (isFullscreen) RoundedCornerShape(0.dp) else RoundedCornerShape(10.dp))
            ) {
                val bmp = viewModel.rfbClient.framebuffer
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("vnc_framebuffer_canvas")
                        .then(
                            if (!lockView) {
                                Modifier.pointerInput(conn.width, conn.height, aspectPreset, customRatioW, customRatioH, zoom, panOffset) {
                                    detectTransformGestures { _, pan, zoomChange, _ ->
                                        val nextZoom = (zoom * zoomChange).coerceIn(0.5f, 4f)
                                        zoom = nextZoom
                                        panOffset += pan
                                    }
                                }
                            } else {
                                Modifier
                            }
                        )
                        .pointerInput(conn.width, conn.height, rightClickMode, aspectPreset, customRatioW, customRatioH, zoom, panOffset) {
                            fun mapTapToGuestCoords(tapOffset: Offset): Pair<Int, Int> {
                                val cW = size.width.toFloat()
                                val cH = size.height.toFloat()
                                val (drawW, drawH) = computeVncDrawSize(
                                    cW, cH, conn.width, conn.height, aspectPreset, customRatioW, customRatioH, zoom
                                )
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
                                onDoubleTap = { tapOffset ->
                                    // Send real double-click to guest OS instead of zooming in
                                    val (gx, gy) = mapTapToGuestCoords(tapOffset)
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, 1)
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, 0)
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, 1)
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, 0)
                                },
                                onLongPress = { tapOffset ->
                                    val (gx, gy) = mapTapToGuestCoords(tapOffset)
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, 4)
                                    viewModel.rfbClient.sendPointerEvent(scope, gx, gy, 0)
                                }
                            )
                        }
                ) {
                    @Suppress("UNUSED_EXPRESSION")
                    frameVersion
                    if (bmp != null && !bmp.isRecycled) {
                        val cW = size.width
                        val cH = size.height
                        val (drawW, drawH) = computeVncDrawSize(
                            cW, cH, bmp.width, bmp.height, aspectPreset, customRatioW, customRatioH, zoom
                        )
                        val left = ((cW - drawW) / 2f + panOffset.x).toInt()
                        val top = ((cH - drawH) / 2f + panOffset.y).toInt()
                        synchronized(bmp) {
                            if (!bmp.isRecycled) {
                                drawImage(
                                    image = bmp.asImageBitmap(),
                                    dstOffset = IntOffset(left, top),
                                    dstSize = IntSize(drawW.toInt().coerceAtLeast(1), drawH.toInt().coerceAtLeast(1))
                                )
                            }
                        }
                    }
                }

                // Translucent floating overlay controls when in Immersive Fullscreen mode
                if (isFullscreen) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    ) {
                        if (showFullscreenBar) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SlateSurface.copy(alpha = 0.78f),
                                border = BorderStroke(1.dp, GlassBorder.copy(alpha = 0.7f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    OverlayMiniPill(
                                        label = "Size: $sizeBadgeLabel",
                                        active = aspectPreset != VncAspectPreset.FIT || zoom != 1f,
                                        onClick = { showSizeDialog = true },
                                        modifier = Modifier.testTag("vnc_fs_size")
                                    )
                                    OverlayMiniPill(
                                        label = if (lockView) "Locked" else "Free",
                                        active = lockView,
                                        onClick = { lockView = !lockView },
                                        modifier = Modifier.testTag("vnc_fs_lock")
                                    )
                                    OverlayMiniPill(
                                        label = "Local KB",
                                        active = localKbActive,
                                        onClick = { setLocalKb(!localKbActive) },
                                        modifier = Modifier.testTag("vnc_fs_local_kb")
                                    )
                                    OverlayMiniPill(
                                        label = "PC KB",
                                        active = showPcKeyboard,
                                        onClick = { setPcKb(!showPcKeyboard) },
                                        modifier = Modifier.testTag("vnc_fs_pc_kb")
                                    )
                                    OverlayMiniPill(
                                        label = if (audioState.connected && !audioState.muted) "Audio ON" else "Audio",
                                        active = audioState.connected && !audioState.muted,
                                        onClick = { showAudioDialog = true },
                                        modifier = Modifier.testTag("vnc_fs_audio")
                                    )
                                    OverlayMiniPill(
                                        label = if (showFullscreenToolbar) "Hide Bar" else "Bar",
                                        active = showFullscreenToolbar,
                                        onClick = { showFullscreenToolbar = !showFullscreenToolbar }
                                    )
                                    OverlayMiniPill(
                                        label = "Exit",
                                        active = false,
                                        onClick = { onFullscreenChange(false) },
                                        modifier = Modifier.testTag("vnc_fullscreen_exit")
                                    )
                                    IconButton(
                                        onClick = { viewModel.rfbClient.requestFullRefresh() },
                                        modifier = Modifier.testTag("vnc_fs_refresh")
                                    ) {
                                        Icon(
                                            Icons.Outlined.Refresh,
                                            contentDescription = "Refresh remote frame",
                                            tint = LuminousCyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(onClick = { showFullscreenBar = false }) {
                                        Icon(
                                            Icons.Outlined.ExpandLess,
                                            contentDescription = "Hide overlay controls",
                                            tint = TextSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            Surface(
                                onClick = { showFullscreenBar = true },
                                shape = RoundedCornerShape(10.dp),
                                color = SlateSurface.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, GlassBorder.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("vnc_fs_expand_controls")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Outlined.Tune, contentDescription = "Show controls", tint = LuminousCyan, modifier = Modifier.size(16.dp))
                                    Text("Menu", style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                                }
                            }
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

        // Full Virtual PC Keyboard docked cleanly under the viewport so guest text stays visible
        if (showPcKeyboard && isConnected) {
            VirtualPcKeyboard(
                onKeyEvent = { keySym, down -> viewModel.rfbClient.sendKey(scope, keySym, down) },
                onClose = { setPcKb(false) }
            )
        }

        // Quick Remote Desktop Toolbar (hidden while PC KB is open or in pure fullscreen unless toggled on)
        val showToolbar = !showPcKeyboard && (!isFullscreen || !isConnected || showFullscreenToolbar)
        if (showToolbar) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SlateSurface,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = localKbActive,
                        onClick = { setLocalKb(!localKbActive) },
                        label = { Text("Local KB") },
                        leadingIcon = { Icon(Icons.Outlined.Keyboard, null, Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("vnc_local_kb_button")
                    )
                    FilterChip(
                        selected = showPcKeyboard,
                        onClick = { setPcKb(!showPcKeyboard) },
                        label = { Text("PC KB") },
                        leadingIcon = { Icon(Icons.Outlined.KeyboardAlt, null, Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("vnc_pc_kb_button")
                    )
                    if (isConnected) {
                        FilterChip(
                            selected = isFullscreen,
                            onClick = { onFullscreenChange(!isFullscreen) },
                            label = { Text(if (isFullscreen) "Exit Full" else "Fullscreen") },
                            leadingIcon = {
                                Icon(
                                    if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                                    null,
                                    Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier.testTag("vnc_toolbar_fullscreen")
                        )
                    }
                    FilterChip(
                        selected = rightClickMode,
                        onClick = { rightClickMode = !rightClickMode },
                        label = { Text("R-Click") },
                        leadingIcon = { Icon(Icons.Outlined.Mouse, null, Modifier.size(16.dp)) }
                    )
                    FilterChip(selected = ctrlSticky, onClick = { ctrlSticky = !ctrlSticky }, label = { Text("Ctrl") })
                    FilterChip(selected = altSticky, onClick = { altSticky = !altSticky }, label = { Text("Alt") })
                    FilterChip(selected = shiftSticky, onClick = { shiftSticky = !shiftSticky }, label = { Text("Shift") })
                    FilterChip(selected = superSticky, onClick = { superSticky = !superSticky }, label = { Text("Win") })
                    OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.TAB) }, modifier = Modifier.height(48.dp)) { Text("Tab") }
                    OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.ESCAPE) }, modifier = Modifier.height(48.dp)) { Text("Esc") }
                    OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.RETURN) }, modifier = Modifier.height(48.dp)) { Text("Enter") }
                    OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.BACKSPACE) }, modifier = Modifier.height(48.dp)) { Text("Bksp") }
                    OutlinedButton(
                        onClick = {
                            viewModel.rfbClient.sendKeyCombo(scope, listOf(X11KeySyms.CTRL_L, X11KeySyms.SHIFT_L), X11KeySyms.ESCAPE)
                        },
                        modifier = Modifier.height(48.dp)
                    ) { Text("Ctrl+Shift+Esc", color = LuminousCyan) }
                    OutlinedButton(
                        onClick = {
                            viewModel.rfbClient.sendKeyCombo(scope, listOf(X11KeySyms.CTRL_L, X11KeySyms.ALT_L), 't'.code)
                        },
                        modifier = Modifier.height(48.dp)
                    ) { Text("Ctrl+Alt+T") }
                    OutlinedButton(onClick = { sendKeySymWithSticky(X11KeySyms.fKey(4)) }, modifier = Modifier.height(48.dp)) { Text("F4") }
                    OutlinedButton(
                        onClick = {
                            viewModel.rfbClient.sendKeyCombo(scope, listOf(X11KeySyms.ALT_L), X11KeySyms.fKey(4))
                        },
                        modifier = Modifier.height(48.dp)
                    ) { Text("Alt+F4") }
                    OutlinedButton(
                        onClick = {
                            viewModel.rfbClient.sendKeyCombo(scope, listOf(X11KeySyms.ALT_L), X11KeySyms.TAB)
                        },
                        modifier = Modifier.height(48.dp)
                    ) { Text("Alt+Tab") }
                    OutlinedButton(
                        onClick = {
                            viewModel.rfbClient.sendKeyCombo(scope, listOf(X11KeySyms.CTRL_L, X11KeySyms.ALT_L), X11KeySyms.DELETE)
                        },
                        modifier = Modifier.height(48.dp)
                    ) { Text("Ctrl+Alt+Del", color = StatusWarning) }
                    IconButton(onClick = { showClipboardDialog = true }) {
                        Icon(Icons.Outlined.ContentPaste, contentDescription = "Clipboard sync", tint = LuminousCyan)
                    }
                    IconButton(onClick = { showSizeDialog = true }) {
                        Icon(Icons.Outlined.AspectRatio, contentDescription = "Display size ($sizeBadgeLabel)", tint = LuminousCyan)
                    }
                    IconButton(onClick = { lockView = !lockView }) {
                        Icon(
                            if (lockView) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                            contentDescription = if (lockView) "Unlock screen pan/zoom" else "Lock screen",
                            tint = if (lockView) LuminousCyan else StatusWarning
                        )
                    }
                    IconButton(onClick = { resetView() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Reset view", tint = TextSecondary)
                    }
                }
            }
        }
    }

    if (showSizeDialog) {
        AlertDialog(
            onDismissRequest = { showSizeDialog = false },
            title = { Text("Display Size & Lock") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Aspect Ratio / Scaling", style = MaterialTheme.typography.labelMedium, color = LuminousCyan)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            listOf(VncAspectPreset.FIT, VncAspectPreset.ORIGINAL, VncAspectPreset.STRETCH),
                            listOf(VncAspectPreset.R_1_1, VncAspectPreset.R_2_1, VncAspectPreset.R_16_9),
                            listOf(VncAspectPreset.R_16_10, VncAspectPreset.R_4_3, VncAspectPreset.CUSTOM)
                        ).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { preset ->
                                    FilterChip(
                                        selected = aspectPreset == preset,
                                        onClick = {
                                            aspectPreset = preset
                                            panOffset = Offset.Zero
                                        },
                                        label = { Text(preset.label) }
                                    )
                                }
                            }
                        }
                    }
                    if (aspectPreset == VncAspectPreset.CUSTOM) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = customRatioWText,
                                onValueChange = { customRatioWText = it.filter(Char::isDigit).take(4) },
                                label = { Text("Width") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("vnc_custom_ratio_w")
                            )
                            OutlinedTextField(
                                value = customRatioHText,
                                onValueChange = { customRatioHText = it.filter(Char::isDigit).take(4) },
                                label = { Text("Height") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("vnc_custom_ratio_h")
                            )
                        }
                    }
                    Text("Scale: $zoomLabel", style = MaterialTheme.typography.labelMedium, color = LuminousCyan)
                    Slider(
                        value = zoom,
                        onValueChange = { zoom = it },
                        valueRange = 0.5f..4f,
                        steps = 13
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                            val lbl = if (s == s.toInt().toFloat()) "${s.toInt()}x" else "${s}x"
                            FilterChip(
                                selected = kotlin.math.abs(zoom - s) < 0.05f,
                                onClick = {
                                    zoom = s
                                    if (s == 1f) panOffset = Offset.Zero
                                },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    FilterChip(
                        selected = lockView,
                        onClick = { lockView = !lockView },
                        label = { Text(if (lockView) "Screen Locked (Fixed)" else "Screen Unlocked (Drag/Pinch)") },
                        leadingIcon = {
                            Icon(
                                if (lockView) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                null,
                                Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("vnc_dialog_lock_chip")
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showSizeDialog = false }) { Text("Done") }
            },
            dismissButton = {
                TextButton(onClick = { resetView() }) { Text("Reset") }
            }
        )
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

    if (showAudioDialog) {
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
            title = { Text("VM Audio Stream") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Status: ${audioState.statusText} (${audioState.host}:${audioState.port})",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (audioState.connected) StatusRunning else TextSecondary
                    )
                    Text(
                        "Streams live guest VM audio from Termux PulseAudio (module-simple-protocol-tcp :4714) directly to Android speakers.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (audioState.connected) viewModel.toggleVmAudio(false)
                                else viewModel.startRemoteVmAudio(hosts.firstOrNull())
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (audioState.connected) StatusWarning else StatusRunning
                            ),
                            modifier = Modifier.height(48.dp)
                        ) { Text(if (audioState.connected) "Disconnect" else "Start & Connect") }
                        OutlinedButton(
                            onClick = { viewModel.audioPlayer.setMuted(!audioState.muted) },
                            modifier = Modifier.height(48.dp)
                        ) { Text(if (audioState.muted) "Unmute" else "Mute") }
                    }
                    Text("Volume: ${(audioState.volume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = LuminousCyan)
                    Slider(
                        value = audioState.volume,
                        onValueChange = { viewModel.audioPlayer.setVolume(it) },
                        valueRange = 0f..1f
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showAudioDialog = false }, modifier = Modifier.height(48.dp)) { Text("Done") }
            }
        )
    }
}

@Composable
private fun OverlayMiniPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (active) LuminousCyan else Color(0xFFD5E1EE)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (active) ElectricBlue.copy(alpha = 0.45f) else SlateSurfaceElevated.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, if (active) LuminousCyan else GlassBorder),
        modifier = modifier.minimumInteractiveComponentSize()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

