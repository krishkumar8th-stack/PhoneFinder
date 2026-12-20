package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
fun HomeDashboard(
    isDark: Boolean,
    displayName: String,
    batteryPercent: Int?,
    locationText: String,
    latitude: Double?,
    longitude: Double?,
    remoteLatitude: Double?,
    remoteLongitude: Double?,
    isTracking: Boolean,
    onToggleTheme: () -> Unit,
    onGetCurrentLocation: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenLostMode: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val background = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val text = if (isDark) Color(0xFFF7F9FF) else Color(0xFF17243A)
    val secondary = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)
    val border = if (isDark) Color(0xFF253653) else Color(0xFFE4EAF4)
    val blue = Color(0xFF3478F6)
    val cyan = Color(0xFF18C8F4)
    val green = Color(0xFF16B889)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhoneFinderLogoMark(Modifier.size(46.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (displayName.equals("Guest", ignoreCase = true)) "Welcome" else "Welcome back",
                    color = secondary,
                    fontSize = 12.sp
                )
                Text(
                    displayName,
                    color = text,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                modifier = Modifier
                    .size(42.dp)
                    .clickable(onClick = onToggleTheme),
                shape = CircleShape,
                color = card,
                border = androidx.compose.foundation.BorderStroke(1.dp, border)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        if (isDark) "☀" else "☾",
                        color = text,
                        fontSize = 20.sp
                    )
                }
            }
        }

        // Primary device card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(25.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1769D8), Color(0xFF4C45E8), Color(0xFF783BEA))
                    )
                )
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.16f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("▣", color = Color.White, fontSize = 23.sp)
                    }
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "MY DEVICE",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        "This phone",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF0B9F78).copy(alpha = 0.95f)
                ) {
                    Text(
                        "● Primary",
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Battery",
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 12.sp
                )
                Spacer(Modifier.weight(1f))
                Text(
                    batteryPercent?.let { "$it%" } ?: "Not available",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = (batteryPercent ?: 0).coerceIn(0, 100) / 100f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(CircleShape),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.24f)
            )
            Spacer(Modifier.height(9.dp))
            Text(
                "Your primary device",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 11.sp
            )
        }

        // Connected peer / last received location
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(card)
                .border(1.dp, border, RoundedCornerShape(22.dp))
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(13.dp),
                    color = blue.copy(alpha = 0.12f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("▣", color = blue, fontSize = 21.sp)
                    }
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Connected phone",
                        color = text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (remoteLatitude != null && remoteLongitude != null)
                            "Location data received over BLE"
                        else "Connect another Phone Finder device",
                        color = secondary,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = (if (remoteLatitude != null && remoteLongitude != null) green else secondary)
                        .copy(alpha = 0.13f)
                ) {
                    Text(
                        if (remoteLatitude != null && remoteLongitude != null) "Location received" else "Not sharing",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                        color = if (remoteLatitude != null && remoteLongitude != null) green else secondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            TextButton(
                onClick = onOpenDevices,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text("Manage devices  ›", color = blue, fontWeight = FontWeight.SemiBold)
            }
        }

        // Bluetooth and GPS are intentionally separate controls/statuses.
        Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            StatusTile(
                title = "Bluetooth",
                status = "Find devices",
                detail = "GPS not required",
                icon = "ᛒ",
                accent = cyan,
                card = card,
                border = border,
                text = text,
                secondary = secondary,
                modifier = Modifier.weight(1f),
                onClick = onOpenDevices
            )
            StatusTile(
                title = "GPS",
                status = if (latitude != null && longitude != null) "Location ready" else "Optional",
                detail = if (isTracking) "Live updates on" else "Sharing off",
                icon = "⌖",
                accent = green,
                card = card,
                border = border,
                text = text,
                secondary = secondary,
                modifier = Modifier.weight(1f),
                onClick = onGetCurrentLocation
            )
        }

        // Live map preview
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(23.dp))
                .background(card)
                .border(1.dp, border, RoundedCornerShape(23.dp))
                .padding(15.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Live Location", color = text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (isTracking) "Live GPS updates are active" else locationText,
                        color = secondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = onOpenMap) {
                    Text("Open map  ›", color = blue, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(9.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(17.dp))
            ) {
                PhoneFinderMap(
                    localLatitude = latitude,
                    localLongitude = longitude,
                    remoteLatitude = remoteLatitude,
                    remoteLongitude = remoteLongitude,
                    isTracking = isTracking,
                    isDark = isDark,
                    isPreview = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(onClick = onOpenMap)
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(9.dp)
                        .clickable(onClick = onOpenMap),
                    shape = RoundedCornerShape(10.dp),
                    color = blue
                ) {
                    Text(
                        "Open full map",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Text("Quick actions", color = text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            QuickActionTile(
                title = "Find nearby",
                subtitle = "Discover phones",
                icon = "ᛒ",
                color = blue,
                modifier = Modifier.weight(1f),
                onClick = onOpenDevices
            )
            QuickActionTile(
                title = "Lost Mode",
                subtitle = "Recovery tools",
                icon = "⌖",
                color = Color(0xFF9B4DD6),
                modifier = Modifier.weight(1f),
                onClick = onOpenLostMode
            )
        }

        TextButton(
            onClick = onOpenSettings,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text("Settings", color = secondary)
        }

        Text(
            "Bluetooth discovery works independently. GPS location sharing is optional.",
            color = secondary,
            fontSize = 10.sp,
            lineHeight = 15.sp,
            modifier = Modifier.padding(bottom = 12.dp)
        )
    }
}

@Composable
private fun StatusTile(
    title: String,
    status: String,
    detail: String,
    icon: String,
    accent: Color,
    card: Color,
    border: Color,
    text: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(card)
            .border(1.dp, border, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(icon, color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(7.dp))
            Text(title, color = text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(9.dp))
        Text(status, color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = secondary, fontSize = 10.sp)
    }
}

@Composable
private fun QuickActionTile(
    title: String,
    subtitle: String,
    icon: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .height(104.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(
                Brush.linearGradient(
                    listOf(color, color.copy(alpha = 0.76f))
                )
            )
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(icon, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Color.White.copy(alpha = 0.82f), fontSize = 10.sp)
    }
}
