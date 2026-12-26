package com.example.moonvm.ui.screens

import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Shield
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay

private val AppleGlassSurface = Color(0xFF161D2A).copy(alpha = 0.84f)
private val AppleInputFill = Color(0xFF0C121B).copy(alpha = 0.90f)
private val AppleBorderTop = Color.White.copy(alpha = 0.28f)
private val AppleBorderBottom = Color.White.copy(alpha = 0.06f)
private val AppleTextPrimary = Color(0xFFF5F7FA)
private val AppleTextSecondary = Color(0xFF98A6B8)

private enum class AuthStep {
    WELCOME,
    LOCAL_FORM,
    GOOGLE_USERNAME
}

@Composable
private fun Modifier.applePressScale(interactionSource: MutableInteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
        label = "apple_press_scale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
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

    var googleUid by remember(pendingGoogleUid) { mutableStateOf(pendingGoogleUid.orEmpty()) }
    var googleEmail by remember(pendingGoogleEmail) { mutableStateOf(pendingGoogleEmail.orEmpty()) }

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ElectricBlue.copy(alpha = 0.34f), Color.Transparent),
                        center = Offset(size.width * 0.14f, size.height * 0.12f),
                        radius = size.maxDimension * 0.68f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(LuminousCyan.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.86f),
                        radius = size.maxDimension * 0.56f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF6366F1).copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.82f, size.height * 0.18f),
                        radius = size.maxDimension * 0.42f
                    )
                )
            }
    ) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                val springSpec = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
                if (forward) {
                    (slideInHorizontally(springSpec) { it / 3 } +
                        scaleIn(spring(dampingRatio = 0.85f), initialScale = 0.94f) +
                        fadeIn(spring())) togetherWith
                        (slideOutHorizontally(springSpec) { -it / 4 } +
                            scaleOut(spring(), targetScale = 0.96f) +
                            fadeOut(spring()))
                } else {
                    (slideInHorizontally(springSpec) { -it / 3 } +
                        scaleIn(spring(dampingRatio = 0.85f), initialScale = 0.94f) +
                        fadeIn(spring())) togetherWith
                        (slideOutHorizontally(springSpec) { it / 4 } +
                            scaleOut(spring(), targetScale = 0.96f) +
                            fadeOut(spring()))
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
                    onOpenLocalAuth = {
                        errorMessage = null
                        isRegisterMode = false
                        step = AuthStep.LOCAL_FORM
                    }
                )

                AuthStep.LOCAL_FORM -> LocalAccountFormScreen(
                    isRegisterMode = isRegisterMode,
                    onToggleMode = { isRegisterMode = it },
                    onBack = { step = AuthStep.WELCOME },
                    onSignIn = { identifier, password ->
                        accountStore.signInLocal(identifier, password)
                            .onSuccess { onAuthSuccess() }
                            .map { }
                    },
                    onRegister = { username, email, password ->
                        accountStore.registerLocal(username, email, password)
                            .onSuccess { onAuthSuccess() }
                            .map { }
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
    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
    focusedTextColor = AppleTextPrimary,
    unfocusedTextColor = AppleTextPrimary,
    focusedLabelColor = LuminousCyan,
    unfocusedLabelColor = AppleTextSecondary,
    cursorColor = LuminousCyan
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
        shape = RoundedCornerShape(32.dp),
        color = AppleGlassSurface,
        shadowElevation = 32.dp,
        tonalElevation = 10.dp,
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
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onBack,
        interactionSource = interaction,
        shape = CircleShape,
        color = AppleGlassSurface,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, Brush.verticalGradient(listOf(AppleBorderTop, AppleBorderBottom))),
        modifier = Modifier
            .height(48.dp)
            .applePressScale(interaction)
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
        border = BorderStroke(1.dp, StatusError.copy(alpha = 0.45f))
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
    onOpenLocalAuth: () -> Unit
) {
    val googleInteraction = remember { MutableInteractionSource() }
    val localInteraction = remember { MutableInteractionSource() }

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
                    .padding(horizontal = 26.dp, vertical = 38.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Color(0xFF0E1520),
                    shadowElevation = 20.dp,
                    border = BorderStroke(1.dp, Brush.verticalGradient(listOf(AppleBorderTop, AppleBorderBottom))),
                    modifier = Modifier.size(90.dp)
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
                        letterSpacing = (-0.6).sp
                    ),
                    color = AppleTextPrimary
                )

                Spacer(Modifier.height(30.dp))
                if (errorMessage != null) {
                    AuthErrorBox(errorMessage)
                    Spacer(Modifier.height(14.dp))
                }

                Button(
                    onClick = onGoogleSignIn,
                    enabled = !isLoading,
                    interactionSource = googleInteraction,
                    shape = RoundedCornerShape(18.dp),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 10.dp, pressedElevation = 2.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0E131B)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .applePressScale(googleInteraction)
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

                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(modifier = Modifier.weight(1f), color = Color.White.copy(alpha = 0.12f))
                    Text("or", style = MaterialTheme.typography.labelSmall, color = AppleTextSecondary)
                    HorizontalDivider(modifier = Modifier.weight(1f), color = Color.White.copy(alpha = 0.12f))
                }
                Spacer(Modifier.height(18.dp))

                Surface(
                    onClick = onOpenLocalAuth,
                    enabled = !isLoading,
                    interactionSource = localInteraction,
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF1F2B3E),
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, Brush.verticalGradient(listOf(AppleBorderTop, AppleBorderBottom))),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .applePressScale(localInteraction)
                        .testTag("auth_email_sign_in_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Sign In / Register",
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
private fun AppleSlidingSegmentedControl(
    leftLabel: String,
    rightLabel: String,
    isRightSelected: Boolean,
    onSelectRight: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF0A1018).copy(alpha = 0.92f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
        ) {
            val pillWidth = maxWidth / 2
            val pillOffset by animateDpAsState(
                targetValue = if (isRightSelected) pillWidth else 0.dp,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                label = "segment_slide"
            )
            // Sliding frosted indicator pill
            Surface(
                modifier = Modifier
                    .offset(x = pillOffset)
                    .width(pillWidth)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF24334B),
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, Brush.verticalGradient(listOf(AppleBorderTop, AppleBorderBottom)))
            ) {}

            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelectRight(false) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = leftLabel,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (!isRightSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (!isRightSelected) AppleTextPrimary else AppleTextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelectRight(true) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = rightLabel,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isRightSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (isRightSelected) AppleTextPrimary else AppleTextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun RegisterStepIndicator(step: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(1 to "1. Account", 2 to "2. Verify").forEach { (num, label) ->
            val active = step == num
            val done = step > num
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = when {
                    active -> ElectricBlue.copy(alpha = 0.24f)
                    done -> com.example.ui.theme.StatusRunning.copy(alpha = 0.16f)
                    else -> Color(0xFF0E1420)
                },
                border = BorderStroke(
                    1.dp,
                    when {
                        active -> LuminousCyan.copy(alpha = 0.65f)
                        done -> com.example.ui.theme.StatusRunning.copy(alpha = 0.45f)
                        else -> Color.White.copy(alpha = 0.08f)
                    }
                ),
                modifier = Modifier.weight(1f).height(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (active || done) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = when {
                            active -> AppleTextPrimary
                            done -> com.example.ui.theme.StatusRunning
                            else -> AppleTextSecondary
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalAccountFormScreen(
    isRegisterMode: Boolean,
    onToggleMode: (Boolean) -> Unit,
    onBack: () -> Unit,
    onSignIn: (identifier: String, password: String) -> Result<Unit>,
    onRegister: (username: String, email: String, password: String) -> Result<Unit>
) {
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var registerStep by remember { mutableIntStateOf(1) }
    var captcha by remember { mutableStateOf(CaptchaEngine.generate()) }
    var captchaResponse by remember { mutableStateOf(CaptchaResponse()) }
    var failedAttempts by remember { mutableIntStateOf(0) }
    var cooldownSeconds by remember { mutableIntStateOf(0) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cooldownSeconds) {
        if (cooldownSeconds > 0) {
            delay(1000L)
            cooldownSeconds -= 1
        }
    }

    BackHandler {
        if (isRegisterMode && registerStep == 2) {
            registerStep = 1
            errMsg = null
        } else {
            onBack()
        }
    }

    val usernameCheck = remember(username) { AccountValidator.validateUsername(username) }
    val emailErr = remember(email) { if (email.isBlank()) null else AccountValidator.validateEmail(email) }
    val submitInteraction = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        AuthTopBackButton(
            onBack = {
                if (isRegisterMode && registerStep == 2) {
                    registerStep = 1
                    errMsg = null
                } else {
                    onBack()
                }
            }
        )
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AppleCardShell {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AnimatedContent(
                        targetState = isRegisterMode to registerStep,
                        transitionSpec = {
                            (fadeIn(spring()) + slideInVertically { it / 4 }) togetherWith
                                (fadeOut(spring()) + slideOutVertically { -it / 4 })
                        },
                        label = "auth_mode_title"
                    ) { (reg, step) ->
                        Text(
                            text = when {
                                !reg -> "Sign In"
                                step == 2 -> "Security Check"
                                else -> "Register"
                            },
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = AppleTextPrimary
                        )
                    }

                    AppleSlidingSegmentedControl(
                        leftLabel = "Sign In",
                        rightLabel = "Register",
                        isRightSelected = isRegisterMode,
                        onSelectRight = { reg ->
                            if (reg != isRegisterMode) {
                                onToggleMode(reg)
                                registerStep = 1
                                errMsg = null
                                if (reg) {
                                    captcha = CaptchaEngine.generate()
                                    captchaResponse = CaptchaResponse()
                                    failedAttempts = 0
                                }
                            }
                        }
                    )

                    if (isRegisterMode) {
                        RegisterStepIndicator(step = registerStep)
                    }

                    val colors = appleFieldColors()

                    AnimatedContent(
                        targetState = isRegisterMode to registerStep,
                        transitionSpec = {
                            val forward = targetState.second >= initialState.second
                            (fadeIn(spring(dampingRatio = 0.85f)) +
                                slideInHorizontally(spring(dampingRatio = 0.85f)) { if (forward) it / 3 else -it / 3 }) togetherWith
                                (fadeOut(spring()) +
                                    slideOutHorizontally(spring()) { if (forward) -it / 3 else it / 3 }) using SizeTransform(clip = false)
                        },
                        label = "auth_step_content"
                    ) { (reg, step) ->
                        if (reg && step == 2) {
                            // STEP 2: Multi-type Anti-Bot CAPTCHA Verification
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color(0xFF0E1624),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = username.trim(),
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = AppleTextPrimary
                                            )
                                            Text(
                                                text = email.trim(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = AppleTextSecondary
                                            )
                                        }
                                        TextButton(
                                            onClick = { registerStep = 1; errMsg = null },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text("Edit", color = LuminousCyan)
                                        }
                                    }
                                }

                                MultiCaptchaChallengeCard(
                                    challenge = captcha,
                                    response = captchaResponse,
                                    cooldownSeconds = cooldownSeconds,
                                    failedAttempts = failedAttempts,
                                    onResponseChange = {
                                        captchaResponse = it
                                        errMsg = null
                                    },
                                    onSelectKind = { kind ->
                                        captcha = CaptchaEngine.generate(kind)
                                        captchaResponse = CaptchaResponse()
                                        errMsg = null
                                    },
                                    onRefresh = {
                                        captcha = CaptchaEngine.generate(CaptchaEngine.nextDifferentKind(captcha.kind))
                                        captchaResponse = CaptchaResponse()
                                        errMsg = null
                                    }
                                )
                            }
                        } else {
                            // SIGN IN or REGISTER STEP 1
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it.take(if (reg) 20 else 64); errMsg = null },
                                    label = { Text(if (reg) "Username" else "Username or Email") },
                                    leadingIcon = { Icon(Icons.Outlined.Person, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                                    isError = reg && username.isNotBlank() && !usernameCheck.valid,
                                    supportingText = if (reg) {
                                        {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(
                                                    text = when {
                                                        username.isEmpty() -> "3–20 chars (A-Z, 0-9, max 1 '_')"
                                                        !usernameCheck.valid -> usernameCheck.error.orEmpty()
                                                        else -> "Valid username"
                                                    },
                                                    color = when {
                                                        username.isEmpty() -> AppleTextSecondary
                                                        !usernameCheck.valid -> StatusError
                                                        else -> com.example.ui.theme.StatusRunning
                                                    },
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                                Text(
                                                    text = "${username.length}/20",
                                                    color = if (username.length in 3..20 && usernameCheck.valid) com.example.ui.theme.StatusRunning else AppleTextSecondary,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        }
                                    } else null,
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = colors,
                                    modifier = Modifier.fillMaxWidth().testTag("app_auth_username")
                                )

                                if (reg) {
                                    OutlinedTextField(
                                        value = email,
                                        onValueChange = { email = it.trim(); errMsg = null },
                                        label = { Text("Email") },
                                        leadingIcon = { Icon(Icons.Outlined.Email, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                                        isError = emailErr != null,
                                        supportingText = emailErr?.let { err -> { Text(err, color = StatusError, style = MaterialTheme.typography.labelSmall) } },
                                        singleLine = true,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = colors,
                                        modifier = Modifier.fillMaxWidth().testTag("app_auth_email")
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

                                if (reg) {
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
                            }
                        }
                    }

                    if (errMsg != null) AuthErrorBox(errMsg.orEmpty())

                    if (isRegisterMode && registerStep == 2) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                                modifier = Modifier.height(54.dp),
                                onClick = { registerStep = 1; errMsg = null }
                            ) {
                                Text("Back", color = AppleTextPrimary)
                            }
                            Button(
                                enabled = cooldownSeconds <= 0,
                                shape = RoundedCornerShape(18.dp),
                                interactionSource = submitInteraction,
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = 10.dp, pressedElevation = 2.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp)
                                    .applePressScale(submitInteraction)
                                    .testTag("app_auth_submit"),
                                onClick = {
                                    val check = CaptchaEngine.verify(captcha, captchaResponse)
                                    if (!check.passed) {
                                        failedAttempts += 1
                                        errMsg = check.error
                                        if (failedAttempts >= CaptchaEngine.MAX_ATTEMPTS_BEFORE_ROTATE) {
                                            failedAttempts = 0
                                            cooldownSeconds = CaptchaEngine.COOLDOWN_SECONDS
                                            captcha = CaptchaEngine.generate(CaptchaEngine.nextDifferentKind(captcha.kind))
                                        } else {
                                            captcha = CaptchaEngine.generate(captcha.kind)
                                        }
                                        captchaResponse = CaptchaResponse()
                                        return@Button
                                    }
                                    val res = onRegister(username, email, password)
                                    res.onFailure { err -> errMsg = err.message ?: "Registration failed." }
                                }
                            ) {
                                Text(
                                    text = "Register",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    } else {
                        Button(
                            shape = RoundedCornerShape(18.dp),
                            interactionSource = submitInteraction,
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 10.dp, pressedElevation = 2.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .applePressScale(submitInteraction)
                                .testTag(if (isRegisterMode) "app_auth_next" else "app_auth_submit"),
                            onClick = {
                                if (isRegisterMode) {
                                    if (!usernameCheck.valid) {
                                        errMsg = usernameCheck.error ?: "Invalid username."
                                        return@Button
                                    }
                                    val eCheck = AccountValidator.validateEmail(email)
                                    if (eCheck != null) {
                                        errMsg = eCheck
                                        return@Button
                                    }
                                    if (password.length < 6) {
                                        errMsg = "Password must be at least 6 characters."
                                        return@Button
                                    }
                                    if (password != confirmPassword) {
                                        errMsg = "Passwords do not match."
                                        return@Button
                                    }
                                    errMsg = null
                                    captcha = CaptchaEngine.generate()
                                    captchaResponse = CaptchaResponse()
                                    failedAttempts = 0
                                    registerStep = 2
                                } else {
                                    val res = onSignIn(username, password)
                                    res.onFailure { err -> errMsg = err.message ?: "Authentication failed." }
                                }
                            }
                        ) {
                            Text(
                                text = if (isRegisterMode) "Next" else "Sign In",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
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
    val usernameCheck = remember(username) { AccountValidator.validateUsername(username) }
    val continueInteraction = remember { MutableInteractionSource() }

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
                Text("Username", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = AppleTextPrimary)
                if (email.isNotBlank()) {
                    Text(
                        email,
                        style = MaterialTheme.typography.bodySmall,
                        color = AppleTextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it.take(20); errMsg = null },
                    label = { Text("Username") },
                    leadingIcon = { Icon(Icons.Outlined.AlternateEmail, null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp)) },
                    isError = username.isNotBlank() && !usernameCheck.valid,
                    supportingText = {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = when {
                                    username.isEmpty() -> "3–20 chars (A-Z, 0-9, max 1 '_')"
                                    !usernameCheck.valid -> usernameCheck.error.orEmpty()
                                    else -> "Valid username"
                                },
                                color = when {
                                    username.isEmpty() -> AppleTextSecondary
                                    !usernameCheck.valid -> StatusError
                                    else -> com.example.ui.theme.StatusRunning
                                },
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = "${username.length}/20",
                                color = if (username.length in 3..20 && usernameCheck.valid) com.example.ui.theme.StatusRunning else AppleTextSecondary,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = appleFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("google_username_input")
                )
                if (errMsg != null) AuthErrorBox(errMsg.orEmpty())
                Button(
                    shape = RoundedCornerShape(18.dp),
                    interactionSource = continueInteraction,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .applePressScale(continueInteraction)
                        .testTag("google_username_save_button"),
                    onClick = {
                        errMsg = if (!usernameCheck.valid) usernameCheck.error else onSaveUsername(username)
                    }
                ) {
                    Text("Continue", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                }
            }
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
    var registerStep by remember { mutableIntStateOf(1) }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf(CaptchaEngine.generate()) }
    var captchaResponse by remember { mutableStateOf(CaptchaResponse()) }
    var failedAttempts by remember { mutableIntStateOf(0) }
    var cooldownSeconds by remember { mutableIntStateOf(0) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cooldownSeconds) {
        if (cooldownSeconds > 0) {
            delay(1000L)
            cooldownSeconds -= 1
        }
    }

    val usernameCheck = remember(username) { AccountValidator.validateUsername(username) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = Color(0xFF151C28),
        title = {
            Text(
                when {
                    !isRegisterMode -> "Sign In"
                    registerStep == 2 -> "Security Check"
                    else -> "Register"
                },
                fontWeight = FontWeight.Bold,
                color = AppleTextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppleSlidingSegmentedControl(
                    leftLabel = "Sign In",
                    rightLabel = "Register",
                    isRightSelected = isRegisterMode,
                    onSelectRight = {
                        isRegisterMode = it
                        registerStep = 1
                        errMsg = null
                        if (it) {
                            captcha = CaptchaEngine.generate()
                            captchaResponse = CaptchaResponse()
                            failedAttempts = 0
                        }
                    }
                )
                if (isRegisterMode) {
                    RegisterStepIndicator(step = registerStep)
                }
                if (isRegisterMode && registerStep == 2) {
                    MultiCaptchaChallengeCard(
                        challenge = captcha,
                        response = captchaResponse,
                        cooldownSeconds = cooldownSeconds,
                        failedAttempts = failedAttempts,
                        onResponseChange = { captchaResponse = it; errMsg = null },
                        onSelectKind = { kind ->
                            captcha = CaptchaEngine.generate(kind)
                            captchaResponse = CaptchaResponse()
                            errMsg = null
                        },
                        onRefresh = {
                            captcha = CaptchaEngine.generate(CaptchaEngine.nextDifferentKind(captcha.kind))
                            captchaResponse = CaptchaResponse()
                            errMsg = null
                        }
                    )
                } else {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it.take(if (isRegisterMode) 20 else 64); errMsg = null },
                        label = { Text(if (isRegisterMode) "Username" else "Username or Email") },
                        isError = isRegisterMode && username.isNotBlank() && !usernameCheck.valid,
                        supportingText = if (isRegisterMode) {
                            {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        if (username.isNotBlank() && !usernameCheck.valid) usernameCheck.error.orEmpty() else "3–20 chars",
                                        color = if (username.isNotBlank() && !usernameCheck.valid) StatusError else AppleTextSecondary,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Text("${username.length}/20", color = AppleTextSecondary, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = appleFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isRegisterMode) {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it.trim(); errMsg = null },
                            label = { Text("Email") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = appleFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; errMsg = null },
                        label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = appleFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isRegisterMode) {
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it; errMsg = null },
                            label = { Text("Confirm Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = appleFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (errMsg != null) AuthErrorBox(errMsg.orEmpty())
            }
        },
        confirmButton = {
            Button(
                enabled = !(isRegisterMode && registerStep == 2 && cooldownSeconds > 0),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                modifier = Modifier.height(48.dp),
                onClick = {
                    if (isRegisterMode && registerStep == 1) {
                        if (!usernameCheck.valid) {
                            errMsg = usernameCheck.error ?: "Invalid username."
                            return@Button
                        }
                        val eErr = AccountValidator.validateEmail(email)
                        if (eErr != null) {
                            errMsg = eErr
                            return@Button
                        }
                        if (password.length < 6) {
                            errMsg = "Password must be at least 6 characters."
                            return@Button
                        }
                        if (password != confirmPassword) {
                            errMsg = "Passwords do not match."
                            return@Button
                        }
                        errMsg = null
                        captcha = CaptchaEngine.generate()
                        captchaResponse = CaptchaResponse()
                        failedAttempts = 0
                        registerStep = 2
                        return@Button
                    }
                    if (isRegisterMode && registerStep == 2) {
                        val check = CaptchaEngine.verify(captcha, captchaResponse)
                        if (!check.passed) {
                            failedAttempts += 1
                            errMsg = check.error
                            if (failedAttempts >= CaptchaEngine.MAX_ATTEMPTS_BEFORE_ROTATE) {
                                failedAttempts = 0
                                cooldownSeconds = CaptchaEngine.COOLDOWN_SECONDS
                                captcha = CaptchaEngine.generate(CaptchaEngine.nextDifferentKind(captcha.kind))
                            } else {
                                captcha = CaptchaEngine.generate(captcha.kind)
                            }
                            captchaResponse = CaptchaResponse()
                            return@Button
                        }
                    }
                    val res = if (isRegisterMode) {
                        store.registerLocal(username, email, password)
                    } else {
                        store.signInLocal(username, password)
                    }
                    res.onSuccess { onAuthenticated() }
                        .onFailure { errMsg = it.message }
                }
            ) {
                Text(
                    when {
                        !isRegisterMode -> "Sign In"
                        registerStep == 1 -> "Next"
                        else -> "Register"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (isRegisterMode && registerStep == 2) {
                        registerStep = 1
                        errMsg = null
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.height(48.dp)
            ) {
                Text(if (isRegisterMode && registerStep == 2) "Back" else "Cancel", color = AppleTextSecondary)
            }
        }
    )
}
