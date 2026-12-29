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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val AuthBackground = Color(0xFF0A1220)
private val AuthSurface = Color(0xFF111D2E)
private val AuthFieldSurface = Color(0xFF0D1828)
private val AuthAccent = Color(0xFF5B91F5)
private val AuthText = Color(0xFFF3F6FC)
private val AuthSecondary = Color(0xFF9BAAC0)
private val AuthError = Color(0xFFFF9292)

/**
 * Product-style sign-in and account creation screen.
 * Authentication uses email + password; no email OTP flow is shown here.
 */
@Composable
fun PhoneFinderAuthScreen(
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    message: String? = null,
    onLogin: (email: String, password: String) -> Unit,
    onSignup: (name: String, email: String, password: String, securityCode: String) -> Unit,
    onContinueWithoutAccount: () -> Unit
) {
    var isSignup by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var securityCode by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var hideServerMessage by remember { mutableStateOf(false) }

    fun emailIsValid(): Boolean =
        android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()

    fun submit() {
        localError = null
        hideServerMessage = false
        val cleanEmail = email.trim()

        if (isSignup && name.trim().isEmpty()) {
            localError = "Please enter your name."
            return
        }
        if (!emailIsValid()) {
            localError = "Check the email address and try again."
            return
        }
        if (isSignup && securityCode.length !in 6..12) {
            localError = "Create a security code with 6–12 letters or numbers."
            return
        }
        if (password.length < 8 || password.length > 72) {
            localError = "Use a password between 8 and 72 characters."
            return
        }

        if (isSignup) onSignup(name.trim(), cleanEmail, password, securityCode)
        else onLogin(cleanEmail, password)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AuthBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 25.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(12.dp))

            // Compact brand header: recognisable without a decorative splash screen.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(AuthAccent.copy(alpha = .15f))
                        .border(1.dp, AuthAccent.copy(alpha = .5f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("PF", color = AuthAccent, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(11.dp))
                Column {
                    Text("PHONE FINDER", color = AuthText, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text("YOUR DEVICE COMPANION", color = AuthSecondary, fontSize = 8.sp, letterSpacing = 1.35.sp)
                }
            }

            Spacer(Modifier.height(42.dp))

            Text(
                if (isSignup) "Create your account" else "Welcome back",
                modifier = Modifier.fillMaxWidth(),
                color = AuthText,
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Start
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (isSignup) "Set up an account to keep your devices connected."
                else "Sign in to manage your connected devices.",
                modifier = Modifier.fillMaxWidth(),
                color = AuthSecondary,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                textAlign = TextAlign.Start
            )

            Spacer(Modifier.height(26.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(21.dp))
                    .background(AuthSurface)
                    .border(1.dp, Color.White.copy(alpha = .08f), RoundedCornerShape(21.dp))
                    .padding(19.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                if (isSignup) {
                    AuthField(
                        value = name,
                        onValueChange = { name = it; localError = null; hideServerMessage = true },
                        label = "Full name",
                        keyboard = KeyboardType.Text,
                        capitalization = KeyboardCapitalization.Words
                    )
                }

                AuthField(
                    value = email,
                    onValueChange = { email = it; localError = null; hideServerMessage = true },
                    label = "Email address",
                    keyboard = KeyboardType.Email,
                    capitalization = KeyboardCapitalization.None
                )

                if (isSignup) {
                    AuthField(
                        value = securityCode,
                        onValueChange = { securityCode = it.filter(Char::isLetterOrDigit).take(12); localError = null; hideServerMessage = true },
                        label = "Create security code (6–12 characters)",
                        keyboard = KeyboardType.Ascii,
                        visual = PasswordVisualTransformation()
                    )
                    Text("Use this code later with your account email to check Lost Phone Status.", color = AuthSecondary, fontSize = 11.sp)
                }

                AuthField(
                    value = password,
                    onValueChange = { password = it; localError = null; hideServerMessage = true },
                    label = "Password",
                    keyboard = KeyboardType.Password,
                    visual = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = {
                        TextButton(
                            onClick = { passwordVisible = !passwordVisible },
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(
                                if (passwordVisible) "HIDE" else "SHOW",
                                color = AuthAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                )

                val visibleMessage = localError ?: if (hideServerMessage) null else message
                if (!visibleMessage.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(AuthError.copy(alpha = .09f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("!", color = AuthError, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(Modifier.width(9.dp))
                        Text(visibleMessage, color = AuthError, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                }

                Button(
                    onClick = ::submit,
                    enabled = !loading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(53.dp),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AuthAccent,
                        disabledContainerColor = AuthAccent.copy(alpha = .55f)
                    )
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(19.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            if (isSignup) "Create account" else "Sign in",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isSignup) "Already have an account?" else "New to Phone Finder?",
                        color = AuthSecondary,
                        fontSize = 12.sp
                    )
                    TextButton(
                        onClick = {
                            isSignup = !isSignup
                            localError = null
                            hideServerMessage = true
                            password = ""
                            securityCode = ""
                            passwordVisible = false
                        },
                        enabled = !loading,
                        contentPadding = PaddingValues(start = 5.dp, end = 5.dp)
                    ) {
                        Text(
                            if (isSignup) "Sign in" else "Create account",
                            color = AuthAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(Modifier.height(23.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = Color.White.copy(alpha = .12f))
                Text("  OR  ", color = AuthSecondary, fontSize = 10.sp, letterSpacing = 1.sp)
                HorizontalDivider(modifier = Modifier.weight(1f), color = Color.White.copy(alpha = .12f))
            }

            Spacer(Modifier.height(13.dp))

            OutlinedButton(
                onClick = onContinueWithoutAccount,
                enabled = !loading,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(13.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .18f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AuthText)
            ) {
                Text("Continue as guest", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }

            Spacer(Modifier.height(11.dp))
            Text(
                "Guest mode includes basic Bluetooth discovery and connection. Sign in for Map, Lost Mode and History.",
                modifier = Modifier.fillMaxWidth(),
                color = AuthSecondary.copy(alpha = .85f),
                fontSize = 11.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(22.dp))
            Text(
                "PHONE FINDER  •  DEVICE DISCOVERY",
                color = AuthSecondary.copy(alpha = .65f),
                fontSize = 9.sp,
                letterSpacing = 1.2.sp
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboard: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    visual: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboard,
            capitalization = capitalization,
            autoCorrect = keyboard == KeyboardType.Text
        ),
        visualTransformation = visual,
        trailingIcon = trailing,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = AuthText,
            unfocusedTextColor = AuthText,
            focusedContainerColor = AuthFieldSurface,
            unfocusedContainerColor = AuthFieldSurface,
            disabledContainerColor = AuthFieldSurface,
            errorContainerColor = AuthFieldSurface,
            focusedBorderColor = AuthAccent,
            unfocusedBorderColor = Color.White.copy(alpha = .15f),
            focusedLabelColor = AuthAccent,
            unfocusedLabelColor = AuthSecondary,
            cursorColor = AuthAccent
        )
    )
}
