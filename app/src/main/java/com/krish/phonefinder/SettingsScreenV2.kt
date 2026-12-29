package com.krish.phonefinder

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsScreenV2(
    isDark: Boolean,
    onThemeChange: (Boolean) -> Unit,
    onOpenDevices: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenRelay: () -> Unit,
    onOpenMyStatus: () -> Unit,
    onOpenLostPhoneStatus: () -> Unit,
    onOpenSecurityCenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val bg = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val ink = if (isDark) Color(0xFFF7F9FF) else Color(0xFF17243A)
    val muted = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)
    val outline = if (isDark) Color(0xFF253653) else Color(0xFFE4EAF4)
    Column(modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(46.dp),
                shape = RoundedCornerShape(15.dp),
                color = Color(0xFF3478F6).copy(alpha = 0.13f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("⚙", color = Color(0xFF3478F6), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Settings", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text("Personalise your Phone Finder experience", color = muted, fontSize = 12.sp)
            }
            Surface(shape = RoundedCornerShape(50), color = Color(0xFF3478F6).copy(alpha = 0.11f)) {
                Text("PREFERENCES", modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), color = Color(0xFF3478F6), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
        SettingsGroup("Appearance", card, outline, ink, muted) {
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Dark theme", color = ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(if (isDark) "Dark appearance enabled" else "Light appearance enabled", color = muted, fontSize = 11.sp)
                }
                Switch(checked = isDark, onCheckedChange = onThemeChange)
            }
        }
        SettingsGroup("Account", card, outline, ink, muted) {
            SettingsAction("Phone Finder account", "Sign in, create an account or manage your session", "◎", onOpenAccount, ink, muted)
        }
        SettingsGroup("Recovery status", card, outline, ink, muted) {
            SettingsAction("My Status", "View recovery details for your signed-in account", "⌖", onOpenMyStatus, ink, muted)
            HorizontalDivider(color = outline)
            SettingsAction("Lost Phone Status", "Check a phone using its Series ID and security code", "◎", onOpenLostPhoneStatus, ink, muted)
        }
        SettingsGroup("Security", card, outline, ink, muted) {
            SettingsAction("Anti-Theft Security Center", "Review device protection and system restriction availability", "盾", onOpenSecurityCenter, ink, muted)
        }
        SettingsGroup("Connections", card, outline, ink, muted) {
            SettingsAction("Bluetooth devices", "Discover and manage nearby Phone Finder devices", "ᛒ", onOpenDevices, ink, muted)
            HorizontalDivider(color = outline)
            SettingsAction("Location history", "Review saved GPS records on this phone", "◷", onOpenHistory, ink, muted)
            HorizontalDivider(color = outline)
            SettingsAction("Community Relay", "Opt in to help find lost Phone Finder devices", "⌁", onOpenRelay, ink, muted)
        }
        SettingsGroup("Permissions & location", card, outline, ink, muted) {
            SettingsAction("App permissions", "Open Android permission settings", "⌑", {
                context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }, ink, muted)
            HorizontalDivider(color = outline)
            SettingsAction("Location settings", "GPS is optional for BLE discovery", "⌖", {
                context.startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }, ink, muted)
            HorizontalDivider(color = outline)
            SettingsAction("Bluetooth settings", "Turn Bluetooth on or off in Android settings", "ᛒ", {
                context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
            }, ink, muted)
        }
        SettingsGroup("About", card, outline, ink, muted) {
            Text("Phone Finder", color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("Version 1.0", color = muted, fontSize = 11.sp)
            Spacer(Modifier.height(5.dp))
            Text("Discover nearby devices over Bluetooth Low Energy and optionally share GPS location with a connected phone.", color = muted, fontSize = 12.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun SettingsGroup(title: String, card: Color, outline: Color, ink: Color, muted: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).border(1.dp, outline, RoundedCornerShape(20.dp)).padding(16.dp)) {
        Text(title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(9.dp))
        content()
    }
}

@Composable
private fun SettingsAction(title: String, subtitle: String, icon: String, onClick: () -> Unit, ink: Color, muted: Color) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, color = Color(0xFF3478F6), fontSize = 21.sp, modifier = Modifier.width(34.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = muted, fontSize = 10.sp, lineHeight = 14.sp)
        }
        Text("›", color = muted, fontSize = 22.sp)
    }
}
