package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.moonvm.auth.AppAccountStore
import com.example.moonvm.data.MoonVmRepository
import com.example.moonvm.security.SecretVault
import com.example.moonvm.ui.MoonVmWorkstation
import com.example.moonvm.ui.screens.AuthScreen
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.MoonVMTheme
import com.example.ui.theme.ObsidianCanvas
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MoonVMTheme {
                MoonVmRoot()
            }
        }
    }
}

private data class ActiveIdentity(
    val uid: String,
    val email: String,
    val username: String,
    val isGoogle: Boolean
)

@Composable
private fun MoonVmRoot() {
    val context = LocalContext.current.applicationContext
    val accountStore = remember { AppAccountStore(context) }
    val appSession by accountStore.activeSession.collectAsStateWithLifecycle()
    var firebaseUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            firebaseUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val fbUser = firebaseUser
    val savedGoogleUsername = fbUser?.let { accountStore.getGoogleUsername(it.uid) }
    val needsGoogleUsername = fbUser != null && savedGoogleUsername.isNullOrBlank()

    // Snapshot active identity safely so AnimatedContent exit frames never dereference null after Sign Out / Delete
    val currentIdentity: ActiveIdentity? = when {
        appSession != null -> {
            val s = appSession!!
            ActiveIdentity(
                uid = s.uid,
                email = s.email.ifBlank { fbUser?.email.orEmpty() },
                username = s.username,
                isGoogle = s.provider == com.example.moonvm.auth.AppAuthProvider.GOOGLE
            )
        }
        fbUser != null && !savedGoogleUsername.isNullOrBlank() -> ActiveIdentity(
            uid = fbUser.uid,
            email = fbUser.email.orEmpty(),
            username = savedGoogleUsername,
            isGoogle = true
        )
        else -> null
    }

    // Hold last non-null identity solely for smooth exit animation frames without crashing
    var lastIdentity by remember { mutableStateOf(currentIdentity) }
    if (currentIdentity != null) {
        lastIdentity = currentIdentity
    }

    Box(modifier = Modifier.fillMaxSize().background(ObsidianCanvas)) {
        AnimatedContent(
            targetState = currentIdentity != null,
            transitionSpec = {
                (fadeIn(spring(dampingRatio = 0.85f)) + scaleIn(spring(dampingRatio = 0.85f), initialScale = 0.96f)) togetherWith
                    fadeOut(spring())
            },
            label = "root_auth_transition"
        ) { authed ->
            if (!authed) {
                AuthScreen(
                    accountStore = accountStore,
                    pendingGoogleUid = if (needsGoogleUsername) fbUser?.uid else null,
                    pendingGoogleEmail = if (needsGoogleUsername) fbUser?.email else null,
                    onAuthSuccess = {
                        firebaseUser = Firebase.auth.currentUser
                    }
                )
            } else {
                val id = currentIdentity ?: lastIdentity
                if (id != null) {
                    key(id.uid) {
                        val vm: MoonVmViewModel = viewModel(
                            key = id.uid,
                            factory = viewModelFactory {
                                initializer {
                                    MoonVmViewModel(
                                        appContext = context,
                                        repository = MoonVmRepository(context),
                                        vault = SecretVault(context)
                                    )
                                }
                            }
                        )
                        MoonVmWorkstation(
                            viewModel = vm,
                            accountStore = accountStore,
                            activeUid = id.uid,
                            isGoogleAccount = id.isGoogle,
                            userEmail = id.email,
                            userName = id.username,
                            onLocalSignOut = {
                                accountStore.signOut()
                                firebaseUser = Firebase.auth.currentUser
                            }
                        )
                    }
                }
            }
        }
    }
}
