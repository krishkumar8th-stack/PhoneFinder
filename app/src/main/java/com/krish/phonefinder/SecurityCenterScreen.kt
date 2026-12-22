package com.krish.phonefinder

import android.app.admin.DevicePolicyManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class SecurityCapability(
    val title: String,
    val description: String,
    val availability: String,
    val isAvailable: Boolean
)

@Composable
fun SecurityCenterScreen(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val devicePolicyManager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    val isDeviceOwner = devicePolicyManager.isDeviceOwnerApp(context.packageName)

    val background = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val ink = if (isDark) Color(0xFFF7F9FF) else Color(0xFF17243A)
    val muted = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)
    val outline = if (isDark) Color(0xFF253653) else Color(0xFFE4EAF4)
    val accent = Color(0xFF3478F6)
    val success = Color(0xFF12B886)
    val warning = Color(0xFFE0A12B)

    val capabilities = listOf(
        SecurityCapability(
            title = "Wi-Fi restriction",
            description = "Can be managed only when Phone Finder is provisioned as the device owner.",
            availability = if (isDeviceOwner) "Managed device" else "Requires device-owner setup",
            isAvailable = isDeviceOwner
        ),
        SecurityCapability(
            title = "Location restriction",
            description = "System location settings can be restricted on supported managed devices.",
            availability = if (isDeviceOwner) "Managed device" else "Requires device-owner setup",
            isAvailable = isDeviceOwner
        ),
        SecurityCapability(
            title = "Bluetooth restriction",
            description = "Android does not provide a standard device-owner policy to selectively prevent Bluetooth from being switched off.",
            availability = "Not selectively supported",
            isAvailable = false
        ),
        SecurityCapability(
            title = "App uninstall protection",
            description = "Uninstall restrictions require device-owner provisioning and managed-device policy.",
            availability = if (isDeviceOwner) "Managed device" else "Requires device-owner setup",
            isAvailable = isDeviceOwner
        ),
        SecurityCapability(
            title = "Power-off password",
            description = "A normal Android app cannot intercept and cancel the system shutdown flow.",
            availability = "Requires manufacturer-level support",
            isAvailable = false
        )
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "Security Center",
                color = ink,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Review the anti-theft protections available on this device.",
                color = muted,
                fontSize = 12.sp
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, outline, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            color = card
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Device management",
                    color = ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (isDeviceOwner) {
                        "Phone Finder is provisioned as the device owner. Managed restrictions can be evaluated."
                    } else {
                        "Standard app mode is active. System-level restrictions need device-owner provisioning, which normally requires a managed-device setup."
                    },
                    color = muted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
                Text(
                    text = if (isDeviceOwner) "DEVICE OWNER ACTIVE" else "STANDARD APP MODE",
                    color = if (isDeviceOwner) success else warning,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Text(
            text = "Protection availability",
            color = ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )

        capabilities.forEach { capability ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, outline, RoundedCornerShape(18.dp)),
                shape = RoundedCornerShape(18.dp),
                color = card
            ) {
                Row(
                    modifier = Modifier.padding(15.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = capability.title,
                            color = ink,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = capability.description,
                            color = muted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                        Text(
                            text = capability.availability,
                            color = if (capability.isAvailable) success else warning,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Text(
            text = "Phone Finder will show a protection as active only after the Android system confirms that the policy is applied.",
            color = muted,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}
