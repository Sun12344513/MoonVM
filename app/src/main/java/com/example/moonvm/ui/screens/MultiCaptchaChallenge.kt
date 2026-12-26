package com.example.moonvm.ui.screens

import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusRunning
import java.security.SecureRandom
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

enum class CaptchaKind(val label: String) {
    DISTORTED_TEXT("Text"),
    MATH_EXPR("Math"),
    SLIDER_PUZZLE("Puzzle"),
    ODD_ICON("Grid")
}

sealed class CaptchaChallenge(
    val kind: CaptchaKind,
    val generatedAtMs: Long,
    val nonce: Int
) {
    class DistortedText(
        val code: String,
        generatedAtMs: Long,
        nonce: Int
    ) : CaptchaChallenge(CaptchaKind.DISTORTED_TEXT, generatedAtMs, nonce)

    class MathExpr(
        val expression: String,
        val answer: Int,
        generatedAtMs: Long,
        nonce: Int
    ) : CaptchaChallenge(CaptchaKind.MATH_EXPR, generatedAtMs, nonce)

    class SliderPuzzle(
        val targetFraction: Float,
        val targetRowFraction: Float,
        val sceneSeed: Int,
        generatedAtMs: Long,
        nonce: Int
    ) : CaptchaChallenge(CaptchaKind.SLIDER_PUZZLE, generatedAtMs, nonce)

    class OddIcon(
        val baseIconIndex: Int,
        val oddIconIndex: Int,
        val oddTilePosition: Int,
        val oddRotationDeg: Float,
        val prompt: String,
        generatedAtMs: Long,
        nonce: Int
    ) : CaptchaChallenge(CaptchaKind.ODD_ICON, generatedAtMs, nonce)
}

data class CaptchaResponse(
    val textInput: String = "",
    val sliderFraction: Float = 0f,
    val sliderDragDurationMs: Long = 0L,
    val sliderDragSamples: Int = 0,
    val selectedTileIndex: Int = -1
)

data class CaptchaVerifyResult(
    val passed: Boolean,
    val error: String? = null
)

/**
 * Pure Kotlin multi-type anti-bot CAPTCHA generator & verifier (no Android UI deps, JVM-testable).
 */
object CaptchaEngine {
    private val rng = SecureRandom()
    private val textAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    const val MIN_HUMAN_INTERACTION_MS = 400L
    const val MAX_ATTEMPTS_BEFORE_ROTATE = 3
    const val COOLDOWN_SECONDS = 5
    const val SLIDER_TOLERANCE = 0.06f

