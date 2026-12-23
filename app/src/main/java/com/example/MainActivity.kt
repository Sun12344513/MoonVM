package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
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
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        val uid = user.uid
        val context = LocalContext.current.applicationContext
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
                userEmail = user.email.orEmpty(),
                userName = user.displayName.orEmpty()
            )
        }
    }
}
