package com.krish.phonefinder

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class RelayDetectionUi(
    val deviceKey: String,
    val token: String,
    val rssi: Int,
    val detectedAt: Long,
    val status: String
)

@Composable
fun CommunityRelayScreen(
    enabled: Boolean,
    loading: Boolean,
    message: String?,
    onToggle: (Boolean) -> Unit,
    onOpenMap: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var detections by remember { mutableStateOf<List<RelayDetectionUi>>(emptyList()) }

    LaunchedEffect(enabled) {
        while (enabled) {
            detections = readRelayDetections(context)
            delay(1500)
        }
        detections = readRelayDetections(context)
    }

    Column(
        modifier.fillMaxSize().background(Color(0xFF080F20))
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Community Relay", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(
            "This phone quietly scans for nearby Phone Finder lost-phone signals.",
            color = Color(0xFFA3B1C8), fontSize = 13.sp
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111D34)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (enabled) "Relay is enabled" else "Relay is disabled",
                    color = if (enabled) Color(0xFF12B886) else Color.White,
                    fontSize = 18.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    "When enabled, this phone scans for real BLE beacons. A detected signal appears below and triggers a phone notification.",
                    color = Color(0xFFA3B1C8), fontSize = 12.sp, lineHeight = 18.sp
                )
                Button(onClick = { onToggle(!enabled) }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                    Text(if (enabled) "Disable Community Relay" else "Enable Community Relay")
                }
                if (loading) CircularProgressIndicator(color = Color(0xFF75A7FF), modifier = Modifier.size(22.dp))
                if (!message.isNullOrBlank()) {
                    Text(message, color = Color(0xFFFFB4A8), fontSize = 12.sp)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111D34)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("BLE Signal Detection", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Surface(
                        color = if (enabled) Color(0xFF123D35) else Color(0xFF293449),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            if (enabled) "SCANNING" else "OFF",
                            color = if (enabled) Color(0xFF45D6A5) else Color(0xFFA3B1C8),
                            fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                if (detections.isEmpty()) {
                    Text(
                        if (enabled) "No Phone Finder signal detected yet. Keep Bluetooth on and bring the Lost Mode phone nearby."
                        else "Enable Community Relay to start detecting nearby lost-phone signals.",
                        color = Color(0xFFA3B1C8), fontSize = 12.sp, lineHeight = 18.sp
                    )
                } else {
                    val phones = detections
                        .groupBy { it.deviceKey.ifBlank { it.token } }
                        .values
                        .map { records -> records.maxByOrNull { it.detectedAt }!! to records.size }
                        .sortedByDescending { it.first.detectedAt }

                    phones.forEachIndexed { index, (latest, count) ->
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("LOST PHONE ${index + 1}", color = Color(0xFF45D6A5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("Signal strength: ${latest.rssi} dBm", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("Last detected: ${formatRelayTime(latest.detectedAt)}", color = Color(0xFFA3B1C8), fontSize = 12.sp)
                            Text("Detections: $count", color = Color(0xFFA3B1C8), fontSize = 12.sp)
                            Text("Status: ${latest.status}", color = Color(0xFF75A7FF), fontSize = 12.sp, lineHeight = 18.sp)
                            Button(
                                onClick = { onOpenMap(latest.deviceKey.ifBlank { latest.token }) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Show this phone in Map")
                            }
                        }
                        if (index != phones.lastIndex) HorizontalDivider(color = Color(0xFF293449))
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111D34)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Detection History", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (detections.isEmpty()) {
                    Text("Real detections will appear here automatically.", color = Color(0xFFA3B1C8), fontSize = 12.sp)
                } else {
                    val groupedDevices = detections
                        .groupBy { it.deviceKey.ifBlank { it.token } }
                        .values
                        .map { records -> records.maxByOrNull { it.detectedAt }!! to records.size }
                        .sortedByDescending { it.first.detectedAt }

                    groupedDevices.forEachIndexed { index, (latestForDevice, detectionCount) ->
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Lost Phone ${index + 1}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("${latestForDevice.rssi} dBm", color = Color(0xFF75A7FF), fontSize = 12.sp)
                            }
                            Text("Device ID: ${latestForDevice.token}", color = Color(0xFFA3B1C8), fontSize = 10.sp)
                            Text("Last detected: ${formatRelayTime(latestForDevice.detectedAt)}", color = Color(0xFFA3B1C8), fontSize = 10.sp)
                            Text("Total detections: ${detectionCount}", color = Color(0xFFA3B1C8), fontSize = 10.sp)
                            Text(latestForDevice.status, color = Color(0xFF45D6A5), fontSize = 11.sp)
                        }
                        if (index != groupedDevices.lastIndex) {
                            HorizontalDivider(color = Color(0xFF293449))
                        }
                    }
                }
            }
        }

        Text(
            "Note: Bluetooth detection confirms a nearby Phone Finder beacon. GPS location is saved separately when a location fix is available. Android notification permission must be allowed for popup alerts.",
            color = Color(0xFFA3B1C8), fontSize = 11.sp, lineHeight = 17.sp
        )
    }
}

private fun readRelayDetections(context: Context): List<RelayDetectionUi> {
    val prefs = context.getSharedPreferences("phone_finder_relay_detection_history", Context.MODE_PRIVATE)
    val array = runCatching { JSONArray(prefs.getString("detections", "[]") ?: "[]") }
        .getOrElse { JSONArray() }
    return (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        RelayDetectionUi(
            deviceKey = item.optString("deviceKey", item.optString("token", "Unknown")),
            token = item.optString("token", "Unknown"),
            rssi = item.optInt("rssi"),
            detectedAt = item.optLong("detectedAt"),
            status = item.optString("status", "Detected")
        )
    }
}

private fun formatRelayTime(timestamp: Long): String =
    SimpleDateFormat("dd MMM, hh:mm:ss a", Locale.getDefault()).format(Date(timestamp))
