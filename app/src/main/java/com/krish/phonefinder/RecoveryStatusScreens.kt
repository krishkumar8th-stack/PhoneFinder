package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

@Composable
fun MyStatusScreen(
    devices: JSONArray,
    loading: Boolean,
    message: String?,
    isDark: Boolean,
    accountEmail: String,
    securityCodeSet: Boolean,
    onRefresh: () -> Unit,
    onOpenMap: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val ink = if (isDark) Color.White else Color(0xFF17243A)
    val muted = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)

    Column(modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("My Status", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Account: $accountEmail", color = muted, fontSize = 12.sp)
        Text(if (securityCodeSet) "Recovery security code is set." else "Set a recovery security code in Account.", color = if (securityCodeSet) Color(0xFF45D6A5) else Color(0xFFFFB86B), fontSize = 12.sp)
        Text("Your registered phones and their recovery information.", color = muted, fontSize = 12.sp)
        OutlinedButton(onClick = onRefresh, enabled = !loading, modifier = Modifier.fillMaxWidth()) { Text("Refresh status") }
        if (loading) CircularProgressIndicator()
        if (!message.isNullOrBlank()) Text(message, color = Color(0xFF75A7FF), fontSize = 12.sp)
        if (devices.length() == 0) {
            Text("No registered phones found on this account yet.", color = muted, fontSize = 13.sp)
        }
        for (index in 0 until devices.length()) {
            val device = devices.optJSONObject(index) ?: continue
            val id = device.optString("deviceId")
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(device.optString("deviceName", "Registered phone"), color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(if (device.optBoolean("lostModeActive")) "Lost Mode: ACTIVE" else "Lost Mode: OFF", color = if (device.optBoolean("lostModeActive")) Color(0xFF45D6A5) else muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("Direct GPS updates: ${device.optInt("directLocationCount")}  •  Relay sightings: ${device.optInt("relaySightingCount")}", color = muted, fontSize = 11.sp)
                    device.optJSONObject("latestDirectLocation")?.let { latest ->
                        Text("Latest direct GPS: ${latest.optDouble("latitude")}, ${latest.optDouble("longitude")}", color = muted, fontSize = 10.sp)
                    }
                    device.optJSONObject("latestRelaySighting")?.let { latest ->
                        Text("Latest finder detection (approx.): ${latest.optDouble("latitude")}, ${latest.optDouble("longitude")}", color = muted, fontSize = 10.sp)
                    }
                    OutlinedButton(onClick = { onOpenMap(id) }, modifier = Modifier.fillMaxWidth()) { Text("Open this phone's map feed") }
                }
            }
        }
    }
}

