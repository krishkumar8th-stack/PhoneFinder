package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

@Composable
fun MyStatusScreen(
    devices: JSONArray,
    loading: Boolean,
    message: String?,
    isDark: Boolean,
    onRefresh: () -> Unit,
    onSaveSecurityCode: (String, String) -> Unit,
    onOpenMap: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val ink = if (isDark) Color.White else Color(0xFF17243A)
    val muted = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)
    val codes = remember { mutableStateMapOf<String, String>() }

    Column(modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("My Status", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Your registered phones and their recovery information.", color = muted, fontSize = 12.sp)
        OutlinedButton(onClick = onRefresh, enabled = !loading, modifier = Modifier.fillMaxWidth()) { Text("Refresh status") }
        if (loading) CircularProgressIndicator()
        if (!message.isNullOrBlank()) Text(message, color = Color(0xFF75A7FF), fontSize = 12.sp)
        if (devices.length() == 0) {
            Text("No registered phone found yet. Sign in and keep your phone registered to generate its Series ID.", color = muted, fontSize = 13.sp)
        }
        for (index in 0 until devices.length()) {
            val device = devices.optJSONObject(index) ?: continue
            val id = device.optString("deviceId")
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(device.optString("deviceName", "Registered phone"), color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Unique Series ID", color = muted, fontSize = 11.sp)
                    Text(device.optString("seriesId", "Generating…"), color = Color(0xFF45D6A5), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(if (device.optBoolean("securityCodeSet")) "Security code is set" else "Set a security code to enable Lost Phone Status lookup.", color = muted, fontSize = 11.sp)
                    Text(if (device.optBoolean("lostModeActive")) "Lost Mode: ACTIVE" else "Lost Mode: OFF", color = if (device.optBoolean("lostModeActive")) Color(0xFF45D6A5) else muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("Direct GPS updates: ${device.optInt("directLocationCount")}  •  Relay sightings: ${device.optInt("relaySightingCount")}", color = muted, fontSize = 11.sp)
                    device.optJSONObject("latestDirectLocation")?.let { latest ->
                        Text("Latest direct GPS: ${latest.optDouble("latitude")}, ${latest.optDouble("longitude")}", color = muted, fontSize = 10.sp)
                    }
                    device.optJSONObject("latestRelaySighting")?.let { latest ->
                        Text("Latest finder detection (approx.): ${latest.optDouble("latitude")}, ${latest.optDouble("longitude")}", color = muted, fontSize = 10.sp)
                    }
                    OutlinedTextField(
                        value = codes[id].orEmpty(),
                        onValueChange = { codes[id] = it.take(12) },
                        label = { Text("Create / update security code") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onSaveSecurityCode(id, codes[id].orEmpty()) },
                        enabled = !loading && codes[id].orEmpty().length in 6..12,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save security code") }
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
    onVerify: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val ink = if (isDark) Color.White else Color(0xFF17243A)
    val muted = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)
    var seriesId by remember { mutableStateOf("") }
    var securityCode by remember { mutableStateOf("") }

    val points = remember(result) {
        val all = mutableListOf<PhoneFinderMapPoint>()
        val locations = result?.optJSONArray("locations") ?: JSONArray()
        for (i in 0 until locations.length()) {
            val item = locations.optJSONObject(i) ?: continue
            val lat = item.optDouble("latitude", Double.NaN)
            val lon = item.optDouble("longitude", Double.NaN)
            val time = parseStatusTime(item.optString("recordedAt"))
            if (lat.isFinite() && lon.isFinite() && time > 0L) all.add(PhoneFinderMapPoint(lat, lon, time, "LIVE"))
        }
        val sightings = result?.optJSONArray("sightings") ?: JSONArray()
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

    Column(modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("Lost Phone Status", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Check a lost phone without signing in. Enter its Series ID and security code.", color = muted, fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = seriesId, onValueChange = { seriesId = it.uppercase().take(18) }, label = { Text("Unique Series ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = securityCode, onValueChange = { securityCode = it.take(12) }, label = { Text("Security code") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = { onVerify(seriesId.trim(), securityCode) }, enabled = !loading && seriesId.isNotBlank() && securityCode.length in 6..12, modifier = Modifier.fillMaxWidth()) {
                    Text(if (loading) "Checking…" else "Check Lost Phone Status")
                }
            }
        }
        if (!message.isNullOrBlank()) Text(message, color = Color(0xFF75A7FF), fontSize = 12.sp)
        if (result != null) {
            val phone = result.optJSONObject("device")
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(phone?.optString("deviceName", "Lost phone") ?: "Lost phone", color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Series: ${phone?.optString("seriesId").orEmpty()}", color = muted, fontSize = 11.sp)
                    Text(if (result.optBoolean("lostModeActive")) "Lost Mode: ACTIVE" else "Lost Mode: Not currently active", color = if (result.optBoolean("lostModeActive")) Color(0xFF45D6A5) else muted, fontWeight = FontWeight.SemiBold)
                    Text("Direct GPS points: ${result.optJSONArray("locations")?.length() ?: 0}", color = muted, fontSize = 12.sp)
                    Text("Community Relay sightings: ${result.optJSONArray("sightings")?.length() ?: 0}", color = muted, fontSize = 12.sp)
                }
            }
            if (points.isNotEmpty()) {
                Text("Location map & history", color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                PhoneFinderMap(
                    localLatitude = null,
                    localLongitude = null,
                    remoteLatitude = points.last().latitude,
                    remoteLongitude = points.last().longitude,
                    locationHistory = points,
                    isTracking = result.optBoolean("lostModeActive"),
                    isDark = isDark,
                    modifier = Modifier.fillMaxWidth().height(360.dp)
                )
                Text("LIVE = direct GPS from the lost phone. RELAY = approximate location of a finder phone when it detected the signal, not the exact lost-phone location.", color = muted, fontSize = 11.sp, lineHeight = 16.sp)
            } else {
                Text("No location has reached the server yet. The status will show a map when GPS or relay data is uploaded.", color = muted, fontSize = 12.sp)
            }
        }
    }
}

private fun parseStatusTime(value: String): Long =
    runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)
