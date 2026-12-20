package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun DevicesScreen(
    isDark: Boolean,
    cloudDevices: List<String> = emptyList(),
    onRemoteLocationReceived: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize().background(if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC))
    ) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isDark) Color(0xFF111D34) else Color.White
            )
        ) {
            Column(Modifier.fillMaxWidth().padding(15.dp)) {
                Text("Your registered phones", color = if (isDark) Color.White else Color(0xFF17243A), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(5.dp))
                if (cloudDevices.isEmpty()) {
                    Text("Sign in to sync this phone with your account.", color = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D), fontSize = 11.sp)
                } else {
                    cloudDevices.forEach { device ->
                        Text("•  $device", color = if (isDark) Color(0xFFDCE6F7) else Color(0xFF26354B), fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
        }
        BleControls(
            isDark = isDark,
            onRemoteLocationReceived = onRemoteLocationReceived,
            modifier = Modifier.weight(1f)
        )
    }
}
