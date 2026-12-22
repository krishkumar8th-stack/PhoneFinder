package com.krish.phonefinder

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.BatteryManager

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.core.content.ContextCompat
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.ui.text.input.PasswordVisualTransformation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource

import com.krish.phonefinder.ui.theme.PhoneFinderTheme
import com.krish.phonefinder.data.LocationDatabase
import com.krish.phonefinder.data.LocationRepository
import com.krish.phonefinder.data.LocationEntity
import com.krish.phonefinder.auth.AuthRepository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import org.json.JSONObject

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        setContent {
            PhoneFinderEntry {
                PhoneFinderApp()
            }
        }
    }
}


@Composable
private fun SecurityUnlockScreen(
    title: String,
    security: LocalSecurityAuth,
    isDark: Boolean,
    onSuccess: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val background = if (isDark) DarkBackground else LightBackground
    val card = if (isDark) DarkCard else LightCard
    val ink = if (isDark) Color.White else Color(0xFF172033)
    val muted = if (isDark) Color(0xFFA5B1C2) else Color(0xFF64748B)

    fun verifyFingerprint() {
        if (!security.fingerprintEnabled) {
            error = "Biometric protection is not enabled."
            return
        }
        if (activity == null) {
            error = "Biometric verification is unavailable here."
            return
        }
        val state = BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        if (state != BiometricManager.BIOMETRIC_SUCCESS) {
            error = "Biometric authentication is currently unavailable. Use your PIN if enabled."
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    error = errString.toString()
                }
                override fun onAuthenticationFailed() {
                    error = "Biometric not recognized. Try again or use your PIN."
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Verify biometric")
                .setSubtitle("Use an enrolled strong biometric on this phone")
                .setNegativeButtonText("Cancel")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build()
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().background(background).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(shape = RoundedCornerShape(24.dp), color = card, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("🔒", fontSize = 34.sp)
                Text(title, color = ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text("Verify with any enabled method to continue.", color = muted, fontSize = 12.sp)
                if (security.pinEnabled) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                        label = { Text("6-digit PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            if (security.verifyPin(pin)) {
                                onSuccess()
                            } else {
                                val remainingMs = security.pinLockoutRemainingMs()
                                error = if (remainingMs > 0L) {
                                    "Too many incorrect attempts. Try again in ${(remainingMs + 999L) / 1000L} seconds."
                                } else {
                                    "Incorrect PIN. Please try again."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Unlock with PIN") }
                }
                if (security.fingerprintEnabled) {
                    OutlinedButton(onClick = { verifyFingerprint() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Use this phone's biometric")
                    }
                }
                if (error != null) Text(error!!, color = Color(0xFFE05252), fontSize = 12.sp)
                if (title != "Unlock Phone Finder") {
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }
            }
        }
    }
}


@Composable
private fun SecuritySetupDialog(
    security: LocalSecurityAuth,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var fingerprintEnabled by remember { mutableStateOf(security.fingerprintEnabled) }

    fun enableFingerprint() {
        if (activity == null) {
            error = "Fingerprint verification is unavailable on this screen."
            return
        }
        val availability = BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
            error = when (availability) {
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                    "Enroll a biometric in Android Settings first."
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
                    "This phone has no supported biometric hardware."
                else -> "Biometric authentication is currently unavailable."
            }
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    security.setFingerprintEnabled(true)
                    fingerprintEnabled = true
                    error = null
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    error = errString.toString()
                }
                override fun onAuthenticationFailed() {
                    error = "Fingerprint not recognized. Try again."
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Enable Phone Finder biometric")
                .setSubtitle("Verify a biometric enrolled on this phone")
                .setNegativeButtonText("Cancel")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Secure Phone Finder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Set an app PIN or enable this phone's biometric authentication. You can skip and set it up later.")
                OutlinedTextField(
                    value = pin,
                    onValueChange = { value ->
                        if (value.length <= 6 && value.all(Char::isDigit)) pin = value
                    },
                    label = { Text("Create 6-digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { value ->
                        if (value.length <= 6 && value.all(Char::isDigit)) confirmPin = value
                    },
                    label = { Text("Confirm PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
                OutlinedButton(
                    onClick = { enableFingerprint() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (fingerprintEnabled) "Biometric enabled" else "Enable biometric")
                }
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    pin.length != 6 -> error = "Enter a 6-digit PIN."
                    pin != confirmPin -> error = "PINs do not match."
                    else -> {
                        runCatching { security.setPin(pin) }
                            .onSuccess { onDismiss() }
                            .onFailure { error = it.message ?: "Could not securely save the PIN." }
                    }
                }
            }) { Text("Save PIN") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Skip for now") }
        }
    )
}

private val DarkBackground = Color(0xFF0B1220)
private val DarkCard = Color(0xFF151F30)

private val LightBackground = Color(0xFFF5F7FC)
private val LightCard = Color.White

private val Blue = Color(0xFF3478F6)
private val Green = Color(0xFF12B886)

@Composable
fun PhoneFinderApp() {

    val context = LocalContext.current

    val fusedLocationClient = remember {
        LocationServices.getFusedLocationProviderClient(context)
    }

    val locationRepository = remember {
        LocationRepository(
            LocationDatabase.getDatabase(context).locationDao()
        )
    }

    val coroutineScope = rememberCoroutineScope()

    val savedLocations by locationRepository
        .getAllLocations()
        .collectAsState(initial = emptyList())

    var isDark by remember { mutableStateOf(true) }

    var selectedTab by remember { mutableStateOf("Home") }
    val authRepository = remember { AuthRepository(context) }
    var authLoading by remember { mutableStateOf(false) }
    var authMessage by remember { mutableStateOf<String?>(null) }
    var signedInUser by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var registeredDeviceId by remember { mutableStateOf<String?>(null) }
    var relayEnabled by remember { mutableStateOf(false) }
    var relayLoading by remember { mutableStateOf(false) }
    var relayMessage by remember { mutableStateOf<String?>(null) }
    var remoteAlarmMessage by remember { mutableStateOf<String?>(null) }
    var cloudLocations by remember { mutableStateOf<List<LocationEntity>>(emptyList()) }
    var cloudDeviceNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var cloudDevices by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selectedCloudDeviceId by remember { mutableStateOf<String?>(null) }
    var showCloudDeviceMenu by remember { mutableStateOf(false) }
    var remoteLostModeActive by remember { mutableStateOf(false) }
    var remoteDeviceLostModeActive by remember { mutableStateOf(false) }
    var remoteDeviceOnline by remember { mutableStateOf(false) }
    var remoteDeviceStatus by remember { mutableStateOf("Waiting for device status") }
    var remoteLastSeen by remember { mutableStateOf("No cloud heartbeat received yet") }

    suspend fun registerAndSyncCloudData() {
        try {
            val androidId = android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID) ?: return
            val response = authRepository.registerDevice(androidId, "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80), Build.MANUFACTURER, Build.MODEL)
            registeredDeviceId = response.optJSONObject("device")?.optString("_id")?.takeIf { it.isNotBlank() && it != "null" }
            val devices = authRepository.getDevices().optJSONArray("devices")
            if (devices != null) {
                cloudDevices = (0 until devices.length()).mapNotNull { index ->
                    val item = devices.optJSONObject(index) ?: return@mapNotNull null
                    val id = item.optString("_id").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
                    val name = item.optString("deviceName").ifBlank { "Registered device" }
                    id to name
                }
                cloudDeviceNames = cloudDevices.map { it.second }
                if (selectedCloudDeviceId == null) selectedCloudDeviceId = registeredDeviceId
            }
            val history = authRepository.getLocations().optJSONArray("locations")
            if (history != null) {
                cloudLocations = (0 until history.length()).mapNotNull { index ->
                    val item = history.optJSONObject(index) ?: return@mapNotNull null
                    val lat = item.optDouble("latitude", Double.NaN)
                    val lon = item.optDouble("longitude", Double.NaN)
                    if (!lat.isFinite() || !lon.isFinite() ||
                        lat !in -90.0..90.0 || lon !in -180.0..180.0
                    ) return@mapNotNull null
                    val timestamp = runCatching {
                        java.time.Instant.parse(item.optString("recordedAt")).toEpochMilli()
                    }.getOrNull() ?: return@mapNotNull null
                    LocationEntity(id = -(index + 1), latitude = lat, longitude = lon, timestamp = timestamp)
                }
            }
        } catch (error: Exception) {
            android.util.Log.w("PhoneFinder", "Cloud sync unavailable: ${error.message}")
        }
    }
    var hasEnteredApp by remember { mutableStateOf(false) }
    var isGuest by remember { mutableStateOf(false) }
    var sessionChecked by remember { mutableStateOf(false) }
    val localSecurityAuth = remember(context) { LocalSecurityAuth(context) }
    var securityGateVisible by remember { mutableStateOf(false) }
    var securityGateTitle by remember { mutableStateOf("Unlock Phone Finder") }
    var pendingSecurityAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showSecuritySetup by remember { mutableStateOf(false) }

    // Re-lock the app when its activity leaves the foreground. This covers
    // returning from Recents without relying on the process being killed.
    DisposableEffect(context, hasEnteredApp) {
        val activity = context as? FragmentActivity
        val observer = object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                if (hasEnteredApp &&
                    (localSecurityAuth.pinEnabled || localSecurityAuth.fingerprintEnabled)
                ) {
                    securityGateTitle = "Unlock Phone Finder"
                    pendingSecurityAction = null
                    securityGateVisible = true
                }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    LaunchedEffect(sessionChecked, hasEnteredApp) {
        if (sessionChecked && hasEnteredApp) {
            if (localSecurityAuth.pinEnabled || localSecurityAuth.fingerprintEnabled) {
                securityGateTitle = "Unlock Phone Finder"
                securityGateVisible = true
            } else if (!localSecurityAuth.setupPromptDismissed) {
                showSecuritySetup = true
            }
        }
    }

    fun requireSecurityAuthentication(title: String, action: () -> Unit) {
        if (!localSecurityAuth.pinEnabled && !localSecurityAuth.fingerprintEnabled) {
            action()
        } else {
            securityGateTitle = title
            pendingSecurityAction = action
            securityGateVisible = true
        }
    }


    LaunchedEffect(authRepository) {
        if (authRepository.hasSession()) {
            runCatching { authRepository.currentUser()?.optJSONObject("user") }
                .onSuccess { restoredUser ->
                    signedInUser = restoredUser
                    hasEnteredApp = restoredUser != null
                    if (restoredUser != null) {
                        coroutineScope.launch { registerAndSyncCloudData() }
                    }
                }
        }
        sessionChecked = true
    }

    LaunchedEffect(signedInUser) {
        if (signedInUser != null) {
            val relayPrefs = context.getSharedPreferences("phone_finder_relay_tokens", Context.MODE_PRIVATE)
            relayEnabled = relayPrefs.getBoolean("relay_opt_in_local", false)
            runCatching { authRepository.getRelayOptIn().optBoolean("enabled", false) }
                .onSuccess { enabled ->
                    relayPrefs.edit().putBoolean("relay_opt_in_local", enabled)
                        .putBoolean("relay_opt_in_synced", true).apply()
                    relayEnabled = enabled
                }
                .onFailure { relayMessage = "Using saved Community Relay preference while offline." }

            while (true) {
                if (!relayPrefs.getBoolean("relay_opt_in_synced", false)) {
                    val desired = relayPrefs.getBoolean("relay_opt_in_local", false)
                    runCatching { authRepository.setRelayOptIn(desired) }
                        .onSuccess { relayPrefs.edit().putBoolean("relay_opt_in_synced", true).apply() }
                }
                if (relayPrefs.getBoolean("relay_opt_in_local", false)) {
                    val scanGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    val connectGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                    val advertiseGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
                    val locationGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (scanGranted && connectGranted && advertiseGranted && locationGranted) {
                        runCatching {
                            ContextCompat.startForegroundService(context, Intent(context, CommunityRelayService::class.java).apply {
                                action = CommunityRelayService.ACTION_START
                            })
                        }.onFailure { relayMessage = "Open Community Relay to resume: ${it.message}" }
                    }
                }
                delay(60_000L)
            }
        } else {
            relayEnabled = false
        }
    }

    var locationText by remember {
        mutableStateOf("Waiting for GPS")
    }

    var latitude by remember {
        mutableStateOf<String?>(null)
    }

    var longitude by remember {
        mutableStateOf<String?>(null)
    }

    var remoteLatitude by remember {
        mutableStateOf<Double?>(null)
    }

    var remoteLongitude by remember {
        mutableStateOf<Double?>(null)
    }

    // Relay sightings are the helper phone's location, never the lost phone's GPS.
    var relayLatitude by remember { mutableStateOf<Double?>(null) }
    var relayLongitude by remember { mutableStateOf<Double?>(null) }
    var relayLastSeen by remember { mutableStateOf("No Community Relay sighting yet") }

    var isTracking by remember {
        mutableStateOf(
            context.getSharedPreferences("phone_finder_tracking", Context.MODE_PRIVATE)
                .getBoolean("lost_mode_active", false)
        )
    }

    var batteryPercent by remember {
        mutableStateOf<Int?>(null)
    }

    // BATTERY RECEIVER

    DisposableEffect(context) {

        fun updateBattery(intent: Intent?) {
            if (intent == null) return

            val level = intent.getIntExtra(
                BatteryManager.EXTRA_LEVEL, -1
            )

            val scale = intent.getIntExtra(
                BatteryManager.EXTRA_SCALE, -1
            )

            if (level >= 0 && scale > 0) {
                batteryPercent = (level * 100) / scale
            }
        }

        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?
            ) {
                updateBattery(intent)
            }
        }

        val batteryFilter = IntentFilter(
            Intent.ACTION_BATTERY_CHANGED
        )

        val initialBatteryIntent = ContextCompat.registerReceiver(
            context,
            batteryReceiver,
            batteryFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        updateBattery(initialBatteryIntent)

        onDispose {
            runCatching {
                context.unregisterReceiver(batteryReceiver)
            }
        }
    }

    BackHandler(enabled = selectedTab != "Home") {
        selectedTab = if (selectedTab == "Security Center") "Settings" else "Home"
    }

    LaunchedEffect(signedInUser) {
        if (signedInUser != null) {
            runCatching { authRepository.getRelayBeacons() }.onSuccess { response ->
                context.getSharedPreferences("phone_finder_relay_tokens", Context.MODE_PRIVATE)
                    .edit().putString("active_beacons", response.optJSONArray("beacons")?.toString() ?: "[]").apply()
            }
        }
    }

    // Cloud GPS history is uploaded only while the user has explicitly enabled Lost Mode.
    // Fetch community sightings for the device selected by the owner.
    // The owner's currently signed-in phone may not be the lost device.
    LaunchedEffect(selectedTab, selectedCloudDeviceId, registeredDeviceId, isTracking, signedInUser) {
        val deviceId = selectedCloudDeviceId ?: registeredDeviceId
        if (signedInUser != null && deviceId != null && (selectedTab == "Map" || selectedTab == "Lost Mode")) {
            remoteLatitude = null
            remoteLongitude = null
            relayLatitude = null
            relayLongitude = null
            relayLastSeen = "No Community Relay sighting yet"
            remoteLostModeActive = false
            remoteDeviceLostModeActive = false
            remoteDeviceOnline = false
            remoteDeviceStatus = "Waiting for selected device heartbeat"
            remoteLastSeen = "No cloud GPS location received yet"
            while (true) {
                val cloudResult = runCatching { authRepository.getRelaySightings(deviceId) }
                if (cloudResult.isSuccess) {
                    val response = cloudResult.getOrThrow()
                    val latest = response.optJSONArray("sightings")?.optJSONObject(0)
                    if (latest == null) {
                        relayLatitude = null
                        relayLongitude = null
                        relayLastSeen = "No Community Relay sighting yet"
                    } else {
                        val lat = latest.optDouble("latitude", Double.NaN)
                        val lon = latest.optDouble("longitude", Double.NaN)
                        val timestamp = runCatching {
                            java.time.Instant.parse(latest.optString("seenAt")).toEpochMilli()
                        }.getOrNull()
                        if (lat.isFinite() && lon.isFinite() &&
                            lat in -90.0..90.0 && lon in -180.0..180.0 &&
                            timestamp != null
                        ) {
                            relayLatitude = lat
                            relayLongitude = lon
                            relayLastSeen = java.text.DateFormat.getDateTimeInstance()
                                .format(java.util.Date(timestamp))
                        } else {
                            relayLatitude = null
                            relayLongitude = null
                            relayLastSeen = "Community Relay returned an invalid sighting"
                        }
                    }
                } else {
                    val cached = context.getSharedPreferences("phone_finder_relay_tokens", Context.MODE_PRIVATE)
                        .getString("active_beacons", "[]").orEmpty()
                    val token = runCatching {
                        val beacons = org.json.JSONArray(cached)
                        (0 until beacons.length()).firstNotNullOfOrNull { index ->
                            beacons.optJSONObject(index)?.takeIf { it.optString("deviceId") == deviceId }
                                ?.optString("beaconToken")?.takeIf { it.matches(Regex("[a-fA-F0-9]{24}")) }
                        }
                    }.getOrNull()
                    val local = token?.let {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                LocationDatabase.getDatabase(context).relayPendingSightingDao().getLatestForToken(it)
                            }
                        }.getOrNull()
                    }
                    if (local != null) {
                        relayLatitude = local.latitude
                        relayLongitude = local.longitude
                        relayLastSeen = java.text.DateFormat.getDateTimeInstance()
                            .format(java.util.Date(local.seenAt)) + " (offline Bluetooth relay)"
                    } else {
                        android.util.Log.w("PhoneFinder", "No cached offline relay sighting for selected device", cloudResult.exceptionOrNull())
                    }
                }
                delay(30_000L)
            }
        }
    }

    // Refresh the selected phone's own cloud GPS history and reported status.
    LaunchedEffect(selectedTab, selectedCloudDeviceId, registeredDeviceId, signedInUser) {
        val deviceId = selectedCloudDeviceId ?: registeredDeviceId
        if (signedInUser != null && deviceId != null && (selectedTab == "Map" || selectedTab == "Lost Mode")) {
            while (true) {
                runCatching {
                    val recovery = authRepository.getDeviceRecovery(deviceId)
                    val locations = recovery.optJSONArray("locations")
                    val latest = locations?.optJSONObject(0)
                    if (latest != null) {
                        val lat = latest.optDouble("latitude", Double.NaN)
                        val lon = latest.optDouble("longitude", Double.NaN)
                        val timestamp = runCatching {
                            java.time.Instant.parse(latest.optString("recordedAt")).toEpochMilli()
                        }.getOrNull()
                        if (lat.isFinite() && lon.isFinite() &&
                            lat in -90.0..90.0 && lon in -180.0..180.0 &&
                            timestamp != null
                        ) {
                            remoteLatitude = lat
                            remoteLongitude = lon
                            remoteLastSeen = java.text.DateFormat.getDateTimeInstance()
                                .format(java.util.Date(timestamp))
                        } else {
                            remoteLatitude = null
                            remoteLongitude = null
                            remoteLastSeen = "The selected phone has no valid GPS location timestamp"
                        }
                    } else {
                        remoteLatitude = null
                        remoteLongitude = null
                        remoteLastSeen = "No cloud GPS location received yet"
                    }
                    val mode = recovery.optJSONObject("lostMode")
                    remoteLostModeActive = mode?.optBoolean("isActive", false) ?: false
                    val selected = recovery.optJSONObject("device")
                    if (selected != null) {
                        val bluetooth = selected.opt("bluetoothEnabled")
                        val location = selected.opt("locationEnabled")
                        val internet = selected.opt("internetConnected")
                        val battery = selected.opt("batteryLevel")
                        remoteDeviceLostModeActive = selected.optBoolean("lostModeActive", false)
                        val recoveryReady = selected.optBoolean("recoveryReady", false)
                        val seen = selected.optString("statusUpdatedAt")
                        val statusTime = runCatching { java.time.Instant.parse(seen).toEpochMilli() }.getOrDefault(0L)
                        remoteDeviceOnline = statusTime > 0L && System.currentTimeMillis() - statusTime <= 120_000L
                        val statusSummary = "Recovery Ready: ${if (recoveryReady) "Armed" else "Off"} · Device Lost Mode: ${if (remoteDeviceLostModeActive) "Active" else "Inactive"} · Bluetooth: ${if (selected.isNull("bluetoothEnabled")) "Unknown" else if (bluetooth == true) "ON" else "OFF"} · Location: ${if (selected.isNull("locationEnabled")) "Unknown" else if (location == true) "ON" else "OFF"} · Internet: ${if (selected.isNull("internetConnected")) "Unknown" else if (internet == true) "Connected" else "Disconnected"} · Battery: ${if (selected.isNull("batteryLevel")) "Unknown" else "$battery%"}"
                        remoteDeviceStatus = if (remoteDeviceOnline) "Online · $statusSummary" else "Offline / stale · $statusSummary"
                        remoteLastSeen = if (statusTime > 0L) "Last heartbeat: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(statusTime))}" else "No cloud heartbeat received yet"
                    }
                }.onFailure {
                    android.util.Log.w("PhoneFinder", "Remote recovery refresh failed: ${it.message}")
                }
                delay(30_000L)
            }
        }
    }

    // AUTOMATIC LOCATION UPDATE

    LaunchedEffect(savedLocations, isTracking) {

        val latestLocation = savedLocations.firstOrNull()

        if (latestLocation != null) {

            latitude = latestLocation.latitude.toString()
            longitude = latestLocation.longitude.toString()

            locationText = if (isTracking) {
                "Live location updating"
            } else {
                "Latest saved location"
            }
        }
    }

    // SAVE LOCATION

    fun saveLocationToDatabase(lat: Double, lon: Double) {

        coroutineScope.launch(Dispatchers.IO) {
            try {
                locationRepository.saveLocation(
                    latitude = lat,
                    longitude = lon
                )
            } catch (e: Exception) {
                android.util.Log.e(
                    "PhoneFinder",
                    "Location save failed",
                    e
                )
            }
        }
    }

    // FETCH CURRENT LOCATION

    fun fetchCurrentLocation() {

        locationText = "Getting location..."

        try {

            fusedLocationClient.getCurrentLocation(
                Priority.PRIORITY_HIGH_ACCURACY,
                CancellationTokenSource().token
            ).addOnSuccessListener { location ->

                if (location != null) {

                    latitude = location.latitude.toString()
                    longitude = location.longitude.toString()
                    locationText = "Location found"

                    saveLocationToDatabase(
                        location.latitude,
                        location.longitude
                    )

                } else {

                    fusedLocationClient.lastLocation
                        .addOnSuccessListener { lastLocation ->

                            if (lastLocation != null) {

                                latitude = lastLocation.latitude.toString()
                                longitude = lastLocation.longitude.toString()
                                locationText = "Last known location"

                                saveLocationToDatabase(
                                    lastLocation.latitude,
                                    lastLocation.longitude
                                )

                            } else {
                                locationText =
                                    "GPS unavailable. Try outdoors."
                            }
                        }
                        .addOnFailureListener {
                            locationText =
                                "Unable to get last location"
                        }
                }

            }.addOnFailureListener {
                locationText = "Unable to get location"
            }

        } catch (e: SecurityException) {
            locationText = "Location permission required"
        }
    }

    // LOCATION SETTINGS

    val locationSettingsLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->

            if (result.resultCode == Activity.RESULT_OK) {
                fetchCurrentLocation()
            } else {
                locationText =
                    "Please enable Location to continue"
            }
        }

    fun checkLocationSettings() {

        val locationRequest = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            10000L
        )
            .setMinUpdateIntervalMillis(5000L)
            .build()

        val settingsRequest =
            LocationSettingsRequest.Builder()
                .addLocationRequest(locationRequest)
                .setAlwaysShow(true)
                .build()

        LocationServices.getSettingsClient(context)
            .checkLocationSettings(settingsRequest)

            .addOnSuccessListener {
                fetchCurrentLocation()
            }

            .addOnFailureListener { exception ->

                if (exception is ResolvableApiException) {

                    try {

                        val request = IntentSenderRequest.Builder(
                            exception.resolution
                        ).build()

                        locationSettingsLauncher.launch(request)

                    } catch (e: Exception) {
                        locationText =
                            "Unable to open Location settings"
                    }

                } else {
                    locationText =
                        "Please enable Location in phone settings"
                }
            }
    }

    // LOCATION PERMISSIONS

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->

            val permissionGranted =
                permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED

            if (permissionGranted) {
                checkLocationSettings()
            } else {
                locationText = "Location permission denied"
            }
        }

    fun requestLocation() {

        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            checkLocationSettings()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    // TRACKING SERVICE

    fun startTrackingService() {
        coroutineScope.launch {
            context.getSharedPreferences("phone_finder_tracking", Context.MODE_PRIVATE)
                .edit().remove(LocationForegroundService.KEY_BEACON_TOKEN).apply()
            if (signedInUser == null) {
                authMessage = "Sign in to enable remote Recovery Ready."
                selectedTab = "Account"
                return@launch
            }
            if (registeredDeviceId == null) {
                runCatching { registerAndSyncCloudData() }
                if (registeredDeviceId == null) {
                    locationText = "Could not register this phone with your account. Check internet and sign in again."
                    return@launch
                }
            }
            context.getSharedPreferences("phone_finder_tracking", Context.MODE_PRIVATE)
                .edit().putString(LocationForegroundService.KEY_REGISTERED_DEVICE_ID, registeredDeviceId).apply()
            var beaconToken: String? = null
            val deviceId = registeredDeviceId
            if (signedInUser != null && deviceId != null) {
                runCatching { authRepository.provisionRelayBeacon(deviceId).optString("beaconToken") }
                    .onSuccess { token ->
                        if (token.isNotBlank() && token != "null") {
                            beaconToken = token
                            context.getSharedPreferences("phone_finder_tracking", Context.MODE_PRIVATE)
                                .edit().putString(LocationForegroundService.KEY_BEACON_TOKEN, token).apply()
                        }
                    }
                    .onFailure { android.util.Log.w("PhoneFinder", "Beacon provisioning unavailable", it) }
            }
            val serviceIntent = Intent(context, LocationForegroundService::class.java).apply {
                action = LocationForegroundService.ACTION_START
                beaconToken?.let { putExtra(LocationForegroundService.KEY_BEACON_TOKEN, it) }
            }
            try {
                ContextCompat.startForegroundService(context, serviceIntent)
                isTracking = true
                locationText = if (beaconToken != null) "Recovery Ready armed · BLE beacon prepared" else "Recovery Ready armed"
                locationText = "Recovery Ready is armed; waiting for remote Lost Mode activation."
            } catch (e: Exception) {
                isTracking = false
                locationText = "Unable to start tracking"
                android.util.Log.e("PhoneFinder", "Service start failed", e)
            }
        }
    }

    val trackingPermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->

            val locationAllowed =
                permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED

            val beaconPermissionAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED &&
                 ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)
            if (locationAllowed) {
                if (!beaconPermissionAllowed) locationText = "Location tracking active; BLE beacon permission is needed for community finding."
                startTrackingService()
            } else {
                locationText = "Location permission denied"
            }
        }

    fun startTracking() {

        if (isTracking) return

        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val notificationGranted =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED

        val beaconPermissionsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED &&
             ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)

        if ((fineGranted || coarseGranted) && notificationGranted && beaconPermissionsGranted) {

            startTrackingService()

        } else {

            val permissionsToRequest = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                permissionsToRequest.add(Manifest.permission.BLUETOOTH_ADVERTISE)
                permissionsToRequest.add(Manifest.permission.BLUETOOTH_CONNECT)
            }

            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !notificationGranted
            ) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }

            trackingPermissionLauncher.launch(
                permissionsToRequest.toTypedArray()
            )
        }
    }

    fun stopTracking() {

        val stopIntent = Intent(
            context,
            LocationForegroundService::class.java
        ).apply {
            action = LocationForegroundService.ACTION_STOP
        }

        try {
            context.startService(stopIntent)
        } catch (e: Exception) {
            android.util.Log.e(
                "PhoneFinder",
                "Unable to stop tracking",
                e
            )
        }

        isTracking = false
        context.getSharedPreferences("phone_finder_tracking", Context.MODE_PRIVATE)
            .edit().remove(LocationForegroundService.KEY_BEACON_TOKEN).putBoolean("lost_mode_active", false).apply()
        locationText = "Tracking stopped"
        registeredDeviceId?.let { deviceId ->
            coroutineScope.launch {
                runCatching { authRepository.setLostMode(deviceId, false) }
                    .onFailure { android.util.Log.w("PhoneFinder", "Lost Mode cloud sync failed", it) }
            }
        }
    }

    // Restore the user-requested Lost Mode after the activity is recreated.
    LaunchedEffect(Unit) {
        val shouldResume = context.getSharedPreferences(
            "phone_finder_tracking", Context.MODE_PRIVATE
        ).getBoolean("lost_mode_active", false)
        if (shouldResume) {
            val hasLocationPermission =
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (hasLocationPermission) {
                runCatching {
                    ContextCompat.startForegroundService(
                        context,
                        Intent(context, LocationForegroundService::class.java).apply {
                            action = LocationForegroundService.ACTION_START
                        }
                    )
                    isTracking = true
                    locationText = "Live tracking active"
                }.onFailure {
                    isTracking = false
                    locationText = "Unable to resume tracking. Open Lost Mode to retry."
                    android.util.Log.e("PhoneFinder", "Lost Mode recovery failed", it)
                }
            } else {
                isTracking = false
                context.getSharedPreferences("phone_finder_tracking", Context.MODE_PRIVATE)
                    .edit().putBoolean("lost_mode_active", false).apply()
                locationText = "Location permission required to resume Lost Mode"
            }
        }
    }

    val relayPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val scanGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            permissions[Manifest.permission.BLUETOOTH_SCAN] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        val connectGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            permissions[Manifest.permission.BLUETOOTH_CONNECT] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val advertiseGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            permissions[Manifest.permission.BLUETOOTH_ADVERTISE] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
        val locationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (scanGranted && connectGranted && advertiseGranted && locationGranted) {
            coroutineScope.launch {
                relayLoading = true
                val relayPrefs = context.getSharedPreferences("phone_finder_relay_tokens", Context.MODE_PRIVATE)
                relayPrefs.edit().putBoolean("relay_opt_in_local", true).putBoolean("relay_opt_in_synced", false).apply()
                try {
                    ContextCompat.startForegroundService(context, Intent(context, CommunityRelayService::class.java).apply {
                        action = CommunityRelayService.ACTION_START
                    })
                    relayEnabled = true
                    relayMessage = "Community Relay enabled locally. Nearby Bluetooth relays work without internet."
                    runCatching { authRepository.setRelayOptIn(true) }
                        .onSuccess { relayPrefs.edit().putBoolean("relay_opt_in_synced", true).apply() }
                        .onFailure { relayMessage = "Relay is enabled offline; cloud consent will sync when internet returns." }
                } catch (error: Exception) {
                    relayPrefs.edit().putBoolean("relay_opt_in_local", false).apply()
                    relayEnabled = false
                    relayMessage = error.message ?: "Could not start Community Relay."
                } finally { relayLoading = false }
            }
        } else relayMessage = "Bluetooth and location permissions are required to relay sightings."
    }

    fun setCommunityRelay(enabled: Boolean) {
        if (enabled) {
            if (signedInUser == null) {
                relayMessage = "Sign in to enable Community Relay."
                selectedTab = "Account"
                return
            }
            val required = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                required.add(Manifest.permission.BLUETOOTH_SCAN)
                required.add(Manifest.permission.BLUETOOTH_CONNECT)
            required.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) required.add(Manifest.permission.POST_NOTIFICATIONS)
            val missing = required.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
            relayPermissionLauncher.launch(missing.toTypedArray())
        } else {
            coroutineScope.launch {
                relayLoading = true
                val relayPrefs = context.getSharedPreferences("phone_finder_relay_tokens", Context.MODE_PRIVATE)
                relayPrefs.edit().putBoolean("relay_opt_in_local", false).putBoolean("relay_opt_in_synced", false).apply()
                context.startService(Intent(context, CommunityRelayService::class.java).apply {
                    action = CommunityRelayService.ACTION_STOP
                })
                relayEnabled = false
                relayMessage = "Community Relay disabled on this phone."
                runCatching { authRepository.setRelayOptIn(false) }
                    .onSuccess { relayPrefs.edit().putBoolean("relay_opt_in_synced", true).apply() }
                    .onFailure { relayMessage = "Relay stopped locally; opt-out will sync when internet returns." }
                relayLoading = false
            }
        }
    }

    // THEME COLORS

    val background =
        if (isDark) DarkBackground else LightBackground

    val card =
        if (isDark) DarkCard else LightCard

    val text =
        if (isDark) Color(0xFFF1F5F9)
        else Color(0xFF182235)

    val secondary =
        if (isDark) Color(0xFF9AA9BD)
        else Color(0xFF64748B)

    // MAIN SCAFFOLD + DYNAMIC THEME

    PhoneFinderTheme(darkTheme = isDark) {

        if (showSecuritySetup) {
            SecuritySetupDialog(
                security = localSecurityAuth,
                onDismiss = {
                    localSecurityAuth.dismissSetupPrompt()
                    showSecuritySetup = false
                }
            )
        }

        if (securityGateVisible) {
            SecurityUnlockScreen(
                title = securityGateTitle,
                security = localSecurityAuth,
                isDark = isDark,
                onSuccess = {
                    securityGateVisible = false
                    val action = pendingSecurityAction
                    pendingSecurityAction = null
                    action?.invoke()
                },
                onCancel = {
                    if (securityGateTitle != "Unlock Phone Finder") {
                        securityGateVisible = false
                        pendingSecurityAction = null
                    }
                }
            )
        } else         if (!sessionChecked) {
            Box(Modifier.fillMaxSize().background(DarkBackground), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Blue)
            }
        } else if (!hasEnteredApp) {
            PhoneFinderAuthScreen(
                loading = authLoading,
                message = authMessage,
                onLogin = { email, password ->
                    coroutineScope.launch {
                        authLoading = true
                        authMessage = null
                        try {
                            val result = authRepository.login(email, password)
                            val user = result.optJSONObject("user")
                            if (user != null) {
                                signedInUser = user
                                isGuest = false
                                hasEnteredApp = true
                                selectedTab = "Home"
                                // Open the app immediately; cloud device/history sync must not block login.
                                coroutineScope.launch { registerAndSyncCloudData() }
                            } else authMessage = "Login response was incomplete."
                        } catch (error: Exception) {
                            authMessage = error.message ?: "Unable to sign in. Check your connection."
                        } finally { authLoading = false }
                    }
                },
                onSignup = { name, email, password ->
                    coroutineScope.launch {
                        authLoading = true
                        authMessage = null
                        try {
                            val result = authRepository.signup(name, email, password)
                            val user = result.optJSONObject("user")
                            if (user != null) {
                                signedInUser = user
                                isGuest = false
                                hasEnteredApp = true
                                selectedTab = "Home"
                                // Finish account creation first; sync cloud data in the background.
                                coroutineScope.launch { registerAndSyncCloudData() }
                            } else authMessage = "Account response was incomplete."
                        } catch (error: Exception) {
                            authMessage = error.message ?: "Could not create account."
                        } finally { authLoading = false }
                    }
                },
                onContinueWithoutAccount = {
                    isGuest = true
                    hasEnteredApp = true
                    selectedTab = "Home"
                    authMessage = null
                }
            )
        } else {
        Scaffold(
            containerColor = background,

            bottomBar = {

                NavigationBar(
                    containerColor = card,
                    contentColor = text,
                    tonalElevation = 10.dp
                ) {

                    (if (isGuest) listOf(
                        "Home" to "⌂",
                        "Devices" to "▣",
                        "Account" to "♙"
                    ) else listOf(
                        "Home" to "⌂",
                        "Devices" to "▣",
                        "Map" to "⌖",
                        "Lost Mode" to "◈",
                        "History" to "◷",
                        "Settings" to "⚙"
                    )).forEach { (label, icon) ->

                        NavigationBarItem(
                            modifier = Modifier.weight(1f),
                            selected = selectedTab == label,

                            onClick = {
                                selectedTab = label
                            },

                            icon = {
                                Text(icon, fontSize = 21.sp)
                            },

                            label = {
                                Text(
                                    if (label == "Lost Mode") "Lost" else label,
                                    fontSize = 9.sp,
                                    fontWeight = if (selectedTab == label) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            },

                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Blue,
                                selectedTextColor = Blue,
                                indicatorColor = Blue.copy(alpha = 0.13f),
                                unselectedIconColor = secondary,
                                unselectedTextColor = secondary
                            )
                        )
                    }
                }
            }

        ) { padding ->

            // HISTORY SCREEN

            if (selectedTab == "History") {

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    HistoryScreenV2(
                        locations = (savedLocations + cloudLocations).distinctBy {
                            "${it.latitude}:${it.longitude}:${it.timestamp}"
                        }.sortedByDescending { it.timestamp },
                        isDark = isDark,
                        onClearHistory = {
                            coroutineScope.launch {
                                runCatching { authRepository.clearLocations() }
                                locationRepository.deleteAllLocations()
                                cloudLocations = emptyList()
                            }
                        },
                        onOpenMap = { if (isGuest) selectedTab = "Account" else selectedTab = "Map" },
                        modifier = Modifier.fillMaxSize()
                    )
                }

            }

            // DEVICES SCREEN

            else if (selectedTab == "Devices") {

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(background)
                        .padding(padding)
                ) {

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.size(46.dp),
                            shape = RoundedCornerShape(15.dp),
                            color = Blue.copy(alpha = 0.13f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("ᛒ", color = Blue, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Devices",
                                color = text,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Discover and connect nearby phones",
                                color = secondary,
                                fontSize = 12.sp
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Green.copy(alpha = 0.12f)
                        ) {
                            Text(
                                "BLE",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                color = Green,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    DevicesScreen(
                        modifier = Modifier.weight(1f),
                        isDark = isDark,
                        cloudDevices = cloudDeviceNames,
                        onRemoteLocationReceived = { lat, lon ->
                            remoteLatitude = lat
                            remoteLongitude = lon
                        }
                    )
                }

            }

            // FULL SCREEN MAP

            else if (selectedTab == "Map") {

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(background)
                        .padding(padding)
                ) {

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(42.dp)
                                .clickable { selectedTab = "Home" },
                            shape = RoundedCornerShape(14.dp),
                            color = card
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("‹", color = text, fontSize = 30.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Live Map",
                                color = text,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                if (isTracking) "Your location is updating"
                                else "Your saved and connected locations",
                                color = secondary,
                                fontSize = 11.sp
                            )
                            if (cloudDevices.isNotEmpty()) {
                                Box {
                                    Text(
                                        "Device: ${cloudDevices.firstOrNull { it.first == selectedCloudDeviceId }?.second ?: "Select device"} ▾",
                                        color = Blue,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable { showCloudDeviceMenu = true }
                                    )
                                    DropdownMenu(
                                        expanded = showCloudDeviceMenu,
                                        onDismissRequest = { showCloudDeviceMenu = false }
                                    ) {
                                        cloudDevices.forEach { (id, name) ->
                                            DropdownMenuItem(
                                                text = { Text(name) },
                                                onClick = {
                                                    selectedCloudDeviceId = id
                                                    showCloudDeviceMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        StatusPill(
                            if (isTracking) "● LIVE" else "MAP",
                            if (isTracking) Green else Blue
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {

                        PhoneFinderMap(
                            localLatitude = latitude?.toDoubleOrNull(),
                            localLongitude = longitude?.toDoubleOrNull(),
                            // Do not plot this phone's own cloud copy as a second phone.
                            // A remote marker is valid only when another registered device is selected.
                            remoteLatitude = if (selectedCloudDeviceId != null && selectedCloudDeviceId != registeredDeviceId) remoteLatitude else null,
                            remoteLongitude = if (selectedCloudDeviceId != null && selectedCloudDeviceId != registeredDeviceId) remoteLongitude else null,
                            relayLatitude = relayLatitude,
                            relayLongitude = relayLongitude,
                            relayLastSeen = relayLastSeen,
                            isTracking = isTracking,
                            isDark = isDark,
                            isPreview = false,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

            }

            // LOST MODE SCREEN

            else if (selectedTab == "Lost Mode") {

                LostPhoneScreen(
                    isDark = isDark,
                    isTracking = if ((selectedCloudDeviceId ?: registeredDeviceId) == registeredDeviceId) isTracking else remoteLostModeActive,
                    locationText = if ((selectedCloudDeviceId ?: registeredDeviceId) == registeredDeviceId) locationText else if (remoteLatitude != null) "Latest cloud GPS location received" else "Waiting for the selected phone's first cloud location",
                    latitude = if ((selectedCloudDeviceId ?: registeredDeviceId) == registeredDeviceId) latitude else remoteLatitude?.toString(),
                    longitude = if ((selectedCloudDeviceId ?: registeredDeviceId) == registeredDeviceId) longitude else remoteLongitude?.toString(),
                    onStartTracking = {
                        val targetId = selectedCloudDeviceId ?: registeredDeviceId
                        if (targetId == registeredDeviceId) startTracking()
                        else coroutineScope.launch {
                            remoteAlarmMessage = runCatching {
                                authRepository.setLostMode(targetId ?: throw IllegalStateException("Select a registered device."), true)
                                remoteLostModeActive = true
                                "Lost Mode request saved. The target phone must already have Recovery Ready running to receive it."
                            }.getOrElse { it.message ?: "Could not send Lost Mode request." }
                        }
                    },
                    onStopTracking = {
                        val targetId = selectedCloudDeviceId ?: registeredDeviceId
                        if (targetId == registeredDeviceId) requireSecurityAuthentication("Confirm stop Recovery Ready") { stopTracking() }
                        else requireSecurityAuthentication("Confirm remote Lost Mode off") {
                            coroutineScope.launch {
                                remoteAlarmMessage = runCatching {
                                    authRepository.setLostMode(targetId ?: throw IllegalStateException("Select a registered device."), false)
                                    remoteLostModeActive = false
                                    "Lost Mode was turned off in the cloud. The target service must be reachable to apply the change."
                                }.getOrElse { it.message ?: "Could not update Lost Mode." }
                            }
                        }
                    },
                    onRequestAlarm = {
                        val deviceId = selectedCloudDeviceId ?: registeredDeviceId
                        if (deviceId == null) remoteAlarmMessage = "Register this phone and sign in first."
                        else coroutineScope.launch {
                            remoteAlarmMessage = runCatching {
                                authRepository.queueRemoteAlarm(deviceId)
                                "Alarm request sent. The lost phone will ring when it receives the command."
                            }.getOrElse { it.message ?: "Could not send alarm request." }
                        }
                    },
                    alarmMessage = remoteAlarmMessage,
                    remoteDeviceName = cloudDevices.firstOrNull { it.first == (selectedCloudDeviceId ?: registeredDeviceId) }?.second ?: "This phone",
                    remoteDeviceStatus = remoteDeviceStatus,
                    remoteLastSeen = remoteLastSeen,
                    cloudDevices = cloudDevices,
                    selectedCloudDeviceId = selectedCloudDeviceId ?: registeredDeviceId,
                    onSelectCloudDevice = { selectedCloudDeviceId = it },
                    isRemoteTarget = (selectedCloudDeviceId ?: registeredDeviceId) != registeredDeviceId,
                    isLostModeActive = remoteDeviceLostModeActive && remoteDeviceOnline,
                    onOpenMap = { if (isGuest) selectedTab = "Account" else selectedTab = "Map" },
                    modifier = Modifier.padding(padding)
                )

            }

            // ACCOUNT SCREEN
            else if (selectedTab == "Account") {
                val user = signedInUser
                if (user != null) {
                    PhoneFinderAccountScreen(
                        name = user.optString("name"),
                        email = user.optString("email"),
                        onLogout = {
                            requireSecurityAuthentication("Confirm sign out") {
                            coroutineScope.launch {
                                registeredDeviceId?.let { id ->
                                    runCatching { authRepository.setLostMode(id, false) }
                                }
                                runCatching { authRepository.setRelayOptIn(false) }
                                context.startService(Intent(context, CommunityRelayService::class.java).apply {
                                    action = CommunityRelayService.ACTION_STOP
                                })
                                context.startService(Intent(context, LocationForegroundService::class.java).apply {
                                    action = LocationForegroundService.ACTION_STOP
                                })
                                context.getSharedPreferences("phone_finder_tracking", Context.MODE_PRIVATE)
                                    .edit().putBoolean("lost_mode_active", false).remove(LocationForegroundService.KEY_BEACON_TOKEN).apply()
                                authRepository.logout()
                                signedInUser = null
                                registeredDeviceId = null
                                cloudLocations = emptyList()
                                cloudDeviceNames = emptyList()
                                cloudDevices = emptyList()
                                selectedCloudDeviceId = null
                                relayEnabled = false
                                isGuest = false
                                hasEnteredApp = false
                                selectedTab = "Home"
                                authMessage = "You have been signed out."
                            }
                            }
                        },
                        onChangePassword = { current, new ->
                            coroutineScope.launch {
                                authLoading = true
                                authMessage = null
                                try {
                                    authRepository.changePassword(current, new)
                                    authMessage = "Password updated successfully."
                                } catch (error: Exception) {
                                    authMessage = error.message ?: "Could not update password."
                                } finally { authLoading = false }
                            }
                        },
                        onDeleteAccount = { password ->
                            coroutineScope.launch {
                                authLoading = true
                                authMessage = null
                                try {
                                    authRepository.deleteAccount(password)
                                    context.startService(Intent(context, CommunityRelayService::class.java).apply {
                                        action = CommunityRelayService.ACTION_STOP
                                    })
                                    context.startService(Intent(context, LocationForegroundService::class.java).apply {
                                        action = LocationForegroundService.ACTION_STOP
                                    })
                                    context.getSharedPreferences("phone_finder_tracking", Context.MODE_PRIVATE)
                                        .edit().putBoolean("lost_mode_active", false).remove(LocationForegroundService.KEY_BEACON_TOKEN).apply()
                                    authRepository.logout()
                                    signedInUser = null
                                    registeredDeviceId = null
                                    cloudLocations = emptyList()
                                    cloudDeviceNames = emptyList()
                                    cloudDevices = emptyList()
                                    selectedCloudDeviceId = null
                                    relayEnabled = false
                                    isGuest = false
                                    hasEnteredApp = false
                                    selectedTab = "Home"
                                    authMessage = "Account and cloud data deleted."
                                } catch (error: Exception) {
                                    authMessage = error.message ?: "Could not delete account."
                                } finally { authLoading = false }
                            }
                        },
                        loading = authLoading,
                        message = authMessage,
                        modifier = Modifier.padding(padding)
                    )
                } else {
                    PhoneFinderAuthScreen(
                        modifier = Modifier.padding(padding),
                        loading = authLoading,
                        message = authMessage,
                        onLogin = { email, password ->
                            coroutineScope.launch {
                                authLoading = true
                                authMessage = null
                                try {
                                    val result = authRepository.login(email, password)
                                    signedInUser = result.optJSONObject("user")
                                    if (signedInUser != null) {
                                        isGuest = false
                                        hasEnteredApp = true
                                        selectedTab = "Home"
                                        // A user may sign in from Guest mode; initialize cloud data now.
                                        coroutineScope.launch { registerAndSyncCloudData() }
                                    }
                                    authMessage = if (signedInUser != null) "Signed in successfully." else "Login response was incomplete."
                                } catch (error: Exception) {
                                    authMessage = error.message ?: "Unable to sign in. Check your connection."
                                } finally { authLoading = false }
                            }
                        },
                        onSignup = { name, email, password ->
                            coroutineScope.launch {
                                authLoading = true
                                authMessage = null
                                try {
                                    val result = authRepository.signup(name, email, password)
                                    val user = result.optJSONObject("user")
                                    if (user != null) {
                                        signedInUser = user
                                        isGuest = false
                                        hasEnteredApp = true
                                        selectedTab = "Home"
                                        coroutineScope.launch { registerAndSyncCloudData() }
                                    } else authMessage = "Account response was incomplete."
                                } catch (error: Exception) {
                                    authMessage = error.message ?: "Could not create account."
                                } finally { authLoading = false }
                            }
                        },
                        onContinueWithoutAccount = { selectedTab = "Home" }
                    )
                }
            }

            // COMMUNITY RELAY SCREEN

            else if (selectedTab == "Relay") {
                CommunityRelayScreen(
                    enabled = relayEnabled,
                    loading = relayLoading,
                    message = relayMessage,
                    onToggle = { setCommunityRelay(it) },
                    modifier = Modifier.padding(padding)
                )
            }

            // SETTINGS SCREEN

            else if (selectedTab == "Settings") {

                SettingsScreenV2(
                    isDark = isDark,
                    onThemeChange = { isDark = it },
                    onOpenDevices = { selectedTab = "Devices" },
                    onOpenHistory = { selectedTab = "History" },
                    onOpenAccount = { authMessage = null; selectedTab = "Account" },
                    onOpenRelay = { selectedTab = "Relay"; relayMessage = null },
                    onOpenSecurityCenter = { selectedTab = "Security Center" },
                    modifier = Modifier.padding(padding)
                )

            }

            // SECURITY CENTER

            else if (selectedTab == "Security Center") {

                SecurityCenterScreen(
                    isDark = isDark,
                    onRequireAuthentication = { action ->
                        requireSecurityAuthentication("Confirm security change", action)
                    },
                    modifier = Modifier.padding(padding)
                )

            }

            // HOME SCREEN

            else {
                HomeDashboard(
                    isDark = isDark,
                    displayName = signedInUser?.optString("name")?.trim()
                        ?.takeIf { it.isNotEmpty() && it != "null" }
                        ?: signedInUser?.optString("email")?.substringBefore("@")
                            ?.takeIf { it.isNotBlank() }
                        ?: "Guest",
                    batteryPercent = batteryPercent,
                    locationText = locationText,
                    latitude = latitude?.toDoubleOrNull(),
                    longitude = longitude?.toDoubleOrNull(),
                    remoteLatitude = remoteLatitude,
                    remoteLongitude = remoteLongitude,
                    isTracking = isTracking,
                    onToggleTheme = { isDark = !isDark },
                    onGetCurrentLocation = { requestLocation() },
                    onOpenMap = { selectedTab = "Map" },
                    onOpenDevices = { selectedTab = "Devices" },
                    onOpenLostMode = { if (isGuest) selectedTab = "Account" else selectedTab = "Lost Mode" },
                    onOpenSettings = { if (isGuest) selectedTab = "Account" else selectedTab = "Settings" },
                    modifier = Modifier.padding(padding)
                )
            }
        }
        }
    }
}

// LOST MODE SCREEN

@Composable
fun LostModeScreen(
    isDark: Boolean,
    isTracking: Boolean,
    locationText: String,
    latitude: String?,
    longitude: String?,
    onStartTracking: () -> Unit,
    onStopTracking: () -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier
) {

    val text = MaterialTheme.colorScheme.onBackground
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val card = MaterialTheme.colorScheme.surface

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),

        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {

        Text(
            "Lost Mode",
            color = text,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            "Location and tracking controls for your device.",
            color = secondary,
            fontSize = 13.sp
        )

        // STATUS CARD

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(card)
                .border(
                    1.dp,
                    if (isTracking) Green.copy(alpha = 0.4f)
                    else Blue.copy(alpha = 0.2f),
                    RoundedCornerShape(24.dp)
                )
                .padding(20.dp)
        ) {

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {

                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            (if (isTracking) Green else Blue)
                                .copy(alpha = 0.14f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "⌖",
                        fontSize = 29.sp,
                        color = if (isTracking) Green else Blue
                    )
                }

                Spacer(Modifier.width(14.dp))

                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        "Device Tracking",
                        color = text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        if (isTracking) "Currently active"
                        else "Currently inactive",
                        color = if (isTracking) Green else secondary,
                        fontSize = 12.sp
                    )
                }

                StatusPill(
                    if (isTracking) "● Active" else "Stopped",
                    if (isTracking) Green else secondary
                )
            }

            Spacer(Modifier.height(22.dp))

            Text(
                "Current status",
                color = secondary,
                fontSize = 12.sp
            )

            Text(
                locationText,
                color = text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )

            if (latitude != null && longitude != null) {

                Spacer(Modifier.height(14.dp))

                Text(
                    "Latitude: $latitude",
                    color = secondary,
                    fontSize = 12.sp
                )

                Text(
                    "Longitude: $longitude",
                    color = secondary,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(22.dp))

            Button(
                onClick = {
                    if (isTracking) onStopTracking()
                    else onStartTracking()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isTracking) {
                        Color(0xFFDC3545)
                    } else {
                        Blue
                    }
                )
            ) {
                Text(
                    if (isTracking) "Stop Tracking"
                    else "Start Tracking",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = onOpenMap,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(15.dp)
            ) {
                Text("View Device on Map")
            }
        }

        // INFORMATION CARD

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(card)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    RoundedCornerShape(20.dp)
                )
                .padding(18.dp)
        ) {

            Text(
                "How Lost Mode works",
                color = text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(10.dp))

            Text(
                "Start tracking to use the location foreground service. " +
                        "Your device's location is saved in your local history.",
                color = secondary,
                fontSize = 13.sp
            )

            Spacer(Modifier.height(12.dp))

            Text(
                "Note: Remote locking, remote alarm and internet-based " +
                        "tracking are not implemented yet. Bluetooth location " +
                        "sharing requires the other device to participate.",
                color = secondary,
                fontSize = 12.sp
            )
        }
    }
}

// SETTINGS SCREEN

@Composable
fun SettingsScreen(
    isDark: Boolean,
    onThemeChange: (Boolean) -> Unit,
    onOpenDevices: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier
) {

    val text = MaterialTheme.colorScheme.onBackground
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val card = MaterialTheme.colorScheme.surface

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),

        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {

        Text(
            "Settings",
            color = text,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            "Customize your Phone Finder experience.",
            color = secondary,
            fontSize = 13.sp
        )

        // APPEARANCE

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(card)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    RoundedCornerShape(22.dp)
                )
                .padding(18.dp)
        ) {

            Text(
                "Appearance",
                color = text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Blue.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (isDark) "☾" else "☀",
                        color = Blue,
                        fontSize = 23.sp
                    )
                }

                Spacer(Modifier.width(13.dp))

                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        "Dark Theme",
                        color = text,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        if (isDark) "Dark appearance enabled"
                        else "Light appearance enabled",
                        color = secondary,
                        fontSize = 12.sp
                    )
                }

                Switch(
                    checked = isDark,
                    onCheckedChange = onThemeChange
                )
            }
        }

        // DEVICE SETTINGS

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(card)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    RoundedCornerShape(22.dp)
                )
                .padding(18.dp)
        ) {

            Text(
                "Devices & Connections",
                color = text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(12.dp))

            SettingsRow(
                icon = "ᛒ",
                title = "Bluetooth Devices",
                subtitle = "Discover nearby phones",
                onClick = onOpenDevices
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = secondary.copy(alpha = 0.2f)
            )

            SettingsRow(
                icon = "◷",
                title = "Location History",
                subtitle = "View saved GPS records",
                onClick = onOpenHistory
            )
        }

        // APP INFORMATION

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(card)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    RoundedCornerShape(22.dp)
                )
                .padding(18.dp)
        ) {

            Text(
                "About Phone Finder",
                color = text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(12.dp))

            Text(
                "Phone Finder",
                color = text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                "Version 1.0",
                color = secondary,
                fontSize = 12.sp
            )

            Spacer(Modifier.height(12.dp))

            Text(
                "A device discovery and location utility using GPS " +
                        "and Bluetooth connectivity.",
                color = secondary,
                fontSize = 13.sp
            )
        }

        Text(
            "Phone Finder • Made for safer device discovery",
            color = secondary,
            fontSize = 11.sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        )
    }
}

