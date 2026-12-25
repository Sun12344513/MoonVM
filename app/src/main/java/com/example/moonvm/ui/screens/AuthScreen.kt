package com.example.moonvm.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.moonvm.auth.AccountValidator
import com.example.moonvm.auth.AppAccountStore
import com.example.moonvm.auth.attemptAutoSignIn
import com.example.moonvm.auth.onGoogleSignInClicked
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.TerminalBackground
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay

private val AppleGlassSurface = Color(0xFF151C28).copy(alpha = 0.88f)
private val AppleInputFill = Color(0xFF0D131D).copy(alpha = 0.90f)
private val AppleBorderTop = Color.White.copy(alpha = 0.22f)
private val AppleBorderBottom = Color.White.copy(alpha = 0.05f)
private val AppleTextPrimary = Color(0xFFF5F7FA)
private val AppleTextSecondary = Color(0xFF98A6B8)

private enum class AuthStep {
    WELCOME,
    FORM,
    SIGN_UP_OTP,
    FORGOT_EMAIL,
    FORGOT_OTP,
    FORGOT_RESET,
    GOOGLE_USERNAME
}

@Composable
fun AuthScreen(
    accountStore: AppAccountStore,
    pendingGoogleUid: String? = null,
    pendingGoogleEmail: String? = null,
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    var step by remember(pendingGoogleUid) {
        mutableStateOf(if (!pendingGoogleUid.isNullOrBlank()) AuthStep.GOOGLE_USERNAME else AuthStep.WELCOME)
    }
    var isRegisterMode by remember { mutableStateOf(false) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Draft registration data held until OTP passes
    var draftUsername by remember { mutableStateOf("") }
    var draftEmail by remember { mutableStateOf("") }
    var draftPassword by remember { mutableStateOf("") }

    // OTP state shared by Sign Up & Forgot Recovery
    var otpCode by remember { mutableStateOf("") }
    var otpSecondsLeft by remember { mutableIntStateOf(0) }

    // Recovery target email
    var recoveryEmail by remember { mutableStateOf("") }

    // Pending Google user waiting for one-time username setup
    var googleUid by remember(pendingGoogleUid) { mutableStateOf(pendingGoogleUid.orEmpty()) }
    var googleEmail by remember(pendingGoogleEmail) { mutableStateOf(pendingGoogleEmail.orEmpty()) }

    LaunchedEffect(step, otpSecondsLeft) {
        if ((step == AuthStep.SIGN_UP_OTP || step == AuthStep.FORGOT_OTP) && otpSecondsLeft > 0) {
            delay(1000L)
            otpSecondsLeft -= 1
        }
    }

    LaunchedEffect(pendingGoogleUid) {
        if (pendingGoogleUid.isNullOrBlank()) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    val user = Firebase.auth.currentUser
                    if (user != null) {
                        val saved = accountStore.getGoogleUsername(user.uid)
                        if (!saved.isNullOrBlank()) {
                            onAuthSuccess()
                        } else {
                            googleUid = user.uid
                            googleEmail = user.email.orEmpty()
                            step = AuthStep.GOOGLE_USERNAME
                        }
                    } else {
                        onAuthSuccess()
                    }
                },
                onUnauthenticated = { },
                scope = scope
            )
        }
    }

    fun issueOtp() {
        otpCode = AccountValidator.generateVerificationCode()
        otpSecondsLeft = 120
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ElectricBlue.copy(alpha = 0.30f), Color.Transparent),
                        center = Offset(size.width * 0.18f, size.height * 0.14f),
                        radius = size.maxDimension * 0.65f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(LuminousCyan.copy(alpha = 0.20f), Color.Transparent),
                        center = Offset(size.width * 0.86f, size.height * 0.84f),
                        radius = size.maxDimension * 0.55f
                    )
                )
            }
    ) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                if (forward) {
                    (slideInHorizontally(spring(dampingRatio = 0.82f)) { it / 3 } +
                        scaleIn(spring(dampingRatio = 0.85f), initialScale = 0.96f) +
                        fadeIn()) togetherWith
                        (slideOutHorizontally(spring()) { -it / 4 } + fadeOut())
                } else {
                    (slideInHorizontally(spring(dampingRatio = 0.82f)) { -it / 3 } +
                        fadeIn()) togetherWith
                        (slideOutHorizontally(spring()) { it / 4 } + fadeOut())
                }
            },
            label = "auth_step_transition"
        ) { currentStep ->
            when (currentStep) {
                AuthStep.WELCOME -> AuthWelcomeCardView(
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onGoogleSignIn = {
                        isLoading = true
                        errorMessage = null
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onAuthSuccess = {
                                isLoading = false
                                val user = Firebase.auth.currentUser
                                if (user != null) {
                                    val savedUser = accountStore.getGoogleUsername(user.uid)
                                    if (!savedUser.isNullOrBlank()) {
                                        onAuthSuccess()
                                    } else {
                                        googleUid = user.uid
                                        googleEmail = user.email.orEmpty()
                                        step = AuthStep.GOOGLE_USERNAME
                                    }
                                } else {
                                    onAuthSuccess()
                                }
                            },
                            onAuthError = { msg ->
                                isLoading = false
                                errorMessage = msg
                            },
                            scope = scope,
                            onAuthCancelled = { isLoading = false }
                        )
                    },
                    onOpenEmailAuth = {
                        errorMessage = null
                        isRegisterMode = false
                        step = AuthStep.FORM
                    }
                )

                AuthStep.FORM -> AuthFormScreen(
                    isRegisterMode = isRegisterMode,
                    onToggleMode = { isRegisterMode = it },
                    onBack = { step = AuthStep.WELCOME },
                    onForgot = { step = AuthStep.FORGOT_EMAIL },
                    onSignIn = { identifier, password ->
                        accountStore.signIn(identifier, password)
                            .onSuccess { onAuthSuccess() }
                            .map { }
                    },
                    onRequestSignUpOtp = { username, email, password ->
                        val err = accountStore.validateRegistrationDraft(username, email, password)
                        if (err != null) {
                            err
                        } else {
                            draftUsername = username.trim()
                            draftEmail = email.trim()
                            draftPassword = password
                            issueOtp()
                            step = AuthStep.SIGN_UP_OTP
                            null
                        }
                    }
                )

                AuthStep.SIGN_UP_OTP -> OtpVerificationScreen(
                    title = "Verify OTP",
                    subtitle = "Enter the 6-digit code to create @$draftUsername ($draftEmail).",
                    otpCode = otpCode,
                    secondsLeft = otpSecondsLeft,
                    onBack = { step = AuthStep.FORM },
                    onResend = { issueOtp() },
                    onVerified = {
                        val res = accountStore.registerAfterOtp(draftUsername, draftEmail, draftPassword)
                        if (res.isSuccess) {
                            onAuthSuccess()
                            null
                        } else {
                            res.exceptionOrNull()?.message ?: "Could not create account."
                        }
                    }
                )

                AuthStep.FORGOT_EMAIL -> ForgotEmailScreen(
                    onBack = { step = AuthStep.FORM },
                    onSendOtp = { email ->
                        val acc = accountStore.findByEmail(email)
                        when {
                            acc == null -> "No account found with this email."
                            acc.provider == com.example.moonvm.auth.AppAuthProvider.GOOGLE ->
                                "This email uses Sign in with Google."
                            else -> {
                                recoveryEmail = acc.email
                                issueOtp()
                                step = AuthStep.FORGOT_OTP
                                null
                            }
                        }
                    }
                )

                AuthStep.FORGOT_OTP -> OtpVerificationScreen(
                    title = "Recovery OTP",
                    subtitle = "Verify the 6-digit code for $recoveryEmail to reset your account.",
                    otpCode = otpCode,
                    secondsLeft = otpSecondsLeft,
                    onBack = { step = AuthStep.FORGOT_EMAIL },
                    onResend = { issueOtp() },
                    onVerified = {
                        step = AuthStep.FORGOT_RESET
                        null
                    }
                )

                AuthStep.FORGOT_RESET -> ForgotResetScreen(
                    currentUsername = accountStore.findByEmail(recoveryEmail)?.username.orEmpty(),
                    onBack = { step = AuthStep.FORGOT_EMAIL },
                    onConfirmReset = { newUsername, newPassword ->
                        val res = accountStore.recoverAndReset(recoveryEmail, newUsername, newPassword)
                        if (res.isSuccess) {
                            onAuthSuccess()
                            null
                        } else {
                            res.exceptionOrNull()?.message ?: "Reset failed."
                        }
                    }
                )

                AuthStep.GOOGLE_USERNAME -> GoogleChooseUsernameScreen(
                    email = googleEmail,
                    onSaveUsername = { username ->
                        val uid = googleUid.ifBlank { Firebase.auth.currentUser?.uid.orEmpty() }
                        val email = googleEmail.ifBlank { Firebase.auth.currentUser?.email.orEmpty() }
                        val res = accountStore.saveGoogleUsername(uid, email, username)
                        if (res.isSuccess) {
                            onAuthSuccess()
                            null
                        } else {
                            res.exceptionOrNull()?.message ?: "Could not save username."
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun appleFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = AppleInputFill,
    unfocusedContainerColor = AppleInputFill,
    focusedBorderColor = LuminousCyan.copy(alpha = 0.85f),
    unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
    focusedTextColor = AppleTextPrimary,
    unfocusedTextColor = AppleTextPrimary,
    focusedLabelColor = LuminousCyan,
    unfocusedLabelColor = AppleTextSecondary
)

@Composable
private fun AppleCardShell(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth(),
        shape = RoundedCornerShape(30.dp),
        color = AppleGlassSurface,
        shadowElevation = 28.dp,
        tonalElevation = 8.dp,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(listOf(AppleBorderTop, AppleBorderBottom))
        )
    ) {
        content()
    }
}

@Composable
private fun AuthTopBackButton(onBack: () -> Unit) {
    Surface(
        onClick = onBack,
        shape = CircleShape,
        color = AppleGlassSurface,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, Brush.verticalGradient(listOf(AppleBorderTop, AppleBorderBottom))),
        modifier = Modifier
            .height(48.dp)
            .testTag("auth_back_button")
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBackIos,
                contentDescription = "Back",
                tint = AppleTextPrimary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Back",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = AppleTextPrimary
            )
        }
    }
}

