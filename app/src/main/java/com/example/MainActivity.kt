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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    val isAuthenticated = (appSession != null) || (fbUser != null && !savedGoogleUsername.isNullOrBlank())

    AnimatedContent(
        targetState = isAuthenticated,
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
            val uid = appSession?.uid ?: fbUser!!.uid
            val email = appSession?.email?.ifBlank { fbUser?.email.orEmpty() } ?: fbUser?.email.orEmpty()
            val displayUsername = appSession?.username
                ?: savedGoogleUsername
                ?: fbUser?.displayName.orEmpty()
            key(uid) {
                val vm: MoonVmViewModel = viewModel(
                    key = uid,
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
                    userEmail = email,
                    userName = displayUsername,
                    onLocalSignOut = {
                        accountStore.signOut()
                        firebaseUser = Firebase.auth.currentUser
                    }
                )
            }
        }
    }
}
