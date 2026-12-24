package com.example.moonvm.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.moonvm.auth.attemptAutoSignIn
import com.example.moonvm.auth.onGoogleSignInClicked
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showEmailAuthDialog by remember { mutableStateOf(false) }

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
    ) {
        // Atmospheric hero banner header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_moonvm_hero),
                contentDescription = "MoonVM virtual workstation background",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to ObsidianCanvas.copy(alpha = 0.25f),
                                0.6f to ObsidianCanvas.copy(alpha = 0.65f),
                                1.0f to ObsidianCanvas
                            )
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(48.dp))

            // Brand emblem
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = SlateSurface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, LuminousCyan.copy(alpha = 0.4f)),
                modifier = Modifier.size(84.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.moonvm_icon_fg),
                    contentDescription = "MoonVM Logo",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp)
                        .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop
                )
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = "MOONVM",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Your Virtual Computer, Everywhere.",
                style = MaterialTheme.typography.titleMedium,
                color = LuminousCyan
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Self-hosted QEMU virtualization workstation across Android Termux, Debian/Ubuntu, and Docker.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.widthIn(max = 460.dp)
            )

            Spacer(Modifier.height(28.dp))

            Column(
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AuthFeatureRow(
                    icon = Icons.Outlined.DesktopWindows,
                    title = "Live Native RFB/VNC Desktop",
                    subtitle = "Direct TCP stream, pinch-zoom, right-click & Android modifier bar"
                )
                AuthFeatureRow(
                    icon = Icons.Outlined.Terminal,
                    title = "Multi-Session SSH2 Terminal",
                    subtitle = "Independent PTY tabs with Ed25519/RSA keys & latency monitor"
                )
                AuthFeatureRow(
                    icon = Icons.Outlined.FolderShared,
                    title = "Host SAF & Guest SFTP Files",
                    subtitle = "Zero-permission Android storage & real streaming SFTP transfers"
                )
                AuthFeatureRow(
                    icon = Icons.Outlined.CloudSync,
                    title = "Cross-Device Profile Sync",
                    subtitle = "VM & host metadata synced via Google Sign-In. Secrets stay local."
                )
            }

            Spacer(Modifier.height(28.dp))

            if (errorMessage != null) {
                Surface(
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = StatusErrorContainer,
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusError,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            Button(
                onClick = {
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
                enabled = !isLoading,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricBlue,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("google_sign_in_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        text = "Sign in with Google",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = { showEmailAuthDialog = true },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("auth_email_sign_in_button")
            ) {
                Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, tint = LuminousCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Sign In / Register App Account", color = LuminousCyan)
            }

            Spacer(Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = TextMuted, modifier = Modifier.size(14.dp))
                Text(
                    text = "VM accounts (root / admin / user) are managed inside VMs after sign-in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showEmailAuthDialog) {
        AppEmailAuthDialog(
            onDismiss = { showEmailAuthDialog = false },
            onAuthenticated = {
                showEmailAuthDialog = false
                onAuthSuccess()
            }
        )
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
        title = { Text(if (isRegisterMode) "Register App Account" else "App Sign In") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isRegisterMode,
                        onClick = { isRegisterMode = false; errMsg = null },
                        label = { Text("Sign In") }
                    )
                    FilterChip(
                        selected = isRegisterMode,
                        onClick = { isRegisterMode = true; errMsg = null },
                        label = { Text("Create App Account") }
                    )
                }
                Text(
                    "Sign in to the MoonVM app with email & password. (Guest VM accounts like root / administrator / user are created inside the VMs tab.)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.trim(); errMsg = null },
                    label = { Text("Email") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("app_auth_email")
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; errMsg = null },
                    label = { Text("Password (min 6 chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("app_auth_password")
                )
                if (isRegisterMode) {
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it; errMsg = null },
                        label = { Text("Confirm Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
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
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                modifier = Modifier.height(48.dp).testTag("app_auth_submit"),
                onClick = {
                    val cleanEmail = email.trim()
                    if (!cleanEmail.contains("@") || cleanEmail.length < 5) {
                        errMsg = "Please enter a valid email address."
                        return@Button
                    }
                    if (password.length < 6) {
                        errMsg = "Password must be at least 6 characters."
                        return@Button
                    }
                    if (isRegisterMode && password != confirmPassword) {
                        errMsg = "Passwords do not match."
                        return@Button
                    }
                    busy = true
                    errMsg = null
                    val task = if (isRegisterMode) {
                        Firebase.auth.createUserWithEmailAndPassword(cleanEmail, password)
                    } else {
                        Firebase.auth.signInWithEmailAndPassword(cleanEmail, password)
                    }
                    task.addOnCompleteListener { res ->
                        busy = false
                        if (res.isSuccessful) {
                            onAuthenticated()
                        } else {
                            val raw = res.exception?.localizedMessage ?: "Authentication failed"
                            errMsg = if (raw.contains("CONFIGURATION_NOT_FOUND", true) || raw.contains("operation-not-allowed", true)) {
                                "Email/Password sign-in is disabled on the backend. Please use 'Sign in with Google' or enable Email/Password in Firebase Auth."
                            } else raw
                        }
                    }
                }
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text(if (isRegisterMode) "Register" else "Sign In")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
private fun AuthFeatureRow(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SlateSurfaceElevated.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CyanContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = LuminousCyan, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}
