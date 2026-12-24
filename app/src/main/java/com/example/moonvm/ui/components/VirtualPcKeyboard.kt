package com.example.moonvm.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.moonvm.vnc.X11KeySyms
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

private data class PcKey(
    val label: String,
    val keySym: Int,
    val weight: Float = 1f,
    val isModifier: Boolean = false
)

private data class PcShortcut(
    val label: String,
    val modifiers: List<Int>,
    val keySym: Int
)

private val FULL_PC_SHORTCUTS = listOf(
    PcShortcut("Ctrl+Shift+Esc", listOf(X11KeySyms.CTRL_L, X11KeySyms.SHIFT_L), X11KeySyms.ESCAPE),
    PcShortcut("Ctrl+Alt+Del", listOf(X11KeySyms.CTRL_L, X11KeySyms.ALT_L), X11KeySyms.DELETE),
    PcShortcut("Ctrl+Alt+T", listOf(X11KeySyms.CTRL_L, X11KeySyms.ALT_L), 't'.code),
    PcShortcut("F4 (Term)", emptyList(), X11KeySyms.fKey(4)),
    PcShortcut("Alt+F4", listOf(X11KeySyms.ALT_L), X11KeySyms.fKey(4)),
    PcShortcut("Alt+Tab", listOf(X11KeySyms.ALT_L), X11KeySyms.TAB),
    PcShortcut("Win+R", listOf(X11KeySyms.SUPER_L), 'r'.code),
    PcShortcut("Win+E", listOf(X11KeySyms.SUPER_L), 'e'.code),
    PcShortcut("Win+D", listOf(X11KeySyms.SUPER_L), 'd'.code),
    PcShortcut("Ctrl+C", listOf(X11KeySyms.CTRL_L), 'c'.code),
    PcShortcut("Ctrl+V", listOf(X11KeySyms.CTRL_L), 'v'.code),
    PcShortcut("Ctrl+X", listOf(X11KeySyms.CTRL_L), 'x'.code),
    PcShortcut("Ctrl+Z", listOf(X11KeySyms.CTRL_L), 'z'.code),
    PcShortcut("Ctrl+A", listOf(X11KeySyms.CTRL_L), 'a'.code),
    PcShortcut("Ctrl+S", listOf(X11KeySyms.CTRL_L), 's'.code),
    PcShortcut("Ctrl+Alt+F1", listOf(X11KeySyms.CTRL_L, X11KeySyms.ALT_L), X11KeySyms.fKey(1)),
    PcShortcut("Ctrl+Alt+F2", listOf(X11KeySyms.CTRL_L, X11KeySyms.ALT_L), X11KeySyms.fKey(2)),
    PcShortcut("Ctrl+Alt+F3", listOf(X11KeySyms.CTRL_L, X11KeySyms.ALT_L), X11KeySyms.fKey(3)),
    PcShortcut("Ctrl+Alt+F4", listOf(X11KeySyms.CTRL_L, X11KeySyms.ALT_L), X11KeySyms.fKey(4))
)

/**
 * Full Virtual PC Keyboard overlay for MoonVM Remote Display.
 * - Real press-and-hold: sends RFB keyDown immediately on touch down and keyUp on release
 *   (holding W keeps W held inside the guest OS).
 * - Combo (+1 Key) mode (default ON): tapping Win, Shift, Ctrl, or Alt arms it for the next
 *   key press (e.g. Win + R, Ctrl + Alt + T) and releases automatically after that key is released.
 * - Hold Lock mode: keeps modifiers held down continuously across multiple keys until tapped again.
 */
