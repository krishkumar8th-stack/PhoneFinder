package com.krish.phonefinder

import android.app.admin.DevicePolicyManager
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

private data class ConnectionStatus(
    val bluetoothOn: Boolean,
    val locationOn: Boolean,
    val internetAvailable: Boolean
)

@Composable
fun SecurityCenterScreen(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val devicePolicyManager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    val isDeviceOwner = devicePolicyManager.isDeviceOwnerApp(context.packageName)

    var connectionStatus by remember {
        mutableStateOf(readConnectionStatus(context))
    }

    DisposableEffect(context) {
        fun refreshStatus() {
            connectionStatus = readConnectionStatus(context)
        }

        val bluetoothReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) refreshStatus()
            }
        }
        ContextCompat.registerReceiver(
            context,
            bluetoothReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )

        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refreshStatus()
            override fun onLost(network: Network) = refreshStatus()
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                refreshStatus()
        }
        runCatching { connectivityManager.registerDefaultNetworkCallback(networkCallback) }

        val locationObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refreshStatus()
        }
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.LOCATION_MODE),
            false,
            locationObserver
        )

        refreshStatus()
        onDispose {
            runCatching { context.unregisterReceiver(bluetoothReceiver) }
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            runCatching { context.contentResolver.unregisterContentObserver(locationObserver) }
        }
    }

    val background = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val ink = if (isDark) Color(0xFFF7F9FF) else Color(0xFF17243A)
    val muted = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)
    val outline = if (isDark) Color(0xFF253653) else Color(0xFFE4EAF4)
    val success = Color(0xFF12B886)
    val warning = Color(0xFFE0A12B)

    val capabilities = listOf(
        SecurityCapability(
            title = "Wi-Fi restriction",
            description = "Can be applied only when Phone Finder is provisioned as device owner. It is not active in standard app mode.",
            availability = if (isDeviceOwner) "Managed-device policy may be available" else "Requires device-owner setup",
            isAvailable = isDeviceOwner
        ),
        SecurityCapability(
            title = "Location restriction",
            description = "System location settings can be restricted on supported managed devices. No restriction is currently applied.",
            availability = if (isDeviceOwner) "Managed-device policy may be available" else "Requires device-owner setup",
            isAvailable = isDeviceOwner
        ),
        SecurityCapability(
            title = "Bluetooth restriction",
            description = "Android has no standard policy to selectively prevent Bluetooth from being switched off.",
            availability = "Not selectively supported",
            isAvailable = false
        ),
        SecurityCapability(
            title = "App uninstall protection",
            description = "Uninstall restrictions require device-owner provisioning and an applied managed-device policy.",
            availability = if (isDeviceOwner) "Requires policy setup" else "Requires device-owner setup",
            isAvailable = false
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
            Text("Security Center", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text(
                "Review device status and available anti-theft protections.",
                color = muted,
                fontSize = 12.sp
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth().border(1.dp, outline, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            color = card
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Live connectivity status", color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Current device state. Changes are detected while Phone Finder is running.",
                    color = muted,
                    fontSize = 11.sp
                )
                StatusRow("Bluetooth", if (connectionStatus.bluetoothOn) "ON" else "OFF", connectionStatus.bluetoothOn, ink, muted, success, warning)
                StatusRow("Location", if (connectionStatus.locationOn) "ON" else "OFF", connectionStatus.locationOn, ink, muted, success, warning)
                StatusRow("Internet", if (connectionStatus.internetAvailable) "CONNECTED" else "DISCONNECTED", connectionStatus.internetAvailable, ink, muted, success, warning)
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().border(1.dp, outline, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            color = card
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Device management", color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (isDeviceOwner) {
                        "Phone Finder is provisioned as device owner. Individual policies still need to be applied and verified."
                    } else {
                        "Standard app mode is active. System-level restrictions need managed-device provisioning."
                    },
                    color = muted,
                    fontSize = 12.sp
                )
                Text(
                    if (isDeviceOwner) "DEVICE OWNER ACTIVE" else "STANDARD APP MODE",
                    color = if (isDeviceOwner) success else warning,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Text("Protection availability", color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)

        capabilities.forEach { capability ->
            Surface(
                modifier = Modifier.fillMaxWidth().border(1.dp, outline, RoundedCornerShape(18.dp)),
                shape = RoundedCornerShape(18.dp),
                color = card
            ) {
                Column(
                    modifier = Modifier.padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(capability.title, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(capability.description, color = muted, fontSize = 11.sp, lineHeight = 16.sp)
                    Text(
                        capability.availability,
                        color = if (capability.isAvailable) success else warning,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Text(
            "Live status monitoring is not a system lock: it cannot stop someone from changing these settings. Background monitoring and alerts will be a separate step.",
            color = muted,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun StatusRow(
    title: String,
    value: String,
    isOn: Boolean,
    text: Color,
    muted: Color,
    success: Color,
    warning: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = muted, fontSize = 12.sp)
        Text(
            value,
            color = if (isOn) success else warning,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun readConnectionStatus(context: Context): ConnectionStatus {
    val bluetoothOn = runCatching {
        BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
    }.getOrDefault(false)

    val locationOn = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            manager.isLocationEnabled
        } else {
            Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_OFF
            ) != Settings.Secure.LOCATION_MODE_OFF
        }
    }.getOrDefault(false)

    val internetAvailable = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return@runCatching false
        val capabilities = manager.getNetworkCapabilities(network) ?: return@runCatching false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    return ConnectionStatus(bluetoothOn, locationOn, internetAvailable)
}
