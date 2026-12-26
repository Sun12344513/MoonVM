package com.example.moonvm.ui.screens

import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueDark
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusError
import java.security.SecureRandom
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Randomly assigned anti-bot challenge kinds. Users cannot manually select a kind.
 * Slider puzzle was removed as bots can easily emulate linear drags.
 */
enum class CaptchaKind(val title: String) {
    DISTORTED_TEXT("Visual Code"),
    MATH_EXPR("Equation Check"),
    ODD_ICON("Pattern Matrix"),
    SEQUENCE_TAP("Ordered Sequence")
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

    /**
     * 4x4 (16-tile) custom Canvas geometric glyph matrix.
     * Every tile receives subtle micro-tilt and noise strokes to defeat pixel equality checks.
     */
    class OddIcon(
        val baseGlyphId: Int,
        val oddGlyphId: Int,
        val oddTilePosition: Int,
        val oddRotationDeg: Float,
        val tileJitters: List<Float>,
        val prompt: String,
        generatedAtMs: Long,
        nonce: Int
    ) : CaptchaChallenge(CaptchaKind.ODD_ICON, generatedAtMs, nonce)

    /**
     * 3-step ordered tap over a noisy 4x3 (12-tile) custom Canvas glyph grid.
     * Verifies both exact sequence and human inter-tap timing.
     */
    class SequenceTap(
        val tileGlyphIds: List<Int>,
        val targetOrderIndices: List<Int>,
        val tileJitters: List<Float>,
        val prompt: String,
        generatedAtMs: Long,
        nonce: Int
    ) : CaptchaChallenge(CaptchaKind.SEQUENCE_TAP, generatedAtMs, nonce)
}

data class CaptchaResponse(
    val textInput: String = "",
    val selectedTileIndex: Int = -1,
    val sequenceIndices: List<Int> = emptyList(),
    val sequenceTapTimestampsMs: List<Long> = emptyList()
)

data class CaptchaVerifyResult(
    val passed: Boolean,
    val error: String? = null,
    val expired: Boolean = false
)

/**
 * Pure Kotlin hardened anti-bot CAPTCHA generator & verifier (no Android UI deps, JVM-testable).
 */
object CaptchaEngine {
    private val rng = SecureRandom()
    // Ambiguous characters (0, O, 1, I, l) omitted so humans stay accurate while OCR faces 7-char distortion.
    private val textAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    const val TEXT_LENGTH = 7
    const val MIN_HUMAN_INTERACTION_MS = 1200L
    const val MAX_CHALLENGE_AGE_MS = 90_000L
    const val MIN_SEQ_GAP_MS = 140L
    const val MAX_ATTEMPTS_BEFORE_ROTATE = 2
    const val COOLDOWN_SECONDS = 8
    const val ODD_GRID_SIZE = 16
    const val SEQ_GRID_SIZE = 12
    const val GLYPH_POOL_COUNT = 12

