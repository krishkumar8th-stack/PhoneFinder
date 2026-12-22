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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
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
    onRequireAuthentication: (() -> Unit) -> Unit = { action -> action() },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val devicePolicyManager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    val localSecurity = remember(context) { LocalSecurityAuth(context) }
    val activity = context as? FragmentActivity
    var pinEnabled by remember { mutableStateOf(localSecurity.pinEnabled) }
    var fingerprintEnabled by remember { mutableStateOf(localSecurity.fingerprintEnabled) }
    var showPinDialog by remember { mutableStateOf(false) }
    var pinEntry by remember { mutableStateOf("") }
    var pinConfirm by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var securityMessage by remember { mutableStateOf<String?>(null) }

    fun startFingerprintEnrollment() {
        val availability = BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        if (activity == null) {
            securityMessage = "Fingerprint setup is unavailable on this screen."
            return
        }
        if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
            securityMessage = when (availability) {
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "Add a fingerprint in this phone's Android settings first."
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "This phone has no supported fingerprint sensor."
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "Fingerprint sensor is temporarily unavailable."
                else -> "A supported fingerprint lock is not available on this phone."
            }
            return
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    localSecurity.setFingerprintEnabled(true)
                    fingerprintEnabled = true
                    securityMessage = "This phone's enrolled fingerprint is enabled."
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    securityMessage = errString.toString()
                }
            })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle("Enable Phone Finder fingerprint")
            .setSubtitle("Verify a fingerprint enrolled on this phone")
            .setNegativeButtonText("Cancel")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build())
    }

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


    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Set a 6-digit PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = pinEntry, onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pinEntry = it }, label = { Text("New PIN") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    OutlinedTextField(value = pinConfirm, onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pinConfirm = it }, label = { Text("Confirm PIN") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    if (pinError != null) Text(pinError!!, color = warning, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        pinEntry.length != 6 -> pinError = "Enter exactly 6 digits."
                        pinEntry != pinConfirm -> pinError = "PINs do not match."
                        else -> runCatching { localSecurity.setPin(pinEntry) }
                            .onSuccess { pinEnabled = true; showPinDialog = false; securityMessage = "PIN protection enabled on this phone." }
                            .onFailure { pinError = "Could not securely save the PIN. Try again." }
                    }
                }) { Text("Save PIN") }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("Cancel") } }
        )
    }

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


        Surface(
            modifier = Modifier.fillMaxWidth().border(1.dp, outline, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp), color = card
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("App access security", color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Choose either method or enable both. If both are enabled, either method can verify you.", color = muted, fontSize = 11.sp)
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("6-digit PIN", color = ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(if (pinEnabled) "PIN protection is ON" else "PIN protection is OFF", color = muted, fontSize = 11.sp)
                    }
                    Switch(checked = pinEnabled, onCheckedChange = { enabled ->
                        if (enabled) { pinEntry = ""; pinConfirm = ""; pinError = null; showPinDialog = true }
                        else onRequireAuthentication {
                            localSecurity.setPinEnabled(false)
                            pinEnabled = false
                        }
                    })
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Fingerprint", color = ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(if (fingerprintEnabled) "This phone's fingerprint is ON" else "This phone's fingerprint is OFF", color = muted, fontSize = 11.sp)
                    }
                    Switch(checked = fingerprintEnabled, onCheckedChange = { enabled ->
                        if (enabled) startFingerprintEnrollment()
                        else onRequireAuthentication {
                            localSecurity.setFingerprintEnabled(false)
                            fingerprintEnabled = false
                        }
                    })
                }
                if (securityMessage != null) Text(securityMessage!!, color = warning, fontSize = 11.sp)
                Text("Fingerprint data stays with Android. Phone Finder only receives the authentication result.", color = muted, fontSize = 11.sp, lineHeight = 16.sp)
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