    fun generate(kind: CaptchaKind? = null, nowMs: Long = System.currentTimeMillis()): CaptchaChallenge {
        val chosen = kind ?: CaptchaKind.entries[rng.nextInt(CaptchaKind.entries.size)]
        val nonce = rng.nextInt(Int.MAX_VALUE)
        return when (chosen) {
            CaptchaKind.DISTORTED_TEXT -> {
                val len = 6
                val code = buildString {
                    repeat(len) { append(textAlphabet[rng.nextInt(textAlphabet.length)]) }
                }
                CaptchaChallenge.DistortedText(code, nowMs, nonce)
            }
            CaptchaKind.MATH_EXPR -> {
                val style = rng.nextInt(3)
                val (expr, ans) = when (style) {
                    0 -> {
                        val a = 4 + rng.nextInt(12)
                        val b = 2 + rng.nextInt(9)
                        val c = 1 + rng.nextInt(6)
                        "($a + $b) − $c = ?" to (a + b - c)
                    }
                    1 -> {
                        val a = 2 + rng.nextInt(7)
                        val b = 2 + rng.nextInt(6)
                        val c = 1 + rng.nextInt(9)
                        "$a × $b + $c = ?" to (a * b + c)
                    }
                    else -> {
                        val a = 12 + rng.nextInt(15)
                        val b = 2 + rng.nextInt(7)
                        val c = 2 + rng.nextInt(8)
                        "$a − $b + $c = ?" to (a - b + c)
                    }
                }
                CaptchaChallenge.MathExpr(expr, ans, nowMs, nonce)
            }
            CaptchaKind.SLIDER_PUZZLE -> {
                val targetX = 0.42f + rng.nextFloat() * 0.43f // keep cutout away from start edge
                val targetY = 0.25f + rng.nextFloat() * 0.40f
                CaptchaChallenge.SliderPuzzle(targetX, targetY, rng.nextInt(1_000_000), nowMs, nonce)
            }
            CaptchaKind.ODD_ICON -> {
                val baseIdx = rng.nextInt(6)
                var oddIdx = rng.nextInt(6)
                val useRotationMode = rng.nextBoolean()
                val oddPos = rng.nextInt(9)
                if (useRotationMode) {
                    val rotOptions = listOf(90f, 135f, 180f, -90f)
                    val rot = rotOptions[rng.nextInt(rotOptions.size)]
                    CaptchaChallenge.OddIcon(
                        baseIconIndex = baseIdx,
                        oddIconIndex = baseIdx,
                        oddTilePosition = oddPos,
                        oddRotationDeg = rot,
                        prompt = "Tap the tilted symbol",
                        generatedAtMs = nowMs,
                        nonce = nonce
                    )
                } else {
                    while (oddIdx == baseIdx) oddIdx = rng.nextInt(6)
                    CaptchaChallenge.OddIcon(
                        baseIconIndex = baseIdx,
                        oddIconIndex = oddIdx,
                        oddTilePosition = oddPos,
                        oddRotationDeg = 0f,
                        prompt = "Tap the different symbol",
                        generatedAtMs = nowMs,
                        nonce = nonce
                    )
                }
            }
        }
    }

    fun nextDifferentKind(current: CaptchaKind): CaptchaKind {
        val others = CaptchaKind.entries.filter { it != current }
        return others[rng.nextInt(others.size)]
    }

    fun verify(
        challenge: CaptchaChallenge,
        response: CaptchaResponse,
        nowMs: Long = System.currentTimeMillis()
    ): CaptchaVerifyResult {
        if (nowMs - challenge.generatedAtMs < MIN_HUMAN_INTERACTION_MS) {
            return CaptchaVerifyResult(false, "Please take a moment and complete the security check.")
        }
        return when (challenge) {
            is CaptchaChallenge.DistortedText -> {
                val cleaned = response.textInput.trim().uppercase()
                if (cleaned.isEmpty()) CaptchaVerifyResult(false, "Enter the distorted characters.")
                else if (cleaned == challenge.code) CaptchaVerifyResult(true)
                else CaptchaVerifyResult(false, "Characters do not match. Try again.")
            }
            is CaptchaChallenge.MathExpr -> {
                val parsed = response.textInput.trim().toIntOrNull()
                if (parsed == null) CaptchaVerifyResult(false, "Enter the numeric answer.")
                else if (parsed == challenge.answer) CaptchaVerifyResult(true)
                else CaptchaVerifyResult(false, "Incorrect answer. Try again.")
            }
            is CaptchaChallenge.SliderPuzzle -> {
                if (response.sliderDragSamples < 3 || response.sliderDragDurationMs < 160L) {
                    return CaptchaVerifyResult(false, "Slide the puzzle piece smoothly to fit.")
                }
                val diff = kotlin.math.abs(response.sliderFraction - challenge.targetFraction)
                if (diff <= SLIDER_TOLERANCE) CaptchaVerifyResult(true)
                else CaptchaVerifyResult(false, "Align the puzzle piece closely inside the slot.")
            }
            is CaptchaChallenge.OddIcon -> {
                if (response.selectedTileIndex < 0) CaptchaVerifyResult(false, "Tap the odd symbol in the grid.")
                else if (response.selectedTileIndex == challenge.oddTilePosition) CaptchaVerifyResult(true)
                else CaptchaVerifyResult(false, "Wrong symbol selected. Try again.")
            }
        }
    }
}

