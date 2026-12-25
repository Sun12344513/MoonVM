package com.example.moonvm.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.moonvm.auth.AccountValidator
import com.example.moonvm.auth.LocalAccount
import com.example.moonvm.auth.MoonVmAccountRole
import com.example.moonvm.ui.components.StatusPill
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun CreateAccountDialog(
    onDismiss: () -> Unit,
    onCreate: (username: String, password: String, role: MoonVmAccountRole) -> Result<LocalAccount>,
    onSuccess: (LocalAccount) -> Unit = {}
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(MoonVmAccountRole.USER) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val usernameCheck = remember(username) { AccountValidator.validateUsername(username) }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = TerminalBackground,
        unfocusedContainerColor = TerminalBackground,
        focusedBorderColor = LuminousCyan,
        unfocusedBorderColor = GlassBorder,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedLabelColor = LuminousCyan,
        unfocusedLabelColor = TextSecondary
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        containerColor = Color(0xFF151C28),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = LuminousCyan)
                Text("Create VM Account", color = TextPrimary, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MoonVmAccountRole.entries.forEach { r ->
                        FilterChip(
                            selected = role == r,
                            onClick = { role = r },
                            label = { Text(r.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color(0xFF1D2738),
                                labelColor = TextPrimary,
                                selectedContainerColor = ElectricBlue,
                                selectedLabelColor = Color.White
                            )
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
                    label = { Text("Username") },
                    isError = username.isNotBlank() && !usernameCheck.valid,
                    supportingText = if (username.isNotBlank() && !usernameCheck.valid) {
                        { Text(usernameCheck.error.orEmpty(), color = StatusError) }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("create_account_username")
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; errorMsg = null },
                    label = { Text("Password (optional)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("create_account_password")
                )

                if (password.isNotEmpty()) {
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it; errorMsg = null },
                        label = { Text("Confirm Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (errorMsg != null) {
                    Text(errorMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = StatusError)
                }
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White),
                modifier = Modifier.height(48.dp).testTag("create_account_submit"),
                onClick = {
                    val uCheck = AccountValidator.validateUsername(username)
                    if (!uCheck.valid) {
                        errorMsg = uCheck.error
                        return@Button
                    }
                    if (password.isNotEmpty() && password.length < 4) {
                        errorMsg = "Password must be at least 4 characters, or leave blank"
                        return@Button
                    }
                    if (password.isNotEmpty() && password != confirmPassword) {
                        errorMsg = "Passwords do not match"
                        return@Button
                    }
                    onCreate(username.trim(), password, role)
                        .onSuccess { acc ->
                            onSuccess(acc)
                            onDismiss()
                        }
                        .onFailure { err ->
                            errorMsg = err.message ?: "Failed to create account"
                        }
                }
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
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
        shape = RoundedCornerShape(14.dp),
        color = if (isActive) ElectricBlue.copy(alpha = 0.16f) else TerminalBackground,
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
                        Text(account.username, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        StatusPill(account.role.cliName.uppercase(), roleColor, roleBg)
                    }
                    Text(
                        if (account.hasPassword) "Password set" else "No password",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete account ${account.username}", tint = StatusError)
            }
        }
    }
}