@Composable
fun VirtualPcKeyboard(
    onKeyEvent: (keySym: Int, down: Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnKeyEvent by rememberUpdatedState(onKeyEvent)

    // True = Combo (+1 key, auto-release); False = Hold Lock (manual release)
    var comboMode by remember { mutableStateOf(true) }
    val armedModifiers = remember { mutableStateListOf<Int>() }
    val lockedModifiers = remember { mutableStateListOf<Int>() }

    fun modLabel(sym: Int): String = when (sym) {
        X11KeySyms.CTRL_L, X11KeySyms.CTRL_R -> "Ctrl"
        X11KeySyms.ALT_L, X11KeySyms.ALT_R -> "Alt"
        X11KeySyms.SHIFT_L, X11KeySyms.SHIFT_R -> "Shift"
        X11KeySyms.SUPER_L, X11KeySyms.SUPER_R -> "Win"
        else -> "?"
    }

    fun toggleModifier(sym: Int) {
        if (comboMode) {
            if (armedModifiers.contains(sym)) {
                armedModifiers.remove(sym)
            } else {
                armedModifiers.add(sym)
            }
        } else {
            if (lockedModifiers.contains(sym)) {
                lockedModifiers.remove(sym)
                currentOnKeyEvent(sym, false)
            } else {
                lockedModifiers.add(sym)
                currentOnKeyEvent(sym, true)
            }
        }
    }

    fun releaseAllModifiers() {
        lockedModifiers.toList().forEach { currentOnKeyEvent(it, false) }
        lockedModifiers.clear()
        armedModifiers.clear()
    }

    DisposableEffect(Unit) {
        onDispose {
            lockedModifiers.toList().forEach { currentOnKeyEvent(it, false) }
            lockedModifiers.clear()
            armedModifiers.clear()
        }
    }

    val rowFn = remember {
        listOf(
            PcKey("Esc", X11KeySyms.ESCAPE, 1.2f),
            PcKey("F1", X11KeySyms.fKey(1)),
            PcKey("F2", X11KeySyms.fKey(2)),
            PcKey("F3", X11KeySyms.fKey(3)),
            PcKey("F4", X11KeySyms.fKey(4)),
            PcKey("F5", X11KeySyms.fKey(5)),
            PcKey("F6", X11KeySyms.fKey(6)),
            PcKey("F7", X11KeySyms.fKey(7)),
            PcKey("F8", X11KeySyms.fKey(8)),
            PcKey("F9", X11KeySyms.fKey(9)),
            PcKey("F10", X11KeySyms.fKey(10)),
            PcKey("F11", X11KeySyms.fKey(11)),
            PcKey("F12", X11KeySyms.fKey(12)),
            PcKey("Prt", X11KeySyms.PRINT),
            PcKey("Ins", X11KeySyms.INSERT),
            PcKey("Del", X11KeySyms.DELETE, 1.1f)
        )
    }
    val rowNum = remember {
        listOf(
            PcKey("`", '`'.code),
            PcKey("1", '1'.code), PcKey("2", '2'.code), PcKey("3", '3'.code),
            PcKey("4", '4'.code), PcKey("5", '5'.code), PcKey("6", '6'.code),
            PcKey("7", '7'.code), PcKey("8", '8'.code), PcKey("9", '9'.code),
            PcKey("0", '0'.code), PcKey("-", '-'.code), PcKey("=", '='.code),
            PcKey("Bksp", X11KeySyms.BACKSPACE, 1.7f)
        )
    }
    val rowQ = remember {
        listOf(
            PcKey("Tab", X11KeySyms.TAB, 1.35f),
            PcKey("Q", 'q'.code), PcKey("W", 'w'.code), PcKey("E", 'e'.code),
            PcKey("R", 'r'.code), PcKey("T", 't'.code), PcKey("Y", 'y'.code),
            PcKey("U", 'u'.code), PcKey("I", 'i'.code), PcKey("O", 'o'.code),
            PcKey("P", 'p'.code), PcKey("[", '['.code), PcKey("]", ']'.code),
            PcKey("\\", '\\'.code, 1.15f)
        )
    }
    val rowA = remember {
        listOf(
            PcKey("Caps", X11KeySyms.CAPS_LOCK, 1.55f),
            PcKey("A", 'a'.code), PcKey("S", 's'.code), PcKey("D", 'd'.code),
            PcKey("F", 'f'.code), PcKey("G", 'g'.code), PcKey("H", 'h'.code),
            PcKey("J", 'j'.code), PcKey("K", 'k'.code), PcKey("L", 'l'.code),
            PcKey(";", ';'.code), PcKey("'", '\''.code),
            PcKey("Enter", X11KeySyms.RETURN, 1.85f)
        )
    }
    val rowZ = remember {
        listOf(
            PcKey("Shift", X11KeySyms.SHIFT_L, 1.8f, isModifier = true),
            PcKey("Z", 'z'.code), PcKey("X", 'x'.code), PcKey("C", 'c'.code),
            PcKey("V", 'v'.code), PcKey("B", 'b'.code), PcKey("N", 'n'.code),
            PcKey("M", 'm'.code), PcKey(",", ','.code), PcKey(".", '.'.code),
            PcKey("/", '/'.code),
            PcKey("Shift", X11KeySyms.SHIFT_R, 1.8f, isModifier = true)
        )
    }
    val rowBottom = remember {
        listOf(
            PcKey("Ctrl", X11KeySyms.CTRL_L, 1.25f, isModifier = true),
            PcKey("Win", X11KeySyms.SUPER_L, 1.15f, isModifier = true),
            PcKey("Alt", X11KeySyms.ALT_L, 1.1f, isModifier = true),
            PcKey("Space", X11KeySyms.SPACE, 3.6f),
            PcKey("Alt", X11KeySyms.ALT_R, 1.05f, isModifier = true),
            PcKey("Menu", X11KeySyms.MENU, 1.1f),
            PcKey("Ctrl", X11KeySyms.CTRL_R, 1.15f, isModifier = true),
            PcKey("←", X11KeySyms.LEFT),
            PcKey("↑", X11KeySyms.UP),
            PcKey("↓", X11KeySyms.DOWN),
            PcKey("→", X11KeySyms.RIGHT),
            PcKey("Home", X11KeySyms.HOME, 1.1f),
            PcKey("End", X11KeySyms.END, 1.05f),
            PcKey("PgU", X11KeySyms.PAGE_UP, 1.05f),
            PcKey("PgD", X11KeySyms.PAGE_DOWN, 1.05f)
        )
    }

    val rows = remember(rowFn, rowNum, rowQ, rowA, rowZ, rowBottom) {
        listOf(rowFn, rowNum, rowQ, rowA, rowZ, rowBottom)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("pc_keyboard_overlay"),
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        color = SlateSurface.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            // Mode & Status Strip (Close pinned on right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ModePill(
                        label = if (comboMode) "Combo (+1 Key)" else "Hold Lock",
                        accent = if (comboMode) LuminousCyan else StatusWarning,
                        modifier = Modifier.testTag("pc_kb_mode_toggle"),
                        onClick = {
                            releaseAllModifiers()
                            comboMode = !comboMode
                        }
                    )
                    val activeList = (armedModifiers + lockedModifiers).distinct()
                    if (activeList.isNotEmpty()) {
                        Text(
                            text = activeList.joinToString(" + ") { modLabel(it) } +
                                if (comboMode) " + ..." else " (HELD)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = if (comboMode) LuminousCyan else StatusWarning,
                            maxLines = 1
                        )
                        ModePill(
                            label = "Clear",
                            accent = TextMuted,
                            modifier = Modifier.testTag("pc_kb_clear_mods"),
                            onClick = { releaseAllModifiers() }
                        )
                    } else {
                        Text(
                            text = if (comboMode) "Tap Win/Shift/Ctrl/Alt + 1 key • Hold any key to keep pressed"
                            else "Locked modifiers stay held until tapped again",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = {
                        releaseAllModifiers()
                        onClose()
                    },
                    modifier = Modifier.testTag("pc_kb_close")
                ) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = "Close PC Keyboard",
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Full Quick Shortcuts Strip (never reduced)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FULL_PC_SHORTCUTS.forEach { sc ->
                    Surface(
                        onClick = {
                            sc.modifiers.forEach { currentOnKeyEvent(it, true) }
                            currentOnKeyEvent(sc.keySym, true)
                            currentOnKeyEvent(sc.keySym, false)
                            sc.modifiers.asReversed().forEach { currentOnKeyEvent(it, false) }
                        },
                        shape = RoundedCornerShape(6.dp),
                        color = SlateSurfaceElevated,
                        border = BorderStroke(0.75.dp, LuminousCyan.copy(alpha = 0.45f)),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(
                            text = sc.label,
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMonoFamily,
                            color = LuminousCyan,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Use shared horizontal scroll when portrait width < 560.dp so keys stay comfortable
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val useScroll = maxWidth < 560.dp
                val hScroll = rememberScrollState()
                val contentModifier = if (useScroll) {
                    Modifier
                        .horizontalScroll(hScroll)
                        .width(640.dp)
                } else {
                    Modifier.fillMaxWidth()
                }
                Column(
                    modifier = contentModifier,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    rows.forEachIndexed { idx, keys ->
                        val rowHeight = if (idx == 0) 28.dp else 33.dp
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            keys.forEach { k ->
                                val isArmed = armedModifiers.contains(k.keySym)
                                val isLocked = lockedModifiers.contains(k.keySym)
                                PcKeyCap(
                                    key = k,
                                    active = isArmed || isLocked,
                                    locked = isLocked,
                                    height = rowHeight,
                                    modifier = Modifier.weight(k.weight),
                                    onDown = {
                                        if (k.isModifier) {
                                            toggleModifier(k.keySym)
                                            emptyList()
                                        } else {
                                            val snap = armedModifiers.toList()
                                            snap.forEach { mod -> currentOnKeyEvent(mod, true) }
                                            currentOnKeyEvent(k.keySym, true)
                                            snap
                                        }
                                    },
                                    onUp = { pressedMods ->
                                        if (!k.isModifier) {
                                            currentOnKeyEvent(k.keySym, false)
                                            if (pressedMods.isNotEmpty()) {
                                                pressedMods.asReversed().forEach { mod -> currentOnKeyEvent(mod, false) }
                                                armedModifiers.removeAll(pressedMods.toSet())
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        modifier = modifier.minimumInteractiveComponentSize()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun PcKeyCap(
    key: PcKey,
    active: Boolean,
    locked: Boolean,
    height: Dp,
    modifier: Modifier = Modifier,
    onDown: () -> List<Int>,
    onUp: (List<Int>) -> Unit
) {
    val currentOnDown by rememberUpdatedState(onDown)
    val currentOnUp by rememberUpdatedState(onUp)
    var pressed by remember { mutableStateOf(false) }

    val bg = when {
        locked -> StatusWarning.copy(alpha = 0.32f)
        active -> ElectricBlue.copy(alpha = 0.55f)
        pressed -> LuminousCyan.copy(alpha = 0.35f)
        key.isModifier -> Color(0xFF1A2535)
        else -> SlateSurfaceElevated
    }
    val border = when {
        locked -> StatusWarning
        active || pressed -> LuminousCyan
        else -> GlassBorder
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(height)
            .widthIn(min = 24.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .pointerInput(key.keySym, key.isModifier) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    val pressedMods = currentOnDown()
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        pressed = false
                        currentOnUp(pressedMods)
                    }
                }
            }
    ) {
        Surface(
            color = Color.Transparent,
            shape = RoundedCornerShape(5.dp),
            border = BorderStroke(0.75.dp, border),
            modifier = Modifier.matchParentSize()
        ) {}
        Text(
            text = key.label,
            fontSize = if (key.label.length > 2) 9.sp else 11.sp,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = if (key.isModifier || pressed || active) FontWeight.Bold else FontWeight.Medium,
            color = when {
                locked -> StatusWarning
                active || pressed -> Color.White
                else -> Color(0xFFE4ECF5)
            },
            maxLines = 1,
            softWrap = false
        )
    }
}