@Composable
private fun AuthErrorBox(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = StatusErrorContainer,
        border = BorderStroke(1.dp, StatusError.copy(alpha = 0.4f))
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = StatusError,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(11.dp)
        )
    }
}

@Composable
private fun AuthWelcomeCardView(
    isLoading: Boolean,
    errorMessage: String?,
    onGoogleSignIn: () -> Unit,
    onOpenEmailAuth: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        AppleCardShell {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 26.dp, vertical = 34.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFF0E1520),
                    shadowElevation = 16.dp,
                    border = BorderStroke(1.dp, Brush.verticalGradient(listOf(AppleBorderTop, AppleBorderBottom))),
                    modifier = Modifier.size(88.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.moonvm_icon_fg),
                        contentDescription = "MoonVM Logo",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                            .clip(RoundedCornerShape(18.dp)),
                        contentScale = ContentScale.Crop
                    )
                }

                Spacer(Modifier.height(22.dp))
                Text(
                    text = "MoonVM",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp
                    ),
                    color = AppleTextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Your Virtual Computer",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AppleTextSecondary
                )

                Spacer(Modifier.height(30.dp))
                if (errorMessage != null) {
                    AuthErrorBox(errorMessage)
                    Spacer(Modifier.height(14.dp))
                }

                Button(
                    onClick = onGoogleSignIn,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(16.dp),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 8.dp, pressedElevation = 2.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0E131B)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("google_sign_in_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = Color(0xFF0E131B), strokeWidth = 2.5.dp)
                    } else {
                        Text(
                            text = "Sign in with Google",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(modifier = Modifier.weight(1f), color = Color.White.copy(alpha = 0.1f))
                    Text("or", style = MaterialTheme.typography.labelSmall, color = AppleTextSecondary)
                    HorizontalDivider(modifier = Modifier.weight(1f), color = Color.White.copy(alpha = 0.1f))
                }
                Spacer(Modifier.height(14.dp))

                Surface(
                    onClick = onOpenEmailAuth,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF1F2A3C),
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, Brush.verticalGradient(listOf(AppleBorderTop, AppleBorderBottom))),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("auth_email_sign_in_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Sign In / Register App Account",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = AppleTextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthFormScreen(
    isRegisterMode: Boolean,
    onToggleMode: (Boolean) -> Unit,
    onBack: () -> Unit,
    onForgot: () -> Unit,
    onSignIn: (identifier: String, password: String) -> Result<Unit>,
    onRequestSignUpOtp: (username: String, email: String, password: String) -> String?
) {
    BackHandler(onBack = onBack)

    var identifier by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        AuthTopBackButton(onBack)
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AppleCardShell {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (isRegisterMode) "Sign Up" else "Sign In",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = AppleTextPrimary
                    )

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF0C121B),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SegmentPill("Sign In", !isRegisterMode, { onToggleMode(false); errMsg = null }, Modifier.weight(1f))
                            SegmentPill("Sign Up", isRegisterMode, { onToggleMode(true); errMsg = null }, Modifier.weight(1f))
                        }
                    }

                    val colors = appleFieldColors()

                    if (isRegisterMode) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it.take(20); errMsg = null },
                            label = { Text("Username") },
                            leadingIcon = { Icon(Icons.Outlined.AlternateEmail, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = colors,
                            modifier = Modifier.fillMaxWidth().testTag("app_auth_username")
                        )
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it.trim(); errMsg = null },
                            label = { Text("Email") },
                            leadingIcon = { Icon(Icons.Outlined.Email, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = colors,
                            modifier = Modifier.fillMaxWidth().testTag("app_auth_email")
                        )
                    } else {
                        OutlinedTextField(
                            value = identifier,
                            onValueChange = { identifier = it.trim(); errMsg = null },
                            label = { Text("Email or Username") },
                            leadingIcon = { Icon(Icons.Outlined.Person, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = colors,
                            modifier = Modifier.fillMaxWidth().testTag("app_auth_identifier")
                        )
                    }

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; errMsg = null },
                        label = { Text("Password") },
                        leadingIcon = { Icon(Icons.Outlined.Lock, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password",
                                    tint = AppleTextSecondary
                                )
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = colors,
                        modifier = Modifier.fillMaxWidth().testTag("app_auth_password")
                    )

                    if (isRegisterMode) {
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it; errMsg = null },
                            label = { Text("Confirm Password") },
                            leadingIcon = { Icon(Icons.Outlined.Lock, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = colors,
                            modifier = Modifier.fillMaxWidth().testTag("app_auth_confirm_password")
                        )
                    }

                    if (errMsg != null) AuthErrorBox(errMsg.orEmpty())

                    Button(
                        shape = RoundedCornerShape(16.dp),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 10.dp, pressedElevation = 2.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(54.dp).testTag("app_auth_submit"),
                        onClick = {
                            if (isRegisterMode) {
                                if (password != confirmPassword) {
                                    errMsg = "Passwords do not match."
                                } else {
                                    errMsg = onRequestSignUpOtp(username, email, password)
                                }
                            } else {
                                onSignIn(identifier, password).onFailure { err ->
                                    errMsg = err.message ?: "Sign in failed."
                                }
                            }
                        }
                    ) {
                        Text(
                            text = if (isRegisterMode) "Next: Verify OTP" else "Sign In",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }

                    if (!isRegisterMode) {
                        TextButton(
                            onClick = onForgot,
                            modifier = Modifier.height(48.dp).testTag("auth_forgot_button")
                        ) {
                            Text("Forgot account or password?", color = LuminousCyan)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OtpVerificationScreen(
    title: String,
    subtitle: String,
    otpCode: String,
    secondsLeft: Int,
    onBack: () -> Unit,
    onResend: () -> Unit,
    onVerified: () -> String?
) {
    BackHandler(onBack = onBack)

    var codeInput by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        AuthTopBackButton(onBack)
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AppleCardShell {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = LuminousCyan, modifier = Modifier.size(40.dp))
                    Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = AppleTextPrimary)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AppleTextSecondary, textAlign = TextAlign.Center)

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = TerminalBackground,
                        shadowElevation = 8.dp,
                        border = BorderStroke(1.dp, LuminousCyan.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 14.dp, horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("ON-DEVICE OTP CODE", style = MaterialTheme.typography.labelSmall, color = AppleTextSecondary)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = otpCode,
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 6.sp
                                ),
                                color = LuminousCyan
                            )
                            Text(
                                text = if (secondsLeft > 0) "Expires in ${secondsLeft}s" else "Expired — tap Resend",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (secondsLeft > 0) StatusRunning else StatusError
                            )
                        }
                    }

                    Text(
                        "MoonVM has no external mail server, so your one-time code is generated securely on this device.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AppleTextSecondary,
                        textAlign = TextAlign.Center
                    )

                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.filter(Char::isDigit).take(6); errMsg = null },
                        label = { Text("6-Digit OTP") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = appleFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("auth_otp_input")
                    )

                    if (errMsg != null) AuthErrorBox(errMsg.orEmpty())

                    Button(
                        shape = RoundedCornerShape(16.dp),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(54.dp).testTag("auth_otp_verify_button"),
                        onClick = {
                            when {
                                secondsLeft <= 0 -> errMsg = "OTP expired. Tap Resend Code."
                                codeInput.trim() != otpCode -> errMsg = "Incorrect 6-digit OTP code."
                                else -> errMsg = onVerified()
                            }
                        }
                    ) {
                        Text("Verify OTP", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }

                    TextButton(
                        onClick = {
                            codeInput = ""
                            errMsg = null
                            onResend()
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp), tint = LuminousCyan)
                        Spacer(Modifier.width(4.dp))
                        Text("Resend Code", color = LuminousCyan)
                    }
                }
            }
        }
    }
}