private val captchaIconPool: List<ImageVector> = listOf(
    Icons.Outlined.Star,
    Icons.Outlined.Bolt,
    Icons.Outlined.Cloud,
    Icons.Outlined.Favorite,
    Icons.Outlined.Key,
    Icons.Outlined.Lock
)

@Composable
fun MultiCaptchaChallengeCard(
    challenge: CaptchaChallenge,
    response: CaptchaResponse,
    cooldownSeconds: Int,
    failedAttempts: Int,
    onResponseChange: (CaptchaResponse) -> Unit,
    onSelectKind: (CaptchaKind) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header + type selector strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CaptchaKind.entries.forEach { kind ->
                    val selected = challenge.kind == kind
                    Surface(
                        onClick = { if (cooldownSeconds <= 0) onSelectKind(kind) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) ElectricBlue else Color(0xFF131C2B),
                        border = BorderStroke(
                            1.dp,
                            if (selected) LuminousCyan.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.12f)
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("captcha_type_${kind.name.lowercase()}")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = kind.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (selected) Color.White else Color(0xFF98A6B8)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Surface(
                onClick = { if (cooldownSeconds <= 0) onRefresh() },
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF1B273A),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("captcha_refresh_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.Refresh,
                        contentDescription = "New security challenge",
                        tint = if (cooldownSeconds > 0) Color(0xFF6B7B8F) else LuminousCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (cooldownSeconds > 0) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = StatusError.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Too many attempts. Wait ${cooldownSeconds}s before trying again.",
                    color = StatusError,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        // Challenge body
        when (challenge) {
            is CaptchaChallenge.DistortedText -> {
                HardenedTextCaptchaCanvas(
                    displayText = challenge.code,
                    seed = challenge.nonce,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = response.textInput,
                    onValueChange = { onResponseChange(response.copy(textInput = it.uppercase().take(6))) },
                    label = { Text("Enter characters above") },
                    leadingIcon = { Icon(Icons.Outlined.Shield, null, tint = Color(0xFF98A6B8), modifier = Modifier.size(20.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF0C121B).copy(alpha = 0.90f),
                        unfocusedContainerColor = Color(0xFF0C121B).copy(alpha = 0.90f),
                        focusedBorderColor = LuminousCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                        focusedTextColor = Color(0xFFF5F7FA),
                        unfocusedTextColor = Color(0xFFF5F7FA),
                        focusedLabelColor = LuminousCyan,
                        unfocusedLabelColor = Color(0xFF98A6B8),
                        cursorColor = LuminousCyan
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("app_auth_captcha")
                )
            }
            is CaptchaChallenge.MathExpr -> {
                HardenedTextCaptchaCanvas(
                    displayText = challenge.expression,
                    seed = challenge.nonce,
                    isWideFormula = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = response.textInput,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() || it == '-' }.take(5)
                        onResponseChange(response.copy(textInput = cleaned))
                    },
                    label = { Text("Answer") },
                    leadingIcon = { Icon(Icons.Outlined.Shield, null, tint = Color(0xFF98A6B8), modifier = Modifier.size(20.dp)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF0C121B).copy(alpha = 0.90f),
                        unfocusedContainerColor = Color(0xFF0C121B).copy(alpha = 0.90f),
                        focusedBorderColor = LuminousCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                        focusedTextColor = Color(0xFFF5F7FA),
                        unfocusedTextColor = Color(0xFFF5F7FA),
                        focusedLabelColor = LuminousCyan,
                        unfocusedLabelColor = Color(0xFF98A6B8),
                        cursorColor = LuminousCyan
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("app_auth_captcha")
                )
            }
            is CaptchaChallenge.SliderPuzzle -> {
                SliderPuzzleCaptchaView(
                    challenge = challenge,
                    response = response,
                    enabled = cooldownSeconds <= 0,
                    onResponseChange = onResponseChange
                )
            }
            is CaptchaChallenge.OddIcon -> {
                OddIconGridCaptchaView(
                    challenge = challenge,
                    selectedIndex = response.selectedTileIndex,
                    enabled = cooldownSeconds <= 0,
                    onSelect = { idx -> onResponseChange(response.copy(selectedTileIndex = idx)) }
                )
            }
        }

        if (failedAttempts > 0 && cooldownSeconds <= 0) {
            Text(
                text = "Attempts remaining before rotation: ${(CaptchaEngine.MAX_ATTEMPTS_BEFORE_ROTATE - failedAttempts).coerceAtLeast(1)}",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF98A6B8)
            )
        }
    }
}

@Composable
private fun HardenedTextCaptchaCanvas(
    displayText: String,
    seed: Int,
    isWideFormula: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF090F18),
        border = BorderStroke(1.dp, Brush.verticalGradient(listOf(LuminousCyan.copy(alpha = 0.50f), Color.White.copy(alpha = 0.08f))))
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(76.dp)) {
            val rng = java.util.Random(seed.toLong())
            // Layered ambient gradient backdrop
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF0A1424), Color(0xFF102033), Color(0xFF0A121D)),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            )
            // Subtle distorted sine grid
            val wavePath = Path()
            val waveAmp = 5f + rng.nextFloat() * 5f
            val freq = 0.025f + rng.nextFloat() * 0.015f
            val phase = rng.nextFloat() * PI.toFloat() * 2f
            for (row in 1..4) {
                wavePath.reset()
                val baseY = size.height * (row / 5f)
                for (x in 0..size.width.toInt() step 8) {
                    val y = baseY + sin(x * freq + phase + row) * waveAmp
                    if (x == 0) wavePath.moveTo(x.toFloat(), y) else wavePath.lineTo(x.toFloat(), y)
                }
                drawPath(
                    path = wavePath,
                    color = Color(0xFF3E6C9B).copy(alpha = 0.28f),
                    style = Stroke(width = 1.6f)
                )
            }
            // Cross-hatch noise lines
            repeat(7) {
                drawLine(
                    color = LuminousCyan.copy(alpha = 0.16f + rng.nextFloat() * 0.22f),
                    start = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
                    end = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
                    strokeWidth = 1.5f + rng.nextFloat() * 1.4f
                )
            }
            // Speckles / dots
            repeat(55) {
                drawCircle(
                    color = if (it % 2 == 0) LuminousCyan.copy(alpha = 0.30f) else Color(0xFFFFD166).copy(alpha = 0.24f),
                    radius = rng.nextFloat() * 2.4f + 0.8f,
                    center = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height)
                )
            }

            // Characters with rotation, vertical wave, skew, and mixed fill/stroke
            val nc = drawContext.canvas.nativeCanvas
            val palette = listOf(0xFF63E6FF, 0xFFF5F7FA, 0xFFFFD166, 0xFF8BE9FD, 0xFFB8C1EC)
            val charCount = displayText.length.coerceAtLeast(1)
            val padX = size.width * 0.08f
            val usableW = size.width - padX * 2f
            val stepX = usableW / charCount
            val baseFontSize = if (isWideFormula) size.height * 0.34f else size.height * 0.50f

            displayText.forEachIndexed { idx, ch ->
                if (ch == ' ') return@forEachIndexed
                val useStroke = !isWideFormula && rng.nextFloat() < 0.28f
                val paint = Paint().apply {
                    isAntiAlias = true
                    color = palette[rng.nextInt(palette.size)].toInt()
                    textSize = baseFontSize * (0.88f + rng.nextFloat() * 0.24f)
                    textSkewX = (rng.nextFloat() - 0.5f) * 0.38f
                    typeface = Typeface.create(Typeface.MONOSPACE, if (rng.nextBoolean()) Typeface.BOLD else Typeface.BOLD_ITALIC)
                    if (useStroke) {
                        style = Paint.Style.STROKE
                        strokeWidth = 3.2f
                    }
                }
                val x = padX + stepX * idx + stepX * 0.18f + (rng.nextFloat() - 0.5f) * 4f
                val y = size.height * 0.64f + (rng.nextFloat() - 0.5f) * (if (isWideFormula) 6f else 18f)
                val angle = (rng.nextFloat() - 0.5f) * (if (isWideFormula) 14f else 38f)
                nc.save()
                nc.rotate(angle, x + stepX * 0.25f, y)
                nc.drawText(ch.toString(), x, y, paint)
                nc.restore()
            }

            // Foreground Bezier occlusion curves
            repeat(3) {
                val p = AndroidPath()
                p.moveTo(0f, rng.nextFloat() * size.height)
                p.cubicTo(
                    size.width * 0.33f, rng.nextFloat() * size.height,
                    size.width * 0.66f, rng.nextFloat() * size.height,
                    size.width, rng.nextFloat() * size.height
                )
                val linePaint = Paint().apply {
                    isAntiAlias = true
                    style = Paint.Style.STROKE
                    strokeWidth = 2.4f
                    color = 0xFF63E6FF.toInt()
                    alpha = 85
                }
                nc.drawPath(p, linePaint)
            }
        }
    }
}