    fun generate(kind: CaptchaKind? = null, nowMs: Long = System.currentTimeMillis()): CaptchaChallenge {
        val chosen = kind ?: CaptchaKind.entries[rng.nextInt(CaptchaKind.entries.size)]
        val nonce = rng.nextInt(Int.MAX_VALUE)
        return when (chosen) {
            CaptchaKind.DISTORTED_TEXT -> {
                val code = buildString {
                    repeat(TEXT_LENGTH) { append(textAlphabet[rng.nextInt(textAlphabet.length)]) }
                }
                CaptchaChallenge.DistortedText(code, nowMs, nonce)
            }
            CaptchaKind.MATH_EXPR -> {
                val style = rng.nextInt(4)
                val (expr, ans) = when (style) {
                    0 -> {
                        val a = 3 + rng.nextInt(7)
                        val b = 3 + rng.nextInt(7)
                        val c = 2 + rng.nextInt(8)
                        val d = 1 + rng.nextInt(6)
                        "($a×$b)−($c+$d)" to ((a * b) - (c + d))
                    }
                    1 -> {
                        val a = 3 + rng.nextInt(8)
                        val b = 2 + rng.nextInt(6)
                        val c = 2 + rng.nextInt(5)
                        val d = 4 + rng.nextInt(14)
                        "($a+$b)×$c−$d" to ((a + b) * c - d)
                    }
                    2 -> {
                        val a = 2 + rng.nextInt(6)
                        val b = 2 + rng.nextInt(6)
                        val c = 2 + rng.nextInt(5)
                        val d = 2 + rng.nextInt(6)
                        "($a×$b)+($c×$d)" to (a * b + c * d)
                    }
                    else -> {
                        val a = 5 + rng.nextInt(6) // 5..10
                        val b = 2 + rng.nextInt(9)
                        val c = 1 + rng.nextInt(8)
                        "$a²−($b+$c)" to (a * a - (b + c))
                    }
                }
                CaptchaChallenge.MathExpr(expr, ans, nowMs, nonce)
            }
            CaptchaKind.ODD_ICON -> {
                val baseGlyph = rng.nextInt(GLYPH_POOL_COUNT)
                val oddPos = rng.nextInt(ODD_GRID_SIZE)
                // Every tile gets subtle random jitter so pixel-equality scripts cannot isolate the odd cell.
                val jitters = List(ODD_GRID_SIZE) { (rng.nextFloat() - 0.5f) * 14f }
                val useRotationMode = rng.nextBoolean()
                if (useRotationMode) {
                    val rotOptions = listOf(90f, 135f, 180f, -90f, -135f)
                    val rot = rotOptions[rng.nextInt(rotOptions.size)]
                    CaptchaChallenge.OddIcon(
                        baseGlyphId = baseGlyph,
                        oddGlyphId = baseGlyph,
                        oddTilePosition = oddPos,
                        oddRotationDeg = rot,
                        tileJitters = jitters,
                        prompt = "Find the rotated symbol in the 4×4 grid",
                        generatedAtMs = nowMs,
                        nonce = nonce
                    )
                } else {
                    var oddGlyph = rng.nextInt(GLYPH_POOL_COUNT)
                    while (oddGlyph == baseGlyph) oddGlyph = rng.nextInt(GLYPH_POOL_COUNT)
                    CaptchaChallenge.OddIcon(
                        baseGlyphId = baseGlyph,
                        oddGlyphId = oddGlyph,
                        oddTilePosition = oddPos,
                        oddRotationDeg = 0f,
                        tileJitters = jitters,
                        prompt = "Find the different symbol in the 4×4 grid",
                        generatedAtMs = nowMs,
                        nonce = nonce
                    )
                }
            }
            CaptchaKind.SEQUENCE_TAP -> {
                // Pick 12 distinct glyph slots (all unique so the target order is unambiguous).
                val allGlyphs = (0 until GLYPH_POOL_COUNT).shuffled(rng).take(SEQ_GRID_SIZE)
                val targets = (0 until SEQ_GRID_SIZE).shuffled(rng).take(3)
                val jitters = List(SEQ_GRID_SIZE) { (rng.nextFloat() - 0.5f) * 20f }
                CaptchaChallenge.SequenceTap(
                    tileGlyphIds = allGlyphs,
                    targetOrderIndices = targets,
                    tileJitters = jitters,
                    prompt = "Tap the 3 symbols below in exact order",
                    generatedAtMs = nowMs,
                    nonce = nonce
                )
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
        val ageMs = nowMs - challenge.generatedAtMs
        if (ageMs < MIN_HUMAN_INTERACTION_MS) {
            return CaptchaVerifyResult(false, "Too fast. Please complete the security check carefully.")
        }
        if (ageMs > MAX_CHALLENGE_AGE_MS) {
            return CaptchaVerifyResult(false, "Challenge expired. A new check has been loaded.", expired = true)
        }
        return when (challenge) {
            is CaptchaChallenge.DistortedText -> {
                val cleaned = response.textInput.trim().uppercase()
                when {
                    cleaned.isEmpty() -> CaptchaVerifyResult(false, "Enter all $TEXT_LENGTH characters shown above.")
                    cleaned.length != challenge.code.length -> CaptchaVerifyResult(false, "Code must be ${challenge.code.length} characters.")
                    cleaned == challenge.code -> CaptchaVerifyResult(true)
                    else -> CaptchaVerifyResult(false, "Characters do not match. Try the new challenge.")
                }
            }
            is CaptchaChallenge.MathExpr -> {
                val parsed = response.textInput.trim().toIntOrNull()
                when {
                    parsed == null -> CaptchaVerifyResult(false, "Enter the numeric result.")
                    parsed == challenge.answer -> CaptchaVerifyResult(true)
                    else -> CaptchaVerifyResult(false, "Incorrect answer. Please try again.")
                }
            }
            is CaptchaChallenge.OddIcon -> {
                when {
                    response.selectedTileIndex < 0 -> CaptchaVerifyResult(false, "Tap the odd symbol in the 4×4 grid.")
                    response.selectedTileIndex == challenge.oddTilePosition -> CaptchaVerifyResult(true)
                    else -> CaptchaVerifyResult(false, "Incorrect symbol selected. Try again.")
                }
            }
            is CaptchaChallenge.SequenceTap -> {
                if (response.sequenceIndices.size != challenge.targetOrderIndices.size) {
                    return CaptchaVerifyResult(false, "Select all 3 symbols in order.")
                }
                if (response.sequenceTapTimestampsMs.size == response.sequenceIndices.size) {
                    for (i in 1 until response.sequenceTapTimestampsMs.size) {
                        val gap = response.sequenceTapTimestampsMs[i] - response.sequenceTapTimestampsMs[i - 1]
                        if (gap < MIN_SEQ_GAP_MS) {
                            return CaptchaVerifyResult(false, "Automated tap pattern detected. Please tap naturally.")
                        }
                    }
                } else {
                    return CaptchaVerifyResult(false, "Tap each target symbol directly.")
                }
                if (response.sequenceIndices == challenge.targetOrderIndices) {
                    CaptchaVerifyResult(true)
                } else {
                    CaptchaVerifyResult(false, "Wrong symbol order. Please try again.")
                }
            }
        }
    }
}

/**
 * Security verification card with NO manual type picker.
 * The app randomly assigns one of four hardened challenges and rotates automatically.
 */
@Composable
fun MultiCaptchaChallengeCard(
    challenge: CaptchaChallenge,
    response: CaptchaResponse,
    cooldownSeconds: Int,
    failedAttempts: Int,
    onResponseChange: (CaptchaResponse) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Read-only assigned challenge header + refresh button (no manual mode selector)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ElectricBlue.copy(alpha = 0.16f),
                    border = BorderStroke(0.75.dp, LuminousCyan.copy(alpha = 0.30f)),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = Color(0xFF8AB8FF),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = challenge.kind.title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = Color(0xFFEAF1F8)
                    )
                    Text(
                        text = "Auto-assigned anti-bot check",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF8798AE)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = { if (cooldownSeconds <= 0) onRefresh() },
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF162234),
                border = BorderStroke(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.18f), Color.Black.copy(alpha = 0.28f))
                    )
                ),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("captcha_refresh_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.Refresh,
                        contentDescription = "New security challenge",
                        tint = if (cooldownSeconds > 0) Color(0xFF5D6D82) else Color(0xFF8AB8FF),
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
                    text = "Security pause active. Wait ${cooldownSeconds}s before trying again.",
                    color = StatusError,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        when (challenge) {
            is CaptchaChallenge.DistortedText -> {
                HardenedTextCaptchaCanvas(
                    displayText = challenge.code,
                    seed = challenge.nonce,
                    isWideFormula = false,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = response.textInput,
                    onValueChange = { onResponseChange(response.copy(textInput = it.uppercase().take(CaptchaEngine.TEXT_LENGTH))) },
                    label = { Text("Enter ${CaptchaEngine.TEXT_LENGTH}-character code") },
                    leadingIcon = { Icon(Icons.Outlined.Shield, null, tint = Color(0xFF8798AE), modifier = Modifier.size(20.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = captchaFieldColors(),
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
                        val cleaned = raw.filter { it.isDigit() || it == '-' }.take(6)
                        onResponseChange(response.copy(textInput = cleaned))
                    },
                    label = { Text("Solve the expression above") },
                    leadingIcon = { Icon(Icons.Outlined.Shield, null, tint = Color(0xFF8798AE), modifier = Modifier.size(20.dp)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = captchaFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("app_auth_captcha")
                )
            }
            is CaptchaChallenge.OddIcon -> {
                OddGlyphMatrixCaptchaView(
                    challenge = challenge,
                    selectedIndex = response.selectedTileIndex,
                    enabled = cooldownSeconds <= 0,
                    onSelect = { idx -> onResponseChange(response.copy(selectedTileIndex = idx)) }
                )
            }
            is CaptchaChallenge.SequenceTap -> {
                SequenceTapCaptchaView(
                    challenge = challenge,
                    response = response,
                    enabled = cooldownSeconds <= 0,
                    onResponseChange = onResponseChange
                )
            }
        }

        if (failedAttempts > 0 && cooldownSeconds <= 0) {
            Text(
                text = "Incorrect. ${(CaptchaEngine.MAX_ATTEMPTS_BEFORE_ROTATE - failedAttempts).coerceAtLeast(1)} attempt(s) left before lock.",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF98A6B8)
            )
        }
    }
}

@Composable
private fun captchaFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Color(0xFF0C121B).copy(alpha = 0.90f),
    unfocusedContainerColor = Color(0xFF0C121B).copy(alpha = 0.90f),
    focusedBorderColor = LuminousCyan,
    unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
    focusedTextColor = Color(0xFFF5F7FA),
    unfocusedTextColor = Color(0xFFF5F7FA),
    focusedLabelColor = LuminousCyan,
    unfocusedLabelColor = Color(0xFF98A6B8),
    cursorColor = LuminousCyan
)

/**
 * Heavy adversarial Canvas renderer for both 7-char codes and multi-step math expressions.
 * Layers decoy micro-glyphs, wave mesh, cross-hatching, varied hollow/filled skew glyphs,
 * speckles, and overlapping Bezier curves in matching color tones.
 */
@Composable
private fun HardenedTextCaptchaCanvas(
    displayText: String,
    seed: Int,
    isWideFormula: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.shadow(6.dp, RoundedCornerShape(18.dp), ambientColor = Color.Black, spotColor = ElectricBlueDark.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF080F1A),
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(listOf(Color(0xFF5A9BFF).copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f)))
        )
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(if (isWideFormula) 88.dp else 84.dp)) {
            val rng = java.util.Random(seed.toLong())
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF0B1626), Color(0xFF13253D), Color(0xFF09121F)),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            )
            // Decoy faint background micro-characters to confuse OCR segmentation
            val nc = drawContext.canvas.nativeCanvas
            val decoyAlphabet = "ABCDEFGHJKMNPQRSTUVXYZ23456789+-×="
            repeat(14) {
                val dp = Paint().apply {
                    isAntiAlias = true
                    color = 0xFF6BA6FF.toInt()
                    alpha = 26 + rng.nextInt(22)
                    textSize = size.height * (0.20f + rng.nextFloat() * 0.18f)
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                }
                val dx = rng.nextFloat() * size.width
                val dy = size.height * (0.2f + rng.nextFloat() * 0.7f)
                nc.save()
                nc.rotate((rng.nextFloat() - 0.5f) * 90f, dx, dy)
                nc.drawText(decoyAlphabet[rng.nextInt(decoyAlphabet.length)].toString(), dx, dy, dp)
                nc.restore()
            }
            // Distorted sine wave mesh
            val wavePath = Path()
            val waveAmp = 6f + rng.nextFloat() * 6f
            val freq = 0.026f + rng.nextFloat() * 0.018f
            val phase = rng.nextFloat() * PI.toFloat() * 2f
            for (row in 1..5) {
                wavePath.reset()
                val baseY = size.height * (row / 6f)
                for (x in 0..size.width.toInt() step 8) {
                    val y = baseY + sin(x * freq + phase + row * 1.3f) * waveAmp
                    if (x == 0) wavePath.moveTo(x.toFloat(), y) else wavePath.lineTo(x.toFloat(), y)
                }
                drawPath(
                    path = wavePath,
                    color = Color(0xFF4A7FBF).copy(alpha = 0.30f),
                    style = Stroke(width = 1.6f)
                )
            }
            // Cross-hatch scratch lines
            repeat(9) {
                drawLine(
                    color = Color(0xFF72B7FF).copy(alpha = 0.18f + rng.nextFloat() * 0.22f),
                    start = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
                    end = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
                    strokeWidth = 1.3f + rng.nextFloat() * 1.6f
                )
            }

            // Target glyphs with stronger rotation, skew, varying baseline & fill/stroke mix
            val palette = listOf(0xFF8CC5FF, 0xFFF1F5F9, 0xFF63E6FF, 0xFFCBD5E1, 0xFF93C5FD)
            val charCount = displayText.length.coerceAtLeast(1)
            val padX = size.width * (if (isWideFormula) 0.06f else 0.06f)
            val usableW = size.width - padX * 2f
            val stepX = usableW / charCount
            val baseFontSize = if (isWideFormula) size.height * 0.36f else size.height * 0.46f

            displayText.forEachIndexed { idx, ch ->
                if (ch == ' ') return@forEachIndexed
                val useStroke = !isWideFormula && rng.nextFloat() < 0.34f
                val glyphColor = palette[rng.nextInt(palette.size)].toInt()
                val paint = Paint().apply {
                    isAntiAlias = true
                    color = glyphColor
                    textSize = baseFontSize * (0.85f + rng.nextFloat() * 0.28f)
                    textSkewX = (rng.nextFloat() - 0.5f) * (if (isWideFormula) 0.32f else 0.52f)
                    typeface = Typeface.create(
                        Typeface.MONOSPACE,
                        when (rng.nextInt(3)) {
                            0 -> Typeface.BOLD
                            1 -> Typeface.BOLD_ITALIC
                            else -> Typeface.ITALIC
                        }
                    )
                    if (useStroke) {
                        style = Paint.Style.STROKE
                        strokeWidth = 3.2f
                    }
                }
                val x = padX + stepX * idx + stepX * 0.12f + (rng.nextFloat() - 0.5f) * 5f
                val y = size.height * 0.63f + (rng.nextFloat() - 0.5f) * (if (isWideFormula) 12f else 22f)
                val angle = (rng.nextFloat() - 0.5f) * (if (isWideFormula) 22f else 44f)
                nc.save()
                nc.rotate(angle, x + stepX * 0.28f, y - baseFontSize * 0.25f)
                nc.drawText(ch.toString(), x, y, paint)
                nc.restore()
            }

            // Foreground Bezier occlusion arcs in glyph-matched blue tones
            repeat(4) {
                val p = AndroidPath()
                p.moveTo(0f, rng.nextFloat() * size.height)
                p.cubicTo(
                    size.width * 0.30f, rng.nextFloat() * size.height,
                    size.width * 0.70f, rng.nextFloat() * size.height,
                    size.width, rng.nextFloat() * size.height
                )
                val linePaint = Paint().apply {
                    isAntiAlias = true
                    style = Paint.Style.STROKE
                    strokeWidth = 2.0f + rng.nextFloat() * 1.4f
                    color = palette[rng.nextInt(palette.size)].toInt()
                    alpha = 110
                }
                nc.drawPath(p, linePaint)
            }
            // Foreground speckles
            repeat(70) {
                drawCircle(
                    color = if (it % 2 == 0) Color(0xFF7DD3FC).copy(alpha = 0.28f) else Color(0xFFE2E8F0).copy(alpha = 0.22f),
                    radius = rng.nextFloat() * 2.2f + 0.7f,
                    center = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height)
                )
            }
        }
    }
}

