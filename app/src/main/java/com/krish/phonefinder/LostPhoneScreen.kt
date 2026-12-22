package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LostPhoneScreen(
    isDark: Boolean,
    isTracking: Boolean,
    locationText: String,
    latitude: String?,
    longitude: String?,
    onStartTracking: () -> Unit,
    onStopTracking: () -> Unit,
    onRequestAlarm: () -> Unit,
    alarmMessage: String?,
    remoteDeviceName: String = "This phone",
    remoteDeviceStatus: String = "Status unavailable",
    remoteLastSeen: String = "Not reported yet",
    cloudDevices: List<Pair<String, String>> = emptyList(),
    selectedCloudDeviceId: String? = null,
    onSelectCloudDevice: (String) -> Unit = {},
    isRemoteTarget: Boolean = false,
    isLostModeActive: Boolean = false,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showConfirm by remember { mutableStateOf(false) }
    var showDevicePicker by remember { mutableStateOf(false) }
    val bg = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val ink = if (isDark) Color(0xFFF7F9FF) else Color(0xFF17243A)
    val muted = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)
    val outline = if (isDark) Color(0xFF253653) else Color(0xFFE4EAF4)
    val blue = Color(0xFF3478F6)
    val green = Color(0xFF16B889)
    val hasLocation = latitude != null && longitude != null

    Column(
        modifier = modifier.fillMaxSize().background(bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(46.dp),
                shape = RoundedCornerShape(15.dp),
                color = Color(0xFFE34D65).copy(alpha = 0.13f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("⌖", color = Color(0xFFE34D65), fontSize = 25.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Lost Phone", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text("Remote recovery and last known location", color = muted, fontSize = 12.sp)
            }
            Surface(shape = RoundedCornerShape(50), color = Color(0xFFE34D65).copy(alpha = 0.11f)) {
                Text("RECOVERY", modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), color = Color(0xFFE34D65), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (cloudDevices.isNotEmpty()) {
            Box {
                OutlinedButton(
                    onClick = { showDevicePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp)
                ) {
                    Text("Target device: $remoteDeviceName  ▾")
                }
                DropdownMenu(expanded = showDevicePicker, onDismissRequest = { showDevicePicker = false }) {
                    cloudDevices.forEach { (id, name) ->
                        DropdownMenuItem(
                            text = { Text(name) },
                            onClick = {
                                onSelectCloudDevice(id)
                                showDevicePicker = false
                            }
                        )
                    }
                }
            }
        }

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(25.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF1769D8), Color(0xFF4C45E8), Color(0xFF783BEA))))
                .padding(19.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = .16f)) {
                    Text("⌖", Modifier.padding(11.dp), color = Color.White, fontSize = 25.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (isRemoteTarget) "REMOTE LOST MODE" else "RECOVERY READINESS", color = Color.White.copy(alpha = .76f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                    Text(if (isRemoteTarget) { if (!isTracking) "Lost Mode is off" else if (isLostModeActive) "Lost Mode active" else "Command pending" } else { if (isTracking) "Recovery Ready armed" else "Recovery Ready is off" }, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                val activeIndicator = if (isRemoteTarget) isLostModeActive else isTracking
                Surface(shape = CircleShape, color = if (activeIndicator) Color(0xFF0B9F78) else Color.White.copy(alpha = .18f)) {
                    Text(if (activeIndicator) "ACTIVE" else if (isRemoteTarget && isTracking) "PENDING" else "OFF", Modifier.padding(horizontal = 11.dp, vertical = 7.dp), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(15.dp))
            Text(
                if (isRemoteTarget) {
                    if (!isTracking) "Activate Lost Mode remotely. The target phone must have Recovery Ready enabled in advance."
                    else if (isLostModeActive) "The target phone has acknowledged Lost Mode. Location updates depend on its GPS, permissions and internet connection."
                    else "The cloud request is saved, but the target has not acknowledged it yet. It may be offline or Recovery Ready may be disabled."
                } else {
                    if (isTracking) "This phone is armed and will wait for an authenticated remote Lost Mode command. GPS is not continuously collected while idle."
                    else "Enable Recovery Ready before leaving this phone. A persistent notification will remain visible."
                },
                color = Color.White.copy(alpha = .88f), fontSize = 12.sp, lineHeight = 18.sp
            )
            Spacer(Modifier.height(17.dp))
            Button(
                onClick = { showConfirm = true },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (isTracking) Color(0xFFB8324A) else Color.White, contentColor = if (isTracking) Color.White else Color(0xFF2457C5))
            ) {
                Text(if (isRemoteTarget) { if (isTracking) "Deactivate Lost Mode" else "Activate Lost Mode" } else { if (isTracking) "Disable Recovery Ready" else "Enable Recovery Ready" }, fontWeight = FontWeight.Bold)
            }
        }

        if (isLostModeActive) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).border(1.dp, outline, RoundedCornerShape(20.dp)).padding(16.dp)) {
                Text("Remote alarm", color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("Send a one-time 30-second alarm request to this phone.", color = muted, fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                Button(onClick = onRequestAlarm, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp)) {
                    Text("Ring Lost Phone")
                }
                if (!alarmMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(7.dp))
                    Text(alarmMessage, color = muted, fontSize = 11.sp)
                }
            }
        }

        SectionHeading("Last known location", "GPS location is separate from Bluetooth discovery.", ink, muted)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(card).border(1.dp, outline, RoundedCornerShape(22.dp)).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("⌖", color = blue, fontSize = 25.sp)
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (hasLocation) "Location available" else "Location unavailable", color = ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(locationText, color = muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                StatusPill(if (hasLocation) "SAVED" else "NO FIX", if (hasLocation) green else muted)
            }
            Spacer(Modifier.height(13.dp))
            if (hasLocation) {
                Text("Latitude  $latitude", color = muted, fontSize = 12.sp)
                Spacer(Modifier.height(5.dp))
                Text("Longitude  $longitude", color = muted, fontSize = 12.sp)
            } else {
                Text("No coordinates are available yet. Start location sharing and wait for a GPS fix.", color = muted, fontSize = 12.sp, lineHeight = 18.sp)
            }
            Spacer(Modifier.height(14.dp))
            OutlinedButton(onClick = onOpenMap, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp)) {
                Text("Open on Map")
            }
        }

        SectionHeading("Device & connection", "Bluetooth and GPS have independent status.", ink, muted)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).border(1.dp, outline, RoundedCornerShape(20.dp)).padding(16.dp)) {
            Text("Selected device · $remoteDeviceName", color = ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Spacer(Modifier.height(7.dp))
            Text(remoteDeviceStatus, color = muted, fontSize = 11.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(5.dp))
            Text("Last cloud update: $remoteLastSeen", color = muted, fontSize = 10.sp)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            InfoTile("Bluetooth", "Manage on Devices", "ᛒ", blue, card, outline, ink, muted, Modifier.weight(1f))
            InfoTile("GPS sharing", if (isTracking) "Tracking active" else "Not active", "⌖", if (isTracking) green else muted, card, outline, ink, muted, Modifier.weight(1f))
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).border(1.dp, outline, RoundedCornerShape(20.dp)).padding(16.dp)) {
            Text("Recovery timeline", color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(12.dp))
            TimelineRow(if (isRemoteTarget) "Remote Lost Mode request" else "Recovery Ready service", if (isRemoteTarget) { if (isLostModeActive) "Acknowledged by target" else if (isTracking) "Waiting for target acknowledgement" else "Not requested" } else { if (isTracking) "Armed and waiting" else "Not running" }, if (isRemoteTarget) isLostModeActive else isTracking, green, muted, ink)
            TimelineRow("Last location", if (hasLocation) "Coordinates available" else "No saved fix available", hasLocation, blue, muted, ink)
            TimelineRow("BLE connection", "Check current peer on Devices screen", false, muted, muted, ink)
        }
        Text(if (isRemoteTarget) "Remote commands require the lost phone to be powered on, connected to the internet and already armed with Recovery Ready. Location shown here is the selected device’s latest cloud GPS report; offline devices show their last known location." else "Recovery Ready keeps a visible foreground service armed. GPS and BLE recovery start only after Lost Mode is activated from an authenticated owner device.", color = muted, fontSize = 11.sp, lineHeight = 16.sp)
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = {
                showConfirm = false
            },
            title = {
                Text(
                    if (isRemoteTarget) {
                        if (isTracking) "Deactivate Lost Mode?"
                        else "Activate Lost Mode remotely?"
                    } else {
                        if (isTracking) "Disable Recovery Ready?"
                        else "Enable Recovery Ready?"
                    }
                )
            },
            text = {
                Text(
                    if (isRemoteTarget) {
                        if (isTracking) {
                            "The cloud Lost Mode flag will be cleared. The target service will stop GPS and BLE when it receives the update."
                        } else {
                            "This sends an authenticated command to the selected phone. Recovery Ready must already be enabled on that phone."
                        }
                    } else {
                        if (isTracking) {
                            "The persistent Recovery Ready service will stop. Remote recovery commands will no longer reach this phone."
                        } else {
                            "Phone Finder will request the required permissions and keep a visible foreground service ready for remote Lost Mode commands."
                        }
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (isTracking) {
                            onStopTracking()
                        } else {
                            onStartTracking()
                        }
                        showConfirm = false
                    }
                ) {
                    Text(
                        if (isRemoteTarget) {
                            if (isTracking) "Deactivate" else "Activate remotely"
                        } else {
                            if (isTracking) "Disable" else "Enable Recovery Ready"
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String, ink: Color, muted: Color) {
    Column {
        Text(title, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun InfoTile(title: String, value: String, icon: String, accent: Color, card: Color, outline: Color, ink: Color, muted: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(card).border(1.dp, outline, RoundedCornerShape(18.dp)).padding(13.dp)) {
        Text(icon, color = accent, fontSize = 21.sp)
        Spacer(Modifier.height(8.dp))
        Text(title, color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(value, color = muted, fontSize = 10.sp, lineHeight = 14.sp)
    }
}

@Composable
private fun TimelineRow(title: String, detail: String, active: Boolean, accent: Color, muted: Color, ink: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (active) accent else muted.copy(alpha = .45f)))
        Spacer(Modifier.width(11.dp))
        Column {
            Text(title, color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = muted, fontSize = 10.sp)
        }
    }
}
