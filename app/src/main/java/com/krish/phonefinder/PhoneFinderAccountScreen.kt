package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PhoneFinderAccountScreen(
    name: String,
    email: String,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxSize().background(Color(0xFF080F20)).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(shape = RoundedCornerShape(24.dp), color = Color(0xFF3478F6).copy(alpha = .16f)) {
            Text("◎", modifier = Modifier.padding(22.dp), color = Color(0xFF75A7FF), fontSize = 42.sp)
        }
        Spacer(Modifier.height(20.dp))
        Text("Account connected", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(name.ifBlank { "Phone Finder user" }, color = Color.White, fontSize = 17.sp)
        Text(email, color = Color(0xFFA3B1C8), fontSize = 13.sp)
        Spacer(Modifier.height(28.dp))
        Text("Your local BLE and location features remain available independently of this account.", color = Color(0xFFA3B1C8), fontSize = 13.sp)
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onLogout, shape = RoundedCornerShape(14.dp)) {
            Text("Sign out", color = Color.White)
        }
    }
}