@Composable
private fun SliderPuzzleCaptchaView(
    challenge: CaptchaChallenge.SliderPuzzle,
    response: CaptchaResponse,
    enabled: Boolean,
    onResponseChange: (CaptchaResponse) -> Unit
) {
    val density = LocalDensity.current
    var dragStartMs by remember(challenge.nonce) { mutableLongStateOf(0L) }
    var dragSamples by remember(challenge.nonce) { mutableIntStateOf(0) }
    var currentFrac by remember(challenge.nonce) { mutableFloatStateOf(response.sliderFraction) }

    LaunchedEffect(challenge.nonce) {
        currentFrac = 0f
        dragStartMs = 0L
        dragSamples = 0
    }

    val isAligned = kotlin.math.abs(currentFrac - challenge.targetFraction) <= CaptchaEngine.SLIDER_TOLERANCE &&
        dragSamples >= 3

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Puzzle scene card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF0A111D),
            border = BorderStroke(
                1.dp,
                if (isAligned) StatusRunning.copy(alpha = 0.7f) else LuminousCyan.copy(alpha = 0.35f)
            ),
            modifier = Modifier.fillMaxWidth().height(118.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rng = java.util.Random(challenge.sceneSeed.toLong())
                // Abstract night-horizon gradient
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF0E1D34), Color(0xFF14314F), Color(0xFF0A1929)),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                )
                // Decorative glowing orbs & arcs
                repeat(4) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                (if (it % 2 == 0) LuminousCyan else ElectricBlue).copy(alpha = 0.25f),
                                Color.Transparent
                            ),
                            center = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
                            radius = 55f + rng.nextFloat() * 65f
                        )
                    )
                }
                // Diagonal subtle horizon hills
                val hill = Path().apply {
                    moveTo(0f, size.height * 0.75f)
                    cubicTo(
                        size.width * 0.3f, size.height * 0.45f,
                        size.width * 0.65f, size.height * 0.90f,
                        size.width, size.height * 0.55f
                    )
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(hill, color = Color(0xFF1D4ED8).copy(alpha = 0.25f))

                val pieceSize = 44.dp.toPx()
                val maxTravel = (size.width - pieceSize - 16.dp.toPx()).coerceAtLeast(1f)
                val targetX = 8.dp.toPx() + challenge.targetFraction * maxTravel
                val pieceX = 8.dp.toPx() + currentFrac * maxTravel
                val y = (challenge.targetRowFraction * (size.height - pieceSize - 12.dp.toPx())).coerceAtLeast(6.dp.toPx())

                // Target slot cutout silhouette
                drawRoundRect(
                    color = Color(0xFF05080F).copy(alpha = 0.85f),
                    topLeft = Offset(targetX, y),
                    size = Size(pieceSize, pieceSize),
                    cornerRadius = CornerRadius(10.dp.toPx())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.55f),
                    topLeft = Offset(targetX, y),
                    size = Size(pieceSize, pieceSize),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )

                // Movable puzzle piece
                drawRoundRect(
                    brush = Brush.linearGradient(
                        if (isAligned) listOf(StatusRunning, LuminousCyan)
                        else listOf(ElectricBlue, LuminousCyan)
                    ),
                    topLeft = Offset(pieceX, y),
                    size = Size(pieceSize, pieceSize),
                    cornerRadius = CornerRadius(10.dp.toPx())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.90f),
                    topLeft = Offset(pieceX, y),
                    size = Size(pieceSize, pieceSize),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )
                // Inner crosshair glyph
                val cx = pieceX + pieceSize / 2f
                val cy = y + pieceSize / 2f
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = 6.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        // Apple-style horizontal drag slider track
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0D1522))
                .testTag("captcha_slider_track")
        ) {
            val trackW = with(density) { maxWidth.toPx() }
            val thumbSizePx = with(density) { 48.dp.toPx() }
            val usablePx = (trackW - thumbSizePx - with(density) { 4.dp.toPx() }).coerceAtLeast(1f)

            // Progress fill
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = ((currentFrac * usablePx + thumbSizePx / 2f) / trackW).coerceIn(0f, 1f))
                    .height(52.dp)
                    .background(
                        if (isAligned) StatusRunning.copy(alpha = 0.25f)
                        else ElectricBlue.copy(alpha = 0.22f)
                    )
            )
            // Helper label centered
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (isAligned) "Aligned — tap Register" else "Slide to fit puzzle",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isAligned) StatusRunning else Color(0xFF98A6B8)
                )
            }
            // Draggable thumb
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isAligned) StatusRunning else ElectricBlue,
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                modifier = Modifier
                    .padding(start = 2.dp, top = 2.dp, bottom = 2.dp)
                    .offset { IntOffset((currentFrac * usablePx).roundToInt(), 0) }
                    .size(48.dp)
                    .pointerInput(challenge.nonce, enabled) {
                        if (!enabled) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = {
                                if (dragStartMs == 0L) dragStartMs = System.currentTimeMillis()
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                dragSamples += 1
                                currentFrac = (currentFrac + dragAmount / usablePx).coerceIn(0f, 1f)
                                val elapsed = if (dragStartMs > 0L) System.currentTimeMillis() - dragStartMs else 0L
                                onResponseChange(
                                    response.copy(
                                        sliderFraction = currentFrac,
                                        sliderDragDurationMs = elapsed,
                                        sliderDragSamples = dragSamples
                                    )
                                )
                            }
                        )
                    }
                    .testTag("captcha_slider_thumb")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isAligned) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "Puzzle slider handle",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OddIconGridCaptchaView(
    challenge: CaptchaChallenge.OddIcon,
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = challenge.prompt,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = LuminousCyan
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in 0 until 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (col in 0 until 3) {
                        val idx = row * 3 + col
                        val isOdd = idx == challenge.oddTilePosition
                        val icon = captchaIconPool[(if (isOdd) challenge.oddIconIndex else challenge.baseIconIndex) % captchaIconPool.size]
                        val rot = if (isOdd) challenge.oddRotationDeg else 0f
                        val isSelected = selectedIndex == idx
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) ElectricBlue.copy(alpha = 0.30f) else Color(0xFF0E1624),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) LuminousCyan else Color.White.copy(alpha = 0.12f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(enabled = enabled) { onSelect(idx) }
                                .testTag("captcha_grid_tile_$idx")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = "Symbol tile ${idx + 1}",
                                    tint = if (isSelected) LuminousCyan else Color(0xFFD8E2EF),
                                    modifier = Modifier
                                        .size(24.dp)
                                        .graphicsLayer { rotationZ = rot }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
