package com.arulm.loaner

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun AccountPanel(vm: LoanViewModel) {
    val sync = vm.accountSync
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var create by remember { mutableStateOf(false) }
    var confirmPassword by remember { mutableStateOf("") }
    var validation by remember { mutableStateOf<String?>(null) }
    var action by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Account & sync", style = MaterialTheme.typography.titleLarge)
            Text(sync.status, style = MaterialTheme.typography.bodyMedium)
            if (!sync.configured) {
                Text("Cloud sync is unavailable in this build. Your local loans and backups remain available.")
            } else if (sync.email == null) {
                Text("Sign in on your other devices with the same account to sync loans. Different accounts keep separate data. PIN and biometric settings stay on this device.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), singleLine = true, enabled = !sync.busy, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true, enabled = !sync.busy, modifier = Modifier.fillMaxWidth())
                if (create) OutlinedTextField(confirmPassword, { confirmPassword = it }, label = { Text("Confirm password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !sync.busy, modifier = Modifier.fillMaxWidth())
                validation?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = {
                    validation = when {
                        email.isBlank() || password.isBlank() -> "Enter email and password"
                        create && password.length < 8 -> "Use at least 8 characters"
                        create && password != confirmPassword -> "Passwords do not match"
                        else -> null
                    }
                    if (validation == null) {
                        sync.signIn(email, password, create)
                        password = ""
                        confirmPassword = ""
                    }
                }, enabled = !sync.busy, modifier = Modifier.fillMaxWidth()) { Text(if (create) "Create account" else "Sign in") }
                TextButton(onClick = { create = !create; validation = null }, enabled = !sync.busy) { Text(if (create) "Already have an account? Sign in" else "Create a new account") }
                TextButton(onClick = {
                    if (email.isBlank()) validation = "Enter your email first" else sync.resetPassword(email)
                }, enabled = !sync.busy) { Text("Reset password") }
            } else {
                Text("Signed in as ${sync.email}")
                Text("Account loans are separate from this phone's original local-only loans. Changes sync while the app is open. Offline edits stay on this device until sync succeeds.", style = MaterialTheme.typography.bodySmall)
                if (sync.conflict) {
                    Text("Two copies have different edits. Export a backup before choosing. The discarded copy is saved locally for recovery.", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { action = "cloud" }, enabled = sync.ready) { Text("Use cloud copy") }
                    OutlinedButton(onClick = { action = "device" }, enabled = sync.ready) { Text("Use this device's copy") }
                }
                OutlinedButton(onClick = { sync.retry() }) { Text("Retry sync") }
                TextButton(onClick = { action = "local" }, enabled = sync.ready && !sync.conflict) { Text("Import original local loans into account") }
                TextButton(onClick = { action = "recovery" }) { Text("Restore last conflict recovery copy") }
                TextButton(onClick = { action = "signout" }) { Text("Sign out") }
            }
        }
    }
    action?.let { selected ->
        AlertDialog(
            onDismissRequest = { action = null },
            title = { Text(when (selected) { "signout" -> "Sign out?"; "local" -> "Import local loans?"; "cloud" -> "Use cloud copy?"; "device" -> "Use this device's copy?"; else -> "Restore recovery copy?" }) },
            text = { Text(when (selected) {
                "signout" -> "Account data and any pending changes stay in this account's private cache. The app will show this phone's original local-only loans."
                "local" -> "This replaces the account's current dataset with this phone's original local-only lenders and loans, and syncs the replacement to your other devices. Export a backup first."
                "cloud" -> "Replace this device's edits with the latest cloud copy. The discarded device copy will be saved for recovery."
                "device" -> "Replace cloud data with this device's edits. The discarded cloud copy will be saved for recovery. New concurrent changes will trigger another conflict."
                else -> "Replace this account's current data with the most recently saved conflict recovery copy. This replacement will sync to your other devices. Export a backup first."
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
                action = null
            }) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = { action = null }) { Text("Cancel") } },
        )
    }
}