/**
 * 4x4 (16-tile) custom vector Canvas matrix. Zero icon-name semantics leaked to scrapers.
 */
@Composable
private fun OddGlyphMatrixCaptchaView(
    challenge: CaptchaChallenge.OddIcon,
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = challenge.prompt,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = Color(0xFF9EC5FF)
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in 0 until 4) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (col in 0 until 4) {
                        val idx = row * 4 + col
                        val isOdd = idx == challenge.oddTilePosition
                        val glyphId = if (isOdd) challenge.oddGlyphId else challenge.baseGlyphId
                        val jitter = challenge.tileJitters.getOrElse(idx) { 0f }
                        val angle = jitter + if (isOdd) challenge.oddRotationDeg else 0f
                        val isSelected = selectedIndex == idx
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) ElectricBlue.copy(alpha = 0.28f) else Color(0xFF0E1726),
                            border = BorderStroke(
                                width = if (isSelected) 1.4.dp else 0.9.dp,
                                color = if (isSelected) LuminousCyan.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.10f)
                            ),
                            shadowElevation = if (isSelected) 6.dp else 2.dp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = enabled) { onSelect(idx) }
                                .testTag("captcha_grid_tile_$idx")
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val tileSeed = challenge.nonce.toLong() + idx * 97L
                                drawTileNoise(tileSeed)
                                drawGeometricGlyph(
                                    glyphId = glyphId,
                                    angleDeg = angle,
                                    tint = if (isSelected) Color(0xFFEAF4FF) else Color(0xFFB4CBE8)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Ordered 3-glyph tap challenge rendered over a noisy 4x3 custom Canvas grid.
 */
@Composable
private fun SequenceTapCaptchaView(
    challenge: CaptchaChallenge.SequenceTap,
    response: CaptchaResponse,
    enabled: Boolean,
    onResponseChange: (CaptchaResponse) -> Unit
) {
    var lastTapMs by remember(challenge.nonce) { mutableLongStateOf(0L) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = challenge.prompt,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = Color(0xFF9EC5FF)
        )
        // Target sequence preview banner rendered on Canvas with adversarial noise
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF091220),
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(listOf(Color(0xFF5A9BFF).copy(alpha = 0.40f), Color.White.copy(alpha = 0.06f)))
            ),
            modifier = Modifier.fillMaxWidth().height(56.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                challenge.targetOrderIndices.forEachIndexed { orderIdx, tileIdx ->
                    val glyphId = challenge.tileGlyphIds[tileIdx]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = ElectricBlue.copy(alpha = 0.24f),
                            border = BorderStroke(0.75.dp, Color(0xFF7CB4FF).copy(alpha = 0.45f)),
                            modifier = Modifier.size(20.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${orderIdx + 1}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color(0xFFEAF3FF)
                                )
                            }
                        }
                        Box(modifier = Modifier.size(34.dp)) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawTileNoise(challenge.nonce.toLong() + orderIdx * 313L)
                                drawGeometricGlyph(
                                    glyphId = glyphId,
                                    angleDeg = (orderIdx - 1) * 14f,
                                    tint = Color(0xFFD6E6FB)
                                )
                            }
                        }
                    }
                    if (orderIdx < challenge.targetOrderIndices.lastIndex) {
                        Text("→", color = Color(0xFF607898), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // 4x3 tappable noisy grid
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in 0 until 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (col in 0 until 4) {
                        val idx = row * 4 + col
                        val glyphId = challenge.tileGlyphIds[idx]
                        val jitter = challenge.tileJitters.getOrElse(idx) { 0f }
                        val selOrder = response.sequenceIndices.indexOf(idx)
                        val isSelected = selOrder >= 0
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) ElectricBlue.copy(alpha = 0.30f) else Color(0xFF0E1726),
                            border = BorderStroke(
                                width = if (isSelected) 1.4.dp else 0.9.dp,
                                color = if (isSelected) LuminousCyan.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.10f)
                            ),
                            shadowElevation = if (isSelected) 6.dp else 2.dp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = enabled) {
                                    val now = System.currentTimeMillis()
                                    val curIds = response.sequenceIndices
                                    val curTs = response.sequenceTapTimestampsMs
                                    if (isSelected) {
                                        // Remove from tapped point onward so user can correct easily.
                                        onResponseChange(
                                            response.copy(
                                                sequenceIndices = curIds.take(selOrder),
                                                sequenceTapTimestampsMs = curTs.take(selOrder)
                                            )
                                        )
                                    } else if (curIds.size < 3) {
                                        lastTapMs = now
                                        onResponseChange(
                                            response.copy(
                                                sequenceIndices = curIds + idx,
                                                sequenceTapTimestampsMs = curTs + now
                                            )
                                        )
                                    }
                                }
                                .testTag("captcha_seq_tile_$idx")
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawTileNoise(challenge.nonce.toLong() + idx * 149L)
                                    drawGeometricGlyph(
                                        glyphId = glyphId,
                                        angleDeg = jitter,
                                        tint = if (isSelected) Color(0xFFEAF4FF) else Color(0xFFB4CBE8)
                                    )
                                }
                                if (isSelected) {
                                    Surface(
                                        shape = CircleShape,
                                        color = ElectricBlue,
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(18.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "${selOrder + 1}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawTileNoise(seed: Long) {
    val rng = java.util.Random(seed)
    repeat(3) {
        drawLine(
            color = Color(0xFF5A9BFF).copy(alpha = 0.10f + rng.nextFloat() * 0.10f),
            start = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
            end = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
            strokeWidth = 1.1f
        )
    }
    repeat(4) {
        drawCircle(
            color = Color.White.copy(alpha = 0.08f),
            radius = 1.1f + rng.nextFloat() * 1.1f,
            center = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height)
        )
    }
}

/**
 * Draws 12 distinct asymmetric geometric glyphs (so 90/135/180° rotations are always visually obvious).
 */
private fun DrawScope.drawGeometricGlyph(glyphId: Int, angleDeg: Float, tint: Color) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.30f
    val stroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    rotate(degrees = angleDeg, pivot = Offset(cx, cy)) {
        when (glyphId.mod(CaptchaEngine.GLYPH_POOL_COUNT)) {
            0 -> { // Upward arrow with crossbar
                val p = Path().apply {
                    moveTo(cx, cy - r); lineTo(cx, cy + r)
                    moveTo(cx - r * 0.65f, cy - r * 0.25f); lineTo(cx, cy - r); lineTo(cx + r * 0.65f, cy - r * 0.25f)
                }
                drawPath(p, tint, style = stroke)
            }
            1 -> { // Keyhole flag
                drawLine(tint, Offset(cx - r * 0.45f, cy + r), Offset(cx - r * 0.45f, cy - r), strokeWidth = stroke.width, cap = StrokeCap.Round)
                val p = Path().apply {
                    moveTo(cx - r * 0.45f, cy - r)
                    lineTo(cx + r * 0.75f, cy - r * 0.45f)
                    lineTo(cx - r * 0.45f, cy + r * 0.10f)
                }
                drawPath(p, tint, style = stroke)
            }
            2 -> { // Asymmetric crescent arc + dot
                drawArc(
                    color = tint,
                    startAngle = -45f,
                    sweepAngle = 220f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f),
                    style = stroke
                )
                drawCircle(tint, radius = r * 0.22f, center = Offset(cx + r * 0.45f, cy - r * 0.45f))
            }
            3 -> { // T-anchor bracket
                val p = Path().apply {
                    moveTo(cx - r * 0.8f, cy - r * 0.65f); lineTo(cx + r * 0.8f, cy - r * 0.65f)
                    moveTo(cx, cy - r * 0.65f); lineTo(cx, cy + r * 0.85f)
                    lineTo(cx + r * 0.45f, cy + r * 0.85f)
                }
                drawPath(p, tint, style = stroke)
            }
            4 -> { // Stepped lightning bolt
                val p = Path().apply {
                    moveTo(cx + r * 0.2f, cy - r)
                    lineTo(cx - r * 0.55f, cy + r * 0.05f)
                    lineTo(cx + r * 0.1f, cy + r * 0.05f)
                    lineTo(cx - r * 0.2f, cy + r)
                }
                drawPath(p, tint, style = stroke)
            }
            5 -> { // Directional triangle pointer
                val p = Path().apply {
                    moveTo(cx, cy - r)
                    lineTo(cx + r * 0.85f, cy + r * 0.75f)
                    lineTo(cx, cy + r * 0.35f)
                    lineTo(cx - r * 0.85f, cy + r * 0.75f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            6 -> { // L-frame with corner dot
                val p = Path().apply {
                    moveTo(cx - r * 0.65f, cy - r * 0.8f)
                    lineTo(cx - r * 0.65f, cy + r * 0.7f)
                    lineTo(cx + r * 0.8f, cy + r * 0.7f)
                }
                drawPath(p, tint, style = stroke)
                drawCircle(tint, radius = r * 0.24f, center = Offset(cx + r * 0.45f, cy - r * 0.35f))
            }
            7 -> { // Fork Y-branch
                val p = Path().apply {
                    moveTo(cx - r * 0.75f, cy - r * 0.8f); lineTo(cx, cy - r * 0.05f); lineTo(cx + r * 0.75f, cy - r * 0.8f)
                    moveTo(cx, cy - r * 0.05f); lineTo(cx, cy + r * 0.9f)
                }
                drawPath(p, tint, style = stroke)
            }
            8 -> { // Notched diamond
                val p = Path().apply {
                    moveTo(cx, cy - r)
                    lineTo(cx + r * 0.85f, cy)
                    lineTo(cx, cy + r)
                    lineTo(cx - r * 0.85f, cy)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(cx, cy - r), Offset(cx, cy), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            9 -> { // Semicircle dome + base stem
                drawArc(
                    color = tint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(cx - r * 0.85f, cy - r * 0.6f),
                    size = androidx.compose.ui.geometry.Size(r * 1.7f, r * 1.5f),
                    style = stroke
                )
                drawLine(tint, Offset(cx, cy + r * 0.2f), Offset(cx, cy + r * 0.95f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            10 -> { // Key-stem ring
                drawCircle(tint, radius = r * 0.42f, center = Offset(cx - r * 0.35f, cy - r * 0.3f), style = stroke)
                val p = Path().apply {
                    moveTo(cx, cy + r * 0.05f); lineTo(cx + r * 0.75f, cy + r * 0.8f)
                    moveTo(cx + r * 0.42f, cy + r * 0.48f); lineTo(cx + r * 0.75f, cy + r * 0.15f)
                }
                drawPath(p, tint, style = stroke)
            }
            else -> { // Offset 5-point-ish polygon chevron
                val pts = listOf(0f, 1.3f, 2.5f, 3.8f, 5.1f).map { a ->
                    Offset(cx + cos(a) * r * 0.9f, cy + sin(a) * r * 0.9f)
                }
                val p = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                }
                drawPath(p, tint, style = stroke)
                drawCircle(tint, radius = r * 0.18f, center = Offset(cx, cy))
            }
        }
    }
}
