package com.example.moonvm.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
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
import com.example.moonvm.auth.attemptAutoSignIn
import com.example.moonvm.auth.onGoogleSignInClicked
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

private val AppleGlassSurface = Color(0xFF151C28).copy(alpha = 0.88f)
private val AppleInputFill = Color(0xFF0D131D).copy(alpha = 0.90f)
private val AppleBorderTop = Color.White.copy(alpha = 0.22f)
private val AppleBorderBottom = Color.White.copy(alpha = 0.05f)
private val AppleTextPrimary = Color(0xFFF5F7FA)
private val AppleTextSecondary = Color(0xFF98A6B8)

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showEmailAuthScreen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = { },
            scope = scope
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .drawBehind {
                // Soft Apple-style ambient radial glows
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ElectricBlue.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(size.width * 0.2f, size.height * 0.16f),
                        radius = size.maxDimension * 0.65f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(LuminousCyan.copy(alpha = 0.18f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.82f),
                        radius = size.maxDimension * 0.55f
                    )
                )
            }
    ) {
        AnimatedContent(
            targetState = showEmailAuthScreen,
            transitionSpec = {
                if (targetState) {
                    (slideInHorizontally(spring()) { it / 3 } + fadeIn(spring())) togetherWith
                        (slideOutHorizontally(spring()) { -it / 4 } + fadeOut(spring()))
                } else {
                    (slideInHorizontally(spring()) { -it / 3 } + fadeIn(spring())) togetherWith
                        (slideOutHorizontally(spring()) { it / 4 } + fadeOut(spring()))
                }
            },
            label = "auth_screen_transition"
        ) { inEmailFlow ->
            if (!inEmailFlow) {
                AuthWelcomeCardView(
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
                                onAuthSuccess()
                            },
                            onAuthError = { msg ->
                                isLoading = false
                                errorMessage = msg
                            },
                            scope = scope,
                            onAuthCancelled = {
                                isLoading = false
                            }
                        )
                    },
                    onOpenEmailAuth = {
                        errorMessage = null
                        showEmailAuthScreen = true
                    }
                )
            } else {
                AppAccountAuthScreen(
                    onBack = { showEmailAuthScreen = false },
                    onAuthenticated = onAuthSuccess
                )
            }
        }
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
        // Single Apple-style elevated glass card
        Surface(
            modifier = Modifier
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
                    color = AppleTextSecondary,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(32.dp))

                if (errorMessage != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = StatusErrorContainer,
                        border = BorderStroke(1.dp, StatusError.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusError,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }

                Button(
                    onClick = onGoogleSignIn,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(16.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 8.dp,
                        pressedElevation = 2.dp
                    ),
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
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = Color(0xFF0E131B),
                            strokeWidth = 2.5.dp
                        )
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
private fun AppAccountAuthScreen(
    onBack: () -> Unit,
    onAuthenticated: () -> Unit
) {
    BackHandler(onBack = onBack)

    var isRegisterMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        // Top-left frosted Back button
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

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            // Roblox-style auth form inside an Apple-shaded glass card
            Surface(
                modifier = Modifier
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
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = if (isRegisterMode) "Create Account" else "Sign In",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        ),
                        color = AppleTextPrimary
                    )

                    // Segmented pill switcher
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF0C121B),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SegmentPill(
                                label = "Sign In",
                                selected = !isRegisterMode,
                                onClick = { isRegisterMode = false; errMsg = null },
                                modifier = Modifier.weight(1f)
                            )
                            SegmentPill(
                                label = "Sign Up",
                                selected = isRegisterMode,
                                onClick = { isRegisterMode = true; errMsg = null },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = AppleInputFill,
                        unfocusedContainerColor = AppleInputFill,
                        focusedBorderColor = LuminousCyan.copy(alpha = 0.85f),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                        focusedTextColor = AppleTextPrimary,
                        unfocusedTextColor = AppleTextPrimary,
                        focusedLabelColor = LuminousCyan,
                        unfocusedLabelColor = AppleTextSecondary
                    )

                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.trim(); errMsg = null },
                        label = { Text("Email") },
                        leadingIcon = {
                            Icon(Icons.Outlined.Email, contentDescription = null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp))
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().testTag("app_auth_email")
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; errMsg = null },
                        label = { Text("Password") },
                        leadingIcon = {
                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp))
                        },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password",
                                    tint = AppleTextSecondary
                                )
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().testTag("app_auth_password")
                    )

                    if (isRegisterMode) {
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it; errMsg = null },
                            label = { Text("Confirm Password") },
                            leadingIcon = {
                                Icon(Icons.Outlined.Lock, contentDescription = null, tint = AppleTextSecondary, modifier = Modifier.size(20.dp))
                            },
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth().testTag("app_auth_confirm_password")
                        )
                    }

                    if (errMsg != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = StatusErrorContainer,
                            border = BorderStroke(1.dp, StatusError.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = errMsg.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusError,
                                modifier = Modifier.padding(10.dp),
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    Button(
                        enabled = !busy,
                        shape = RoundedCornerShape(16.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 10.dp,
                            pressedElevation = 2.dp
                        ),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("app_auth_submit"),
                        onClick = {
                            submitEmailAuth(
                                isRegisterMode = isRegisterMode,
                                email = email,
                                password = password,
                                confirmPassword = confirmPassword,
                                onBusy = { busy = it },
                                onError = { errMsg = it },
                                onAuthenticated = onAuthenticated
                            )
                        }
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
                        } else {
                            Text(
                                text = if (isRegisterMode) "Sign Up" else "Sign In",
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

private fun submitEmailAuth(
    isRegisterMode: Boolean,
    email: String,
    password: String,
    confirmPassword: String,
    onBusy: (Boolean) -> Unit,
    onError: (String?) -> Unit,
    onAuthenticated: () -> Unit
) {
    val cleanEmail = email.trim()
    if (!cleanEmail.contains("@") || cleanEmail.length < 5) {
        onError("Enter a valid email address.")
        return
    }
    if (password.length < 6) {
        onError("Password must be at least 6 characters.")
        return
    }
    if (isRegisterMode && password != confirmPassword) {
        onError("Passwords do not match.")
        return
    }
    onBusy(true)
    onError(null)
    val task = if (isRegisterMode) {
        Firebase.auth.createUserWithEmailAndPassword(cleanEmail, password)
    } else {
        Firebase.auth.signInWithEmailAndPassword(cleanEmail, password)
    }
    task.addOnCompleteListener { res ->
        onBusy(false)
        if (res.isSuccessful) {
            onAuthenticated()
        } else {
            val raw = res.exception?.localizedMessage ?: "Authentication failed"
            onError(
                if (raw.contains("CONFIGURATION_NOT_FOUND", true) || raw.contains("operation-not-allowed", true)) {
                    "Email sign-in is disabled on the backend. Please use Sign in with Google."
                } else raw
            )
        }
    }
}

@Composable
fun AppEmailAuthDialog(
    onDismiss: () -> Unit,
    onAuthenticated: () -> Unit
) {
    var isRegisterMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        containerColor = Color(0xFF151C28),
        title = { Text(if (isRegisterMode) "Sign Up" else "Sign In", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF0C121B),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SegmentPill("Sign In", !isRegisterMode, { isRegisterMode = false; errMsg = null }, Modifier.weight(1f))
                        SegmentPill("Sign Up", isRegisterMode, { isRegisterMode = true; errMsg = null }, Modifier.weight(1f))
                    }
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.trim(); errMsg = null },
                    label = { Text("Email") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("app_auth_email")
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; errMsg = null },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("app_auth_password")
                )
                if (isRegisterMode) {
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it; errMsg = null },
                        label = { Text("Confirm Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (errMsg != null) {
                    Text(errMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = StatusError)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                modifier = Modifier.height(48.dp).testTag("app_auth_submit"),
                onClick = {
                    submitEmailAuth(
                        isRegisterMode = isRegisterMode,
                        email = email,
                        password = password,
                        confirmPassword = confirmPassword,
                        onBusy = { busy = it },
                        onError = { errMsg = it },
                        onAuthenticated = onAuthenticated
                    )
                }
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text(if (isRegisterMode) "Sign Up" else "Sign In")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) { Text("Cancel") }
        }
    )
}