@Composable
fun LostPhoneStatusScreen(
    isDark: Boolean,
    loading: Boolean,
    message: String?,
    result: JSONObject?,
    localLatitude: Double?,
    localLongitude: Double?,
    onVerify: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val ink = if (isDark) Color.White else Color(0xFF17243A)
    val muted = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)
    var email by remember { mutableStateOf("") }
    var securityCode by remember { mutableStateOf("") }
    var selectedDeviceId by remember { mutableStateOf("") }
    var showFullScreenMap by remember { mutableStateOf(false) }

    val devices = result?.optJSONArray("devices") ?: JSONArray()
    val selectedDevice = remember(result, selectedDeviceId) {
        (0 until devices.length()).mapNotNull { devices.optJSONObject(it) }
            .firstOrNull { it.optString("deviceId") == selectedDeviceId }
            ?: (0 until devices.length()).mapNotNull { devices.optJSONObject(it) }
                .firstOrNull { it.optBoolean("lostModeActive") }
            ?: devices.optJSONObject(0)
    }
    val selectedLostModeActive = selectedDevice?.optBoolean("lostModeActive") == true

    val points = remember(result, selectedDeviceId) {
        val all = mutableListOf<PhoneFinderMapPoint>()
        val locations = selectedDevice?.optJSONArray("locations") ?: JSONArray()
        for (i in 0 until locations.length()) {
            val item = locations.optJSONObject(i) ?: continue
            val lat = item.optDouble("latitude", Double.NaN)
            val lon = item.optDouble("longitude", Double.NaN)
            val time = parseStatusTime(item.optString("recordedAt"))
            if (lat.isFinite() && lon.isFinite() && time > 0L) all.add(PhoneFinderMapPoint(lat, lon, time, "LIVE"))
        }
        val sightings = selectedDevice?.optJSONArray("sightings") ?: JSONArray()
        for (i in 0 until sightings.length()) {
            val item = sightings.optJSONObject(i) ?: continue
            val lat = item.optDouble("latitude", Double.NaN)
            val lon = item.optDouble("longitude", Double.NaN)
            val time = parseStatusTime(item.optString("seenAt"))
            val accuracy = item.optDouble("accuracyMeters", Double.NaN).takeIf { it.isFinite() }
            if (lat.isFinite() && lon.isFinite() && time > 0L) all.add(PhoneFinderMapPoint(lat, lon, time, "RELAY", accuracy))
        }
        all.distinctBy { "${it.source}:${it.timestamp}:${it.latitude}:${it.longitude}" }.sortedBy { it.timestamp }.takeLast(200)
    }
    val latestLivePoint = points.lastOrNull { it.source == "LIVE" }
    val latestRelayPoint = points.lastOrNull { it.source == "RELAY" }
    val livePointIsFresh = latestLivePoint != null &&
        System.currentTimeMillis() - latestLivePoint.timestamp <= 30_000L
    val latestPhonePoint = if (livePointIsFresh) latestLivePoint else latestRelayPoint

    Column(modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("Lost Phone Status", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Enter the account email and security code to see its registered phones.", color = muted, fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = email, onValueChange = { email = it.trim().take(254) }, label = { Text("Account email address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = securityCode, onValueChange = { securityCode = it.take(12) }, label = { Text("Security code") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = { onVerify(email.trim(), securityCode) }, enabled = !loading && email.contains("@") && securityCode.length in 6..12, modifier = Modifier.fillMaxWidth()) {
                    Text(if (loading) "Checking…" else "Check Lost Phone Status")
                }
            }
        }
        if (!message.isNullOrBlank()) Text(message, color = Color(0xFF75A7FF), fontSize = 12.sp)
        if (result != null) {
            Text("Select a registered phone", color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (devices.length() == 0) {
                Text("No registered phones found for this account.", color = muted, fontSize = 12.sp)
            }
            for (index in 0 until devices.length()) {
                val device = devices.optJSONObject(index) ?: continue
                val id = device.optString("deviceId")
                val active = device.optBoolean("lostModeActive")
                OutlinedButton(
                    onClick = { selectedDeviceId = id },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (selectedDevice?.optString("deviceId") == id) Color(0xFF45D6A5) else ink
                    )
                ) {
                    Text("${device.optString("deviceName", "Registered phone")}  •  ${if (active) "LOST MODE ON" else "Lost Mode OFF"}")
                }
            }
            if (selectedDevice != null) {
                Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(selectedDevice.optString("deviceName", "Lost phone"), color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("Account email: ${result.optJSONObject("account")?.optString("email").orEmpty()}", color = muted, fontSize = 11.sp)
                        Text(if (selectedLostModeActive) "Lost Mode: ACTIVE" else "Lost Mode: OFF", color = if (selectedLostModeActive) Color(0xFF45D6A5) else muted, fontWeight = FontWeight.SemiBold)
                        Text("Direct GPS points: ${selectedDevice.optJSONArray("locations")?.length() ?: 0}", color = muted, fontSize = 12.sp)
                        Text("Community Relay sightings: ${selectedDevice.optJSONArray("sightings")?.length() ?: 0}", color = muted, fontSize = 12.sp)
                        Text(
                            if (livePointIsFresh) "● LIVE • Direct GPS received within 30 seconds"
                            else if (latestRelayPoint != null) "● LAST SEEN • Community Relay (approximate)"
                            else if ((selectedDevice.optJSONArray("locations")?.length() ?: 0) > 0) "No recent GPS update • last location is older than 30 seconds"
                            else "Waiting for the phone's first GPS update",
                            color = if (livePointIsFresh) Color(0xFF45D6A5) else Color(0xFFFFB86B),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (points.isNotEmpty() || (localLatitude != null && localLongitude != null)) {
                    Text("Location map & history", color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = { showFullScreenMap = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("⛶ Open Full Screen Map")
                    }
                    PhoneFinderMap(
                        localLatitude = localLatitude,
                        localLongitude = localLongitude,
                        remoteLatitude = latestPhonePoint?.latitude,
                        remoteLongitude = latestPhonePoint?.longitude,
                        locationHistory = points,
                        isTracking = selectedLostModeActive,
                        isDark = isDark,
                        modifier = Modifier.fillMaxWidth().height(360.dp)
                    )
                    Text("LIVE = direct GPS from the selected phone. RELAY = approximate finder-phone location, not the exact lost-phone location.", color = muted, fontSize = 11.sp, lineHeight = 16.sp)
                } else {
                    Text("Waiting for a GPS fix from this phone. The map appears when a location is available.", color = muted, fontSize = 12.sp)
                }
            }
        }
    }

    if (showFullScreenMap && selectedDevice != null) {
        Dialog(
            onDismissRequest = { showFullScreenMap = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = bg
            ) {
                Column(Modifier.fillMaxSize().padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text("Live location map", color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { showFullScreenMap = false }) { Text("Close") }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (index in 0 until devices.length()) {
                            val device = devices.optJSONObject(index) ?: continue
                            val id = device.optString("deviceId")
                            FilterChip(
                                selected = selectedDevice.optString("deviceId") == id,
                                onClick = { selectedDeviceId = id },
                                label = {
                                    Text(
                                        device.optString("deviceName", "Phone") +
                                            if (device.optBoolean("lostModeActive")) " • ON" else " • OFF"
                                    )
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (selectedLostModeActive) "LOST MODE ACTIVE • Direct GPS tracking"
                        else "LOST MODE OFF • Live GPS upload is not active",
                        color = if (selectedLostModeActive) Color(0xFF45D6A5) else Color(0xFFFFB86B),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    PhoneFinderMap(
                        localLatitude = localLatitude,
                        localLongitude = localLongitude,
                        remoteLatitude = latestPhonePoint?.latitude,
                        remoteLongitude = latestPhonePoint?.longitude,
                        locationHistory = points,
                        isTracking = selectedLostModeActive,
                        isDark = isDark,
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                }
            }
        }
    }
}

private fun parseStatusTime(value: String): Long =
    runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)
