package com.example.moonvm.ui.screens

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VerifiedUser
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.moonvm.auth.AccountValidator
import com.example.moonvm.auth.LocalAccount
import com.example.moonvm.auth.MoonVmAccountRole
import com.example.moonvm.ui.components.StatusPill
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.random.Random

@Composable
fun CreateAccountDialog(
    onDismiss: () -> Unit,
    onCreate: (username: String, email: String, password: String, role: MoonVmAccountRole) -> Result<LocalAccount>,
    onSuccess: (LocalAccount) -> Unit = {}
) {
    var step by remember { mutableIntStateOf(0) } // 0 = Details & CAPTCHA, 1 = 6-digit anti-bot code
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(MoonVmAccountRole.USER) }

    var captchaText by remember { mutableStateOf(AccountValidator.generateCaptcha()) }
    var captchaInput by remember { mutableStateOf("") }

    var verificationCode by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var codeSecondsLeft by remember { mutableIntStateOf(0) }

    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(step, codeSecondsLeft) {
        if (step == 1 && codeSecondsLeft > 0) {
            delay(1000L)
            codeSecondsLeft -= 1
        }
    }

    val usernameCheck = remember(username) { AccountValidator.validateUsername(username) }
    val emailErr = remember(email) { if (email.isBlank()) null else AccountValidator.validateEmail(email) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (step == 0) Icons.Outlined.PersonAdd else Icons.Outlined.VerifiedUser,
                    contentDescription = null,
                    tint = LuminousCyan
                )
                Text(if (step == 0) "Create VM Account" else "Verify VM Account Code")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (step == 0) {
                    Text(
                        "Creates a guest OS account inside your Virtual Machine (NOT an app login account).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        "VM Account Role",
                        style = MaterialTheme.typography.labelMedium,
                        color = LuminousCyan
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MoonVmAccountRole.entries.forEach { r ->
                            FilterChip(
                                selected = role == r,
                                onClick = { role = r },
                                label = { Text(r.label) }
                            )
                        }
                    }
                    Text(role.description, style = MaterialTheme.typography.labelSmall, color = TextMuted)

                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it.take(20)
                            errorMsg = null
                        },
                        label = { Text("Username (3–20 chars)") },
                        placeholder = { Text("e.g. moon_vn or Moon_VN") },
                        isError = username.isNotBlank() && !usernameCheck.valid,
                        supportingText = {
                            Text(
                                if (username.isNotBlank() && !usernameCheck.valid) usernameCheck.error.orEmpty()
                                else "A-Z, a-z, 0-9, max 1 '_' inside (no _abc, abc_, a_b_c)",
                                color = if (username.isNotBlank() && !usernameCheck.valid) StatusError else TextMuted
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_account_username")
                    )

                    OutlinedTextField(
                        value = email,
                        onValueChange = {
                            email = it.trim()
                            errorMsg = null
                        },
                        label = { Text("Email") },
                        placeholder = { Text("you@example.com") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        isError = emailErr != null,
                        supportingText = emailErr?.let { err -> { Text(err, color = StatusError) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_account_email")
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; errorMsg = null },
                        label = { Text("Password (min 6 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_account_password")
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it; errorMsg = null },
                        label = { Text("Confirm Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(2.dp))
                    Text("Anti-Bot CAPTCHA Check", style = MaterialTheme.typography.labelMedium, color = LuminousCyan)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CaptchaCanvas(
                            code = captchaText,
                            modifier = Modifier.weight(1f).height(52.dp)
                        )
                        IconButton(onClick = {
                            captchaText = AccountValidator.generateCaptcha()
                            captchaInput = ""
                        }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh CAPTCHA", tint = LuminousCyan)
                        }
                    }
                    OutlinedTextField(
                        value = captchaInput,
                        onValueChange = { captchaInput = it.uppercase().take(6); errorMsg = null },
                        label = { Text("Type the 6 characters above") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_account_captcha")
                    )
                } else {
                    Text(
                        "Enter the 6-digit verification code to create VM account '$username' ($email, role: ${role.label}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = TerminalBackground,
                        border = BorderStroke(1.dp, LuminousCyan.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "OFFLINE VERIFICATION CODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                verificationCode,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = LuminousCyan
                            )
                            Text(
                                if (codeSecondsLeft > 0) "Expires in ${codeSecondsLeft}s" else "Code expired — tap Resend",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (codeSecondsLeft > 0) StatusRunning else StatusError
                            )
                        }
                    }
                    Text(
                        "Note: MoonVM runs offline-first without an external mail server, so this one-time code is issued locally after CAPTCHA verification.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.filter(Char::isDigit).take(6); errorMsg = null },
                        label = { Text("6-Digit Code") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_account_otp")
                    )
                    TextButton(
                        onClick = {
                            verificationCode = AccountValidator.generateVerificationCode()
                            codeSecondsLeft = 120
                            codeInput = ""
                            errorMsg = null
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Resend New Code", color = LuminousCyan)
                    }
                }

                if (errorMsg != null) {
                    Text(errorMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = StatusError)
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                modifier = Modifier.height(48.dp).testTag("create_account_submit"),
                onClick = {
                    if (step == 0) {
                        val uCheck = AccountValidator.validateUsername(username)
                        if (!uCheck.valid) {
                            errorMsg = uCheck.error
                            return@Button
                        }
                        val eCheck = AccountValidator.validateEmail(email)
                        if (eCheck != null) {
                            errorMsg = eCheck
                            return@Button
                        }
                        if (password.length < 6) {
                            errorMsg = "Password must be at least 6 characters"
                            return@Button
                        }
                        if (password != confirmPassword) {
                            errorMsg = "Passwords do not match"
                            return@Button
                        }
                        if (!captchaInput.trim().equals(captchaText, ignoreCase = true)) {
                            errorMsg = "CAPTCHA does not match. Try again."
                            captchaText = AccountValidator.generateCaptcha()
                            captchaInput = ""
                            return@Button
                        }
                        verificationCode = AccountValidator.generateVerificationCode()
                        codeSecondsLeft = 120
                        codeInput = ""
                        errorMsg = null
                        step = 1
                    } else {
                        if (codeSecondsLeft <= 0) {
                            errorMsg = "Verification code expired. Tap Resend New Code."
                            return@Button
                        }
                        if (codeInput.trim() != verificationCode) {
                            errorMsg = "Incorrect 6-digit verification code."
                            return@Button
                        }
                        onCreate(username.trim(), email.trim(), password, role)
                            .onSuccess { acc ->
                                onSuccess(acc)
                                onDismiss()
                            }
                            .onFailure { err ->
                                errorMsg = err.message ?: "Failed to create account"
                            }
                    }
                }
            ) {
                Text(if (step == 0) "Next: Verify Code" else "Verify & Create")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (step == 1) {
                        step = 0
                        errorMsg = null
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.height(48.dp)
            ) {
                Text(if (step == 1) "Back" else "Cancel")
            }
        }
    )
}

@Composable
private fun CaptchaCanvas(code: String, modifier: Modifier = Modifier) {
    val seed = remember(code) { code.hashCode() }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = Color(0xFF101925),
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(52.dp)) {
            val rng = Random(seed)
            repeat(6) {
                drawLine(
                    color = Color(0xFF2E4D6B).copy(alpha = 0.7f),
                    start = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
                    end = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
                    strokeWidth = 2f
                )
            }
            repeat(24) {
                drawCircle(
                    color = Color(0xFF4CC9F0).copy(alpha = 0.35f),
                    radius = rng.nextFloat() * 3f + 1f,
                    center = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height)
                )
            }
            val paint = Paint().apply {
                isAntiAlias = true
                textSize = size.height * 0.56f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            val stepX = size.width / (code.length + 1).coerceAtLeast(1)
            val palette = listOf(0xFF63E6FF, 0xFFF2F5F9, 0xFFFFC857, 0xFF8BE9FD, 0xFF9BF6FF)
            code.forEachIndexed { idx, ch ->
                paint.color = palette[rng.nextInt(palette.size)].toInt()
                val x = stepX * (idx + 0.6f)
                val y = size.height * 0.68f + (rng.nextFloat() - 0.5f) * 10f
                val angle = (rng.nextFloat() - 0.5f) * 28f
                val nc = drawContext.canvas.nativeCanvas
                nc.save()
                nc.rotate(angle, x, y)
                nc.drawText(ch.toString(), x, y, paint)
                nc.restore()
            }
        }
    }
}

@Composable
fun LocalAccountRow(
    account: LocalAccount,
    isActive: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val roleColor = when (account.role) {
        MoonVmAccountRole.ROOT -> StatusError
        MoonVmAccountRole.ADMINISTRATOR -> StatusWarning
        MoonVmAccountRole.USER -> StatusRunning
    }
    val roleBg = when (account.role) {
        MoonVmAccountRole.ROOT -> StatusErrorContainer
        MoonVmAccountRole.ADMINISTRATOR -> StatusWarningContainer
        MoonVmAccountRole.USER -> StatusRunningContainer
    }
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(10.dp),
        color = if (isActive) ElectricBlue.copy(alpha = 0.14f) else TerminalBackground,
        border = BorderStroke(1.dp, if (isActive) LuminousCyan else GlassBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    when (account.role) {
                        MoonVmAccountRole.ROOT -> Icons.Outlined.Security
                        MoonVmAccountRole.ADMINISTRATOR -> Icons.Outlined.AdminPanelSettings
                        MoonVmAccountRole.USER -> Icons.Outlined.CheckCircleOutline
                    },
                    contentDescription = null,
                    tint = roleColor,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(account.username, style = MaterialTheme.typography.titleSmall)
                        StatusPill(account.role.cliName.uppercase(), roleColor, roleBg)
                    }
                    Text(account.email, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete account ${account.username}", tint = StatusError)
            }
        }
    }
}
