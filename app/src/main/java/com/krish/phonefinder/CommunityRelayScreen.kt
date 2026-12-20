package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CommunityRelayScreen(
    enabled: Boolean,
    loading: Boolean,
    message: String?,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxSize().background(Color(0xFF080F20))
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Community Relay", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Help other Phone Finder users locate a lost device when its Bluetooth beacon is nearby.",
            color = Color(0xFFA3B1C8), fontSize = 13.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111D34)), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (enabled) "Relay is enabled" else "Relay is disabled",
                    color = if (enabled) Color(0xFF12B886) else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("When enabled, this phone scans for Phone Finder BLE beacons. If one is detected, this phone's approximate current location, signal strength and detection time are sent to Phone Finder over HTTPS.",
                    color = Color(0xFFA3B1C8), fontSize = 12.sp, lineHeight = 18.sp)
                Text("Your location is shared only for a matching active Lost Mode sighting. Relay records expire automatically after 7 days. You can turn this off at any time.",
                    color = Color(0xFFA3B1C8), fontSize = 12.sp, lineHeight = 18.sp)
                Button(onClick = { onToggle(!enabled) }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                    Text(if (enabled) "Disable Community Relay" else "Enable Community Relay")
                }
                if (loading) CircularProgressIndicator(color = Color(0xFF75A7FF), modifier = Modifier.size(22.dp))
                if (!message.isNullOrBlank()) Text(message, color = Color(0xFFFFB4A8), fontSize = 12.sp)
            }
        }
        Text("Relay requires a signed-in account, Bluetooth scanning, location permission and an active visible Android foreground-service notification. It cannot detect a phone that is fully powered off or has Bluetooth disabled.",
            color = Color(0xFFA3B1C8), fontSize = 12.sp, lineHeight = 18.sp)
    }
}