package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PhoneFinderAccountScreen(
    name: String,
    email: String,
    onLogout: () -> Unit,
    onChangePassword: (String, String) -> Unit,
    onSaveSecurityCode: (String) -> Unit,
    onDeleteAccount: (String) -> Unit,
    loading: Boolean = false,
    securityCodeLoading: Boolean = false,
    message: String? = null,
    modifier: Modifier = Modifier
) {
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var recoveryCode by remember { mutableStateOf("") }
    var confirmDeletePassword by remember { mutableStateOf("") }
    var localMessage by remember { mutableStateOf<String?>(null) }
    var securityCodeMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(securityCodeLoading, message) {
        if (!securityCodeLoading && message != null &&
            (message.contains("security code", ignoreCase = true) ||
             message.contains("recovery", ignoreCase = true))) {
            securityCodeMessage = message
            if (message.contains("saved", ignoreCase = true)) recoveryCode = ""
        }
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Column(
        modifier.fillMaxSize().background(Color(0xFF080F20)).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(shape = RoundedCornerShape(24.dp), color = Color(0xFF3478F6).copy(alpha = .16f)) {
            Text("◎", modifier = Modifier.padding(22.dp), color = Color(0xFF75A7FF), fontSize = 42.sp)
        }
        Text("Account", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(name.ifBlank { "Phone Finder user" }, color = Color.White, fontSize = 17.sp)
        Text(email, color = Color(0xFFA3B1C8), fontSize = 13.sp)
        Text("Your account syncs registered device details and opted-in Lost Mode location history.", color = Color(0xFFA3B1C8), fontSize = 12.sp)
        HorizontalDivider(color = Color.White.copy(alpha = .12f))
        Text("Change password", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = currentPassword, onValueChange = { currentPassword = it; localMessage = null },
            modifier = Modifier.fillMaxWidth(), label = { Text("Current password") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        OutlinedTextField(
            value = newPassword, onValueChange = { newPassword = it; localMessage = null },
            modifier = Modifier.fillMaxWidth(), label = { Text("New password (8–72 characters)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        Button(
            onClick = {
                if (currentPassword.isBlank() || newPassword.length !in 8..72) {
                    localMessage = "Enter your current password and a new password of at least 8 characters."
                } else {
                    localMessage = null
                    onChangePassword(currentPassword, newPassword)
                    currentPassword = ""
                    newPassword = ""
                }
            },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) { Text("Update password") }

        HorizontalDivider(color = Color.White.copy(alpha = .12f))
        Text("Lost Phone Status security code", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth())
        Text("This single code works with your account email to check all registered phones.", color = Color(0xFFA3B1C8), fontSize = 11.sp)
        OutlinedTextField(
            value = recoveryCode,
            onValueChange = { recoveryCode = it.filter(Char::isLetterOrDigit).take(12); securityCodeMessage = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Create / update security code (6–12 characters)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
        )
        Button(
            onClick = {
                if (recoveryCode.length !in 6..12) securityCodeMessage = "Security code must contain 6–12 letters or numbers."
                else { securityCodeMessage = null; onSaveSecurityCode(recoveryCode) }
            },
            enabled = !loading && !securityCodeLoading && recoveryCode.length in 6..12,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) { Text(if (securityCodeLoading) "Saving security code..." else "Save security code") }
        if (!securityCodeMessage.isNullOrBlank()) {
            Text(
                securityCodeMessage!!,
                color = if (securityCodeMessage!!.contains("saved", ignoreCase = true) ||
                    securityCodeMessage!!.contains("success", ignoreCase = true))
                    Color(0xFF42D392) else Color(0xFFFFA0A0),
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth()
            )
        }
        HorizontalDivider(color = Color.White.copy(alpha = .12f))
        Text("Account security", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = confirmDeletePassword, onValueChange = { confirmDeletePassword = it; localMessage = null },
            modifier = Modifier.fillMaxWidth(), label = { Text("Password to delete account") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        OutlinedButton(
            onClick = { showDeleteConfirm = true },
            enabled = !loading && confirmDeletePassword.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF9292))
        ) { Text("Delete account and cloud data") }

        val shownMessage = localMessage ?: message
        if (!shownMessage.isNullOrBlank()) {
            val isSuccess = shownMessage.contains("saved", ignoreCase = true) || shownMessage.contains("success", ignoreCase = true)
            Text(shownMessage, color = if (isSuccess) Color(0xFF42D392) else Color(0xFFFFA0A0), fontSize = 12.sp)
        }
        if (loading) CircularProgressIndicator(color = Color(0xFF75A7FF), modifier = Modifier.size(22.dp))
        OutlinedButton(onClick = onLogout, enabled = !loading, shape = RoundedCornerShape(14.dp)) {
            Text("Sign out", color = Color.White)
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete your account?") },
            text = { Text("This permanently deletes your Phone Finder account, registered cloud devices, Lost Mode status and cloud location history. Local phone data is not deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteAccount(confirmDeletePassword)
                    confirmDeletePassword = ""
                }) { Text("Delete permanently", color = Color(0xFFD9485F)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
