package com.arulm.loaner

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter

@Composable
fun AccountPanel(vm: LoanViewModel) {
    val sync = vm.accountSync
    var showSignIn by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.CloudSync, null, tint = MaterialTheme.colorScheme.primary)
                Text("Accounts & sync", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sync gold loans on this device", modifier = Modifier.weight(1f))
                Switch(sync.syncEnabled, { sync.updateSyncEnabled(it) })
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Sync status", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(sync.status, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = if (sync.conflict) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                if (sync.conflict) TextButton(onClick = { action = "resolve" }, contentPadding = PaddingValues(0.dp)) { Text("Resolve conflict") }
            }
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Last sync", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(sync.lastSyncedAt?.format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm:ss")) ?: "Never", style = MaterialTheme.typography.bodyLarge)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { sync.retry() }, enabled = sync.configured && sync.syncEnabled && sync.email != null && !sync.busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Sync, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync now")
                }
                OutlinedButton(onClick = { if (sync.email == null) showSignIn = true else action = "signout" }, enabled = sync.configured && !sync.busy, modifier = Modifier.weight(1f)) {
                    if (sync.email != null) {
                        Icon(Icons.Default.Logout, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if (sync.email == null) "Sign in" else "Sign out")
                }
            }
        }
    }
    if (showSignIn) SignInDialog(vm) { showSignIn = false }
    if (action == "resolve") AlertDialog(
        onDismissRequest = { action = null },
        title = { Text("Resolve sync conflict") },
        text = { Text("Choose which copy to keep. The discarded copy will be saved locally for recovery.") },
        confirmButton = { TextButton(onClick = { action = "cloud" }, enabled = sync.ready) { Text("Use cloud copy") } },
        dismissButton = { TextButton(onClick = { action = "device" }, enabled = sync.ready) { Text("Use device copy") } },
    ) else action?.let { AccountConfirmation(vm, it) { action = null } }
}

@Composable
private fun SignInDialog(vm: LoanViewModel, dismiss: () -> Unit) {
    val sync = vm.accountSync
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var validation by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sync.email) { if (sync.email != null) dismiss() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Sign in") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), singleLine = true, enabled = !sync.busy, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Password") },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = { IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (passwordVisible) "Hide password" else "Show password")
                    } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true,
                    enabled = !sync.busy, modifier = Modifier.fillMaxWidth())
                Text(validation ?: sync.status, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { if (email.isBlank()) validation = "Enter your email first" else { validation = null; sync.resetPassword(email) } }, enabled = !sync.busy) { Text("Reset password") }
            }
        },
        confirmButton = { TextButton(onClick = {
            validation = if (email.isBlank() || password.isBlank()) "Enter email and password" else null
            if (validation == null) { sync.signIn(email, password); password = "" }
        }, enabled = !sync.busy) { Text(if (sync.busy) "Please wait…" else "Sign in") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}

@Composable
fun AccountDataTools(vm: LoanViewModel) {
    val sync = vm.accountSync
    if (sync.email == null) return
    var expanded by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide account data tools" else "Account data tools") }
            if (expanded) {
                TextButton(onClick = { action = "local" }, enabled = sync.syncEnabled && sync.ready && !sync.conflict) { Text("Import original local loans") }
                TextButton(onClick = { action = "recovery" }) { Text("Restore conflict recovery copy") }
            }
        }
    }
    action?.let { AccountConfirmation(vm, it) { action = null } }
}

@Composable
private fun AccountConfirmation(vm: LoanViewModel, selected: String, dismiss: () -> Unit) {
    val sync = vm.accountSync
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(when (selected) { "signout" -> "Sign out?"; "local" -> "Import local loans?"; "cloud" -> "Use cloud copy?"; "device" -> "Use this device's copy?"; else -> "Restore recovery copy?" }) },
        text = { Text(when (selected) {
            "signout" -> "Sign out of ${sync.email}? Pending changes remain saved on this device."
            "local" -> "Replace the account's data with this phone's original local loans and sync the replacement to your other devices? Export a backup first."
            "cloud" -> "Replace this device's edits with the latest cloud copy? The discarded device copy will be saved for recovery."
            "device" -> "Replace cloud data with this device's edits? The discarded cloud copy will be saved for recovery."
            else -> "Replace account data with the last conflict recovery copy and sync it to your other devices? Export a backup first."
        }) },
        confirmButton = { TextButton(onClick = {
            runCatching {
                when (selected) {
                    "signout" -> sync.signOut()
                    "local" -> vm.importLocalIntoAccount()
                    "cloud" -> sync.keepCloud()
                    "device" -> sync.keepDevice()
                    else -> vm.restoreSyncRecovery()
                }
            }.onFailure { vm.message = "Action failed: ${it.localizedMessage}" }
            dismiss()
        }) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