// SETTINGS ROW

@Composable
fun SettingsRow(
    icon: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {

    val text = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                onClick()
            }
            .padding(vertical = 5.dp),

        verticalAlignment = Alignment.CenterVertically
    ) {

        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Blue.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                icon,
                color = Blue,
                fontSize = 22.sp
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f)
        ) {

            Text(
                title,
                color = text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                subtitle,
                color = secondary,
                fontSize = 11.sp
            )
        }

        Text(
            "›",
            color = secondary,
            fontSize = 25.sp
        )
    }
}

// STATUS PILL

@Composable
fun StatusPill(
    label: String,
    color: Color
) {

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.13f))
            .padding(
                horizontal = 10.dp,
                vertical = 7.dp
            ),

        verticalAlignment = Alignment.CenterVertically
    ) {

        Text(
            label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

// ACTION CARD

@Composable
fun ActionCard(
    title: String,
    subtitle: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {

    Column(
        modifier = modifier
            .height(108.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(color)
            .border(
                1.dp,
                Color.White.copy(alpha = 0.18f),
                RoundedCornerShape(19.dp)
            )
            .clickable {
                onClick()
            }
            .padding(14.dp),

        verticalArrangement = Arrangement.Center
    ) {

        Text(
            title,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(5.dp))

        Text(
            subtitle,
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 11.sp
        )
    }
}

// CHANNEL CARD

@Composable
fun ChannelCard(
    icon: String,
    title: String,
    status: String,
    statusColor: Color,
    card: Color,
    text: Color,
    secondary: Color,
    modifier: Modifier = Modifier
) {

    Column(
        modifier = modifier
            .height(112.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(card)
            .border(
                1.dp,
                statusColor.copy(alpha = 0.22f),
                RoundedCornerShape(16.dp)
            )
            .padding(10.dp),

        verticalArrangement = Arrangement.SpaceBetween
    ) {

        Text(
            icon,
            color = Blue,
            fontSize = 23.sp
        )

        Text(
            title,
            color = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            status,
            color = statusColor,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// LOCATION HISTORY SCREEN

@Composable
fun HistoryScreen(
    locations: List<LocationEntity>,
    isDark: Boolean,
    onClearHistory: () -> Unit
) {

    var showClearDialog by remember {
        mutableStateOf(false)
    }

    val background =
        if (isDark) DarkBackground else LightBackground

    val card =
        if (isDark) DarkCard else LightCard

    val text =
        if (isDark) Color.White else Color(0xFF172033)

    val secondary =
        if (isDark) Color(0xFFA5B1C2) else Color(0xFF64748B)

    val dateFormatter = remember {
        SimpleDateFormat(
            "dd MMM yyyy, hh:mm:ss a",
            Locale.getDefault()
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),

        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {

        Text(
            "Location History",
            color = text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            "${locations.size} saved location records",
            color = secondary,
            fontSize = 13.sp
        )

        if (locations.isNotEmpty()) {

            Button(
                onClick = {
                    showClearDialog = true
                },

                modifier = Modifier.fillMaxWidth(),

                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFDC3545)
                ),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
            ) {

                Text(
                    "Clear History",
                    color = Color.White
                )
            }

            locations.forEach { location ->

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(card)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                            RoundedCornerShape(18.dp)
                        )
                        .padding(16.dp),

                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {

                    Row(
                        modifier = Modifier.fillMaxWidth(),

                        horizontalArrangement =
                            Arrangement.SpaceBetween,

                        verticalAlignment =
                            Alignment.CenterVertically
                    ) {

                        Text(
                            "Location #${location.id}",
                            color = text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )

                        StatusPill("Saved", Green)
                    }

                    Text(
                        "Latitude: ${location.latitude}",
                        color = secondary,
                        fontSize = 13.sp
                    )

                    Text(
                        "Longitude: ${location.longitude}",
                        color = secondary,
                        fontSize = 13.sp
                    )

                    Text(
                        "Date: ${dateFormatter.format(Date(location.timestamp))}",
                        color = Blue,
                        fontSize = 12.sp
                    )
                }
            }

        } else {

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(card)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        RoundedCornerShape(18.dp)
                    )
                    .padding(25.dp),

                horizontalAlignment = Alignment.CenterHorizontally
            ) {

                Text(
                    "◷",
                    fontSize = 42.sp,
                    color = Blue
                )

                Spacer(Modifier.height(12.dp))

                Text(
                    "No Location History",
                    color = text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    "Your saved GPS locations will appear here.",
                    color = secondary,
                    fontSize = 13.sp
                )
            }
        }
    }

    if (showClearDialog) {

        AlertDialog(
            onDismissRequest = {
                showClearDialog = false
            },

            title = {
                Text("Clear Location History?")
            },

            text = {
                Text(
                    "All saved location records will be deleted. This action cannot be undone."
                )
            },

            confirmButton = {

                TextButton(
                    onClick = {
                        onClearHistory()
                        showClearDialog = false
                    }
                ) {
                    Text(
                        "Clear",
                        color = Color(0xFFDC3545)
                    )
                }
            },

            dismissButton = {

                TextButton(
                    onClick = {
                        showClearDialog = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}