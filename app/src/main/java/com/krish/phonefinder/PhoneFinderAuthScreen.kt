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

/** Email/password authentication without email OTP. */
@Composable
fun PhoneFinderAuthScreen(
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    message: String? = null,
    onLogin: (email: String, password: String) -> Unit,
    onSignup: (name: String, email: String, password: String) -> Unit,
    onContinueWithoutAccount: () -> Unit
) {
    var page by remember { mutableStateOf("login") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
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
                if (page == "signup") "Create your account" else "Welcome back",
                color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (page == "signup") "Create an account with your email and password."
                else "Sign in to access your connected-device account.",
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
                if (page == "signup") AuthField(name, { name = it }, "Your name")
                AuthField(email, { email = it }, "Email address", keyboard = KeyboardType.Email)
                AuthField(
                    password, { password = it }, "Password", keyboard = KeyboardType.Password,
                    visual = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = {
                        TextButton(onClick = { passwordVisible = !passwordVisible }) {
                            Text(if (passwordVisible) "HIDE" else "SHOW", color = AuthBlue, fontSize = 10.sp)
                        }
                    }
                )

                val errorText = localError ?: message
                if (!errorText.isNullOrBlank()) {
                    Text(errorText, color = Color(0xFFFF8D8D), fontSize = 12.sp)
                }

                Button(
                    onClick = {
                        localError = null
                        if (!validEmail()) localError = "Enter a valid email address."
                        else if (!validatePassword()) Unit
                        else if (page == "signup") {
                            if (name.isBlank()) localError = "Enter your name."
                            else onSignup(name.trim(), email.trim(), password)
                        } else onLogin(email.trim(), password)
                    },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AuthBlue)
                ) {
                    if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    else Text(if (page == "login") "Sign In" else "Create Account", fontWeight = FontWeight.Bold)
                }

                TextButton(onClick = {
                    page = if (page == "login") "signup" else "login"
                    password = ""
                    localError = null
                }) {
                    Text(if (page == "login") "Create new account" else "Back to sign in", color = AuthBlue)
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
