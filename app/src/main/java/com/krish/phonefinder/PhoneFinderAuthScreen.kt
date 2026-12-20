package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val AuthNavy = Color(0xFF080F1E)
private val AuthPanel = Color(0xFF111D31)
private val AuthBlue = Color(0xFF4C8DFF)
private val AuthMuted = Color(0xFF9AAAC2)

/**
 * Standalone authentication UI. Network calls and token storage are deliberately
 * injected as callbacks so the existing BLE/local app flow is not coupled to auth.
 */
@Composable
fun PhoneFinderAuthScreen(
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    message: String? = null,
    onLogin: (email: String, password: String) -> Unit,
    onRequestSignupOtp: (email: String, onResult: (Boolean, String?) -> Unit) -> Unit,
    onVerifySignupOtp: (email: String, name: String, password: String, code: String) -> Unit,
    onRequestPasswordOtp: (email: String, onResult: (Boolean, String?) -> Unit) -> Unit,
    onResetPassword: (email: String, code: String, newPassword: String) -> Unit,
    onContinueWithoutAccount: () -> Unit
) {
    var page by remember { mutableStateOf("login") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var otpRequested by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    fun validEmail() = android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    fun validatePassword(): Boolean {
        if (password.length !in 8..72) {
            localError = "Password must contain 8–72 characters."
            return false
        }
        return true
    }

    Box(
        modifier = modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF101F3A), AuthNavy, Color(0xFF070B14)))
        )
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(76.dp).clip(RoundedCornerShape(24.dp))
                    .background(AuthBlue.copy(alpha = .16f))
                    .border(1.dp, AuthBlue.copy(alpha = .45f), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("⌖", color = AuthBlue, fontSize = 42.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(16.dp))
            Text("PHONE FINDER", color = Color.White, fontSize = 13.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            Text(
                when (page) {
                    "signup" -> if (otpRequested) "Verify your email" else "Create your account"
                    "forgot" -> if (otpRequested) "Reset your password" else "Forgot password?"
                    else -> "Welcome back"
                },
                color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when (page) {
                    "signup" -> "A safer way to keep your own devices connected."
                    "forgot" -> "We’ll send a one-time code to your email."
                    else -> "Sign in to access your connected-device account."
                },
                color = AuthMuted, fontSize = 13.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(26.dp))

            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                    .background(AuthPanel.copy(alpha = .96f))
                    .border(1.dp, Color.White.copy(alpha = .09f), RoundedCornerShape(26.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                if (page == "signup" && !otpRequested) {
                    AuthField(name, { name = it }, "Your name")
                }
                AuthField(email, { email = it }, "Email address", keyboard = KeyboardType.Email)
                if (page == "login" || (page == "signup" && !otpRequested)) {
                    AuthField(password, { password = it }, "Password", keyboard = KeyboardType.Password,
                        visual = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailing = {
                            TextButton(onClick = { passwordVisible = !passwordVisible }) {
                                Text(if (passwordVisible) "HIDE" else "SHOW", color = AuthBlue, fontSize = 10.sp)
                            }
                        })
                }
                if (otpRequested) {
                    AuthField(code, { code = it.filter(Char::isDigit).take(6) }, "6-digit email code", keyboard = KeyboardType.Number)
                }
                if (page == "forgot" && otpRequested) {
                    AuthField(password, { password = it }, "New password", keyboard = KeyboardType.Password, visual = PasswordVisualTransformation())
                }

                val errorText = localError ?: message
                if (!errorText.isNullOrBlank()) {
                    Text(errorText, color = Color(0xFFFF8D8D), fontSize = 12.sp)
                }

                Button(
                    onClick = {
                        localError = null
                        when (page) {
                            "login" -> {
                                if (!validEmail()) localError = "Enter a valid email address."
                                else if (password.isBlank()) localError = "Enter your password."
                                else onLogin(email.trim(), password)
                            }
                            "signup" -> if (!otpRequested) {
                                if (name.isBlank()) localError = "Enter your name."
                                else if (!validEmail()) localError = "Enter a valid email address."
                                else if (validatePassword()) onRequestSignupOtp(email.trim()) { success, responseMessage ->
                                    if (success) { otpRequested = true; localError = null }
                                    else localError = responseMessage ?: "Could not send verification code."
                                }
                            } else {
                                if (!code.matches(Regex("\\d{6}"))) localError = "Enter the 6-digit code."
                                else if (validatePassword()) onVerifySignupOtp(email.trim(), name.trim(), password, code)
                            }
                            else -> if (!otpRequested) {
                                if (!validEmail()) localError = "Enter a valid email address."
                                else onRequestPasswordOtp(email.trim()) { success, responseMessage ->
                                    if (success) { otpRequested = true; localError = null }
                                    else localError = responseMessage ?: "Could not send reset code."
                                }
                            } else {
                                if (!code.matches(Regex("\\d{6}"))) localError = "Enter the 6-digit code."
                                else if (validatePassword()) onResetPassword(email.trim(), code, password)
                            }
                        }
                    },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AuthBlue)
                ) {
                    if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    else Text(
                        when (page) {
                            "login" -> "Sign In"
                            "signup" -> if (otpRequested) "Verify & Create Account" else "Send Verification Code"
                            else -> if (otpRequested) "Update Password" else "Send Reset Code"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }

                if (page == "login") {
                    TextButton(onClick = { page = "forgot"; otpRequested = false; code = ""; password = ""; localError = null }) {
                        Text("Forgot password?", color = AuthBlue)
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = .1f))
                    OutlinedButton(
                        onClick = { page = "signup"; otpRequested = false; code = ""; localError = null },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(15.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, AuthBlue.copy(alpha = .55f))
                    ) { Text("Create new account", color = Color.White) }
                } else {
                    TextButton(onClick = { page = "login"; otpRequested = false; code = ""; password = ""; localError = null }) {
                        Text("Back to sign in", color = AuthBlue)
                    }
                    if (otpRequested) {
                        TextButton(onClick = {
                            localError = null
                            if (page == "signup") onRequestSignupOtp(email.trim()) { success, responseMessage ->
                                if (!success) localError = responseMessage ?: "Could not resend verification code."
                            } else onRequestPasswordOtp(email.trim()) { success, responseMessage ->
                                if (!success) localError = responseMessage ?: "Could not resend reset code."
                            }
                        }) { Text("Resend code", color = AuthMuted) }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF35C995)))
                Spacer(Modifier.width(8.dp))
                Text("SECURE  •  PRIVATE  •  CONSENT-BASED", color = AuthMuted, fontSize = 9.sp, letterSpacing = 1.sp)
            }
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onContinueWithoutAccount) {
                Text("Continue as Guest", color = AuthMuted, fontSize = 13.sp)
            }
            Text("Guest access: basic Bluetooth discovery and connection. Sign in to unlock Map, Lost Mode, History and account features.", color = AuthMuted.copy(alpha = .75f), fontSize = 11.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboard: KeyboardType = KeyboardType.Text,
    visual: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = visual,
        trailingIcon = trailing,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            // Keep the field surface consistently dark, including after Android autofill.
            focusedContainerColor = AuthPanel,
            unfocusedContainerColor = AuthPanel,
            disabledContainerColor = AuthPanel,
            errorContainerColor = AuthPanel,
            focusedBorderColor = AuthBlue,
            unfocusedBorderColor = Color.White.copy(alpha = .18f),
            focusedLabelColor = AuthBlue,
            unfocusedLabelColor = AuthMuted,
            cursorColor = AuthBlue
        )
    )
}