@Composable
private fun ForgotEmailScreen(
    onBack: () -> Unit,
    onSendOtp: (String) -> String?
) {
    BackHandler(onBack = onBack)

    var email by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        AuthTopBackButton(onBack)
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AppleCardShell {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("Recover Account", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = AppleTextPrimary)
                    Text(
                        "Enter the email registered to your account to receive an OTP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppleTextSecondary,
                        textAlign = TextAlign.Center
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.trim(); errMsg = null },
                        label = { Text("Email") },
                        leadingIcon = { Icon(Icons.Outlined.Email, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = appleFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("forgot_email_input")
                    )
                    if (errMsg != null) AuthErrorBox(errMsg.orEmpty())
                    Button(
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(54.dp).testTag("forgot_send_otp_button"),
                        onClick = {
                            errMsg = AccountValidator.validateEmail(email) ?: onSendOtp(email)
                        }
                    ) {
                        Text("Send OTP", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }
    }
}

@Composable
private fun ForgotResetScreen(
    currentUsername: String,
    onBack: () -> Unit,
    onConfirmReset: (newUsername: String?, newPassword: String) -> String?
) {
    BackHandler(onBack = onBack)

    var newUsername by remember(currentUsername) { mutableStateOf(currentUsername) }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        AuthTopBackButton(onBack)
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AppleCardShell {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Reset Account", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = AppleTextPrimary)
                    Text(
                        "OTP verified! Update your username or set a new password.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusRunning,
                        textAlign = TextAlign.Center
                    )
                    OutlinedTextField(
                        value = newUsername,
                        onValueChange = { newUsername = it.take(20); errMsg = null },
                        label = { Text("Username") },
                        leadingIcon = { Icon(Icons.Outlined.AlternateEmail, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = appleFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("reset_username_input")
                    )
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it; errMsg = null },
                        label = { Text("New Password") },
                        leadingIcon = { Icon(Icons.Outlined.Lock, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password",
                                    tint = AppleTextSecondary
                                )
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = appleFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("reset_password_input")
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it; errMsg = null },
                        label = { Text("Confirm New Password") },
                        leadingIcon = { Icon(Icons.Outlined.Lock, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = appleFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errMsg != null) AuthErrorBox(errMsg.orEmpty())
                    Button(
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(54.dp).testTag("reset_submit_button"),
                        onClick = {
                            if (newPassword != confirmPassword) {
                                errMsg = "Passwords do not match."
                            } else {
                                errMsg = onConfirmReset(newUsername, newPassword)
                            }
                        }
                    ) {
                        Text("Save & Sign In", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }
    }
}

@Composable
private fun GoogleChooseUsernameScreen(
    email: String,
    onSaveUsername: (String) -> String?
) {
    var username by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        AppleCardShell {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 30.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Choose Username", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = AppleTextPrimary)
                Text(
                    "Set a username for $email. You will only be asked once.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppleTextSecondary,
                    textAlign = TextAlign.Center
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it.take(20); errMsg = null },
                    label = { Text("Username") },
                    leadingIcon = { Icon(Icons.Outlined.AlternateEmail, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = appleFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("google_username_input")
                )
                if (errMsg != null) AuthErrorBox(errMsg.orEmpty())
                Button(
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(54.dp).testTag("google_username_save_button"),
                    onClick = {
                        val check = AccountValidator.validateUsername(username)
                        errMsg = if (!check.valid) check.error else onSaveUsername(username)
                    }
                ) {
                    Text("Continue", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}

@Composable
private fun SegmentPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color(0xFF233045) else Color.Transparent,
        shadowElevation = if (selected) 6.dp else 0.dp,
        border = if (selected) BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)) else null,
        modifier = modifier.height(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (selected) AppleTextPrimary else AppleTextSecondary
            )
        }
    }
}

@Composable
fun AppEmailAuthDialog(
    onDismiss: () -> Unit,
    onAuthenticated: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { AppAccountStore(context.applicationContext) }
    var isRegisterMode by remember { mutableStateOf(false) }
    var identifier by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        containerColor = Color(0xFF151C28),
        title = { Text(if (isRegisterMode) "Sign Up" else "Sign In", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF0C121B), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SegmentPill("Sign In", !isRegisterMode, { isRegisterMode = false; errMsg = null }, Modifier.weight(1f))
                        SegmentPill("Sign Up", isRegisterMode, { isRegisterMode = true; errMsg = null }, Modifier.weight(1f))
                    }
                }
                if (isRegisterMode) {
                    OutlinedTextField(value = username, onValueChange = { username = it.take(20) }, label = { Text("Username") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                    OutlinedTextField(value = email, onValueChange = { email = it.trim() }, label = { Text("Email") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                } else {
                    OutlinedTextField(value = identifier, onValueChange = { identifier = it.trim() }, label = { Text("Email or Username") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                }
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, shape = RoundedCornerShape(14.dp))
                if (errMsg != null) Text(errMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = StatusError)
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                modifier = Modifier.height(48.dp),
                onClick = {
                    val res = if (isRegisterMode) {
                        store.registerAfterOtp(username, email, password)
                    } else {
                        store.signIn(identifier, password)
                    }
                    res.onSuccess { onAuthenticated() }
                        .onFailure { errMsg = it.message }
                }
            ) { Text(if (isRegisterMode) "Create Account" else "Sign In") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) { Text("Cancel") }
        }
    )
}
