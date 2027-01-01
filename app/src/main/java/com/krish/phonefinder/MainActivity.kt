package com.krish.phonefinder

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.BatteryManager

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.core.content.ContextCompat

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
import kotlinx.coroutines.delay

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        runCatching {
            AirplaneModeProtectionService.start(this)
        }.onFailure {
            android.util.Log.e("AirplaneModeProtection", "Unable to start protection monitor", it)
        }

        setContent {
            PhoneFinderEntry {
                PhoneFinderApp()
            }
        }
    }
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
    var securityCodeLoading by remember { mutableStateOf(false) }
    var authMessage by remember { mutableStateOf<String?>(null) }
    var signedInUser by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var registeredDeviceId by remember { mutableStateOf<String?>(null) }
    var relayEnabled by remember { mutableStateOf(false) }
    var pendingBluetoothAction by remember { mutableStateOf<String?>(null) }
    var bluetoothActionReady by remember { mutableStateOf<String?>(null) }
    var bluetoothWasTurnedOff by remember { mutableStateOf(false) }
    var relayLoading by remember { mutableStateOf(false) }
    var relayMessage by remember { mutableStateOf<String?>(null) }
    var remoteAlarmMessage by remember { mutableStateOf<String?>(null) }
    var myStatusDevices by remember { mutableStateOf(org.json.JSONArray()) }
    var myStatusLoading by remember { mutableStateOf(false) }
    var myStatusMessage by remember { mutableStateOf<String?>(null) }
    var lostPhoneStatusLoading by remember { mutableStateOf(false) }
    var lostPhoneStatusMessage by remember { mutableStateOf<String?>(null) }
    var lostPhoneStatusResult by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var verifiedLostPhoneEmail by remember { mutableStateOf<String?>(null) }
    var myStatusSecurityCodeSet by remember { mutableStateOf(false) }
    var verifiedLostPhoneCode by remember { mutableStateOf<String?>(null) }
    var cloudLocations by remember { mutableStateOf<List<LocationEntity>>(emptyList()) }
    var cloudDeviceNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var cloudDevices by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selectedCloudDeviceId by remember { mutableStateOf<String?>(null) }
    var showCloudDeviceMenu by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            android.util.Log.w("PhoneFinder", "Notification permission denied; automatic security alerts may be hidden.")
        }
    }

    val phoneStatePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        android.util.Log.i("PhoneFinder", "READ_PHONE_STATE permission granted=$granted")
        if (!granted) {
            android.util.Log.w("PhoneFinder", "SIM/network automatic protection requires Phone permission.")
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            phoneStatePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    val bluetoothEnableLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter?.isEnabled == true) {
            bluetoothActionReady = pendingBluetoothAction
        } else {
            relayMessage = "Bluetooth enable request was cancelled. Turn Bluetooth on to use BLE features."
            pendingBluetoothAction = null
        }
    }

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
                    val timestamp = runCatching { java.time.Instant.parse(item.optString("recordedAt")).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
                    val stableId = item.optString("_id").hashCode().toLong()
                    LocationEntity(id = -(kotlin.math.abs(stableId).coerceAtMost((Int.MAX_VALUE - 1).toLong()).toInt() + 1), latitude = item.optDouble("latitude"), longitude = item.optDouble("longitude"), timestamp = timestamp)
                }
            }
        } catch (error: Exception) {
            android.util.Log.w("PhoneFinder", "Cloud sync unavailable: ${error.message}")
        }
    }
    var hasEnteredApp by remember { mutableStateOf(false) }
    var isGuest by remember { mutableStateOf(false) }
    var sessionChecked by remember { mutableStateOf(false) }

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
            runCatching { authRepository.getRelayOptIn().optBoolean("enabled", false) }
                .onSuccess { enabled ->
                    relayEnabled = enabled
                    if (enabled) {
                        val scanGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                        val connectGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                        val locationGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val bluetoothEnabled = runCatching {
                            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled == true
                        }.getOrDefault(false)
                        if (scanGranted && connectGranted && locationGranted && bluetoothEnabled) {
                            runCatching {
                                ContextCompat.startForegroundService(context, Intent(context, CommunityRelayService::class.java).apply {
                                    action = CommunityRelayService.ACTION_START
                                })
                            }.onFailure { relayMessage = "Open Community Relay to resume: ${it.message}" }
                        } else if (!bluetoothEnabled) {
                            relayEnabled = false
                            runCatching { authRepository.setRelayOptIn(false) }
                            relayMessage = "Bluetooth is OFF. Community Relay has been disabled."
                        }
                    }
                }
                .onFailure { relayMessage = it.message ?: "Could not load relay preference." }
        } else { relayEnabled = false }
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

    var mapLocationHistory by remember {
        mutableStateOf<List<PhoneFinderMapPoint>>(emptyList())
    }

    var selectedRelayToken by remember { mutableStateOf<String?>(null) }
    var selectedCloudDeviceTracking by remember { mutableStateOf(false) }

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

    LaunchedEffect(selectedTab, signedInUser) {
        if (selectedTab == "My Status" && signedInUser != null) {
            while (true) {
                runCatching { authRepository.getMyStatus() }
                    .onSuccess { status ->
                        myStatusDevices = status.optJSONArray("devices") ?: org.json.JSONArray()
                        myStatusSecurityCodeSet = status.optJSONObject("account")?.optBoolean("securityCodeSet") == true
                    }
                    .onFailure { myStatusMessage = it.message ?: "My Status refresh failed." }
                delay(5_000L)
            }
        }
    }

    LaunchedEffect(selectedTab, verifiedLostPhoneEmail, verifiedLostPhoneCode) {
        val email = verifiedLostPhoneEmail
        val code = verifiedLostPhoneCode
        if (selectedTab == "Lost Phone Status" && email != null && code != null) {
            // Refresh immediately after verification, then keep the recovery feed current.
            while (true) {
                runCatching { authRepository.verifyLostPhoneStatus(email, code) }
                    .onSuccess { lostPhoneStatusResult = it; lostPhoneStatusMessage = "Live status connected • checking every 2.5 seconds." }
                    .onFailure { lostPhoneStatusMessage = it.message ?: "Live status refresh failed." }
                delay(2_500L)
            }
        }
    }

    BackHandler(enabled = selectedTab != "Home") {
        selectedTab = if (selectedTab == "Security Center") "Settings" else "Home"
    }

    // Live Lost Mode GPS uploads are handled by LocationForegroundService, including in background.

    // Build one timeline from direct Lost Mode GPS and Community Relay sightings.
    // Relay coordinates are the finder phone's position at detection time, so they
    // are displayed as approximate detection locations rather than exact lost-phone GPS.
    LaunchedEffect(selectedTab, selectedCloudDeviceId, registeredDeviceId, signedInUser, selectedRelayToken) {
        val deviceId = selectedCloudDeviceId ?: registeredDeviceId
        if (selectedTab == "Map" && selectedRelayToken != null) {
            mapLocationHistory = emptyList()
            remoteLatitude = null
            remoteLongitude = null
            while (true) {
                val token = selectedRelayToken
                if (token != null) {
                    val prefs = context.getSharedPreferences("phone_finder_relay_detection_history", Context.MODE_PRIVATE)
                    val records = runCatching {
                        org.json.JSONArray(prefs.getString("detections", "[]") ?: "[]")
                    }.getOrElse { org.json.JSONArray() }
                    val points = mutableListOf<PhoneFinderMapPoint>()
                    for (index in 0 until records.length()) {
                        val item = records.optJSONObject(index) ?: continue
                        if (item.optString("deviceKey", item.optString("token")) != token) continue
                        val lat = item.optDouble("latitude", Double.NaN)
                        val lon = item.optDouble("longitude", Double.NaN)
                        val timestamp = item.optLong("detectedAt")
                        val accuracy = item.optDouble("accuracyMeters", Double.NaN).takeIf { it.isFinite() }
                        if (lat.isFinite() && lon.isFinite() && timestamp > 0L) {
                            points.add(PhoneFinderMapPoint(lat, lon, timestamp, "RELAY", accuracy))
                        }
                    }
                    val ordered = points.distinctBy { "${it.timestamp}:${it.latitude}:${it.longitude}" }
                        .sortedBy { it.timestamp }.takeLast(200)
                    mapLocationHistory = ordered
                    ordered.lastOrNull()?.let { latest ->
                        remoteLatitude = latest.latitude
                        remoteLongitude = latest.longitude
                    } ?: run {
                        remoteLatitude = null
                        remoteLongitude = null
                    }
                }
                delay(5_000L)
            }
        } else if (signedInUser != null && deviceId != null &&
            (selectedTab == "Map" || selectedTab == "Lost Mode")) {
            mapLocationHistory = emptyList()
            remoteLatitude = null
            remoteLongitude = null

            while (true) {
                val timeline = mutableListOf<PhoneFinderMapPoint>()
                var liveHistoryLoaded = false
                var relayHistoryLoaded = false

                runCatching { authRepository.getLocations() }
                    .onSuccess { response ->
                        liveHistoryLoaded = true
                        val locations = response.optJSONArray("locations")
                        if (locations != null) {
                            for (index in 0 until locations.length()) {
                                val item = locations.optJSONObject(index) ?: continue
                                if (item.optString("deviceId") != deviceId ||
                                    item.optString("source") != "lost_mode") continue
                                val lat = item.optDouble("latitude", Double.NaN)
                                val lon = item.optDouble("longitude", Double.NaN)
                                val timestamp = runCatching {
                                    java.time.Instant.parse(item.optString("recordedAt")).toEpochMilli()
                                }.getOrDefault(0L)
                                if (lat.isFinite() && lon.isFinite() && timestamp > 0L) {
                                    timeline.add(PhoneFinderMapPoint(lat, lon, timestamp, "LIVE"))
                                }
                            }
                        }
                    }
                    .onFailure { android.util.Log.w("PhoneFinder", "Live location history refresh failed", it) }

                runCatching { authRepository.getRelaySightings(deviceId) }
                    .onSuccess { response ->
                        relayHistoryLoaded = true
                        val sightings = response.optJSONArray("sightings")
                        if (sightings != null) {
                            for (index in 0 until sightings.length()) {
                                val item = sightings.optJSONObject(index) ?: continue
                                val lat = item.optDouble("latitude", Double.NaN)
                                val lon = item.optDouble("longitude", Double.NaN)
                                val timestamp = runCatching {
                                    java.time.Instant.parse(item.optString("seenAt")).toEpochMilli()
                                }.getOrDefault(0L)
                                val accuracy = if (item.isNull("accuracyMeters")) null
                                    else item.optDouble("accuracyMeters", Double.NaN).takeIf { it.isFinite() }
                                if (lat.isFinite() && lon.isFinite() && timestamp > 0L) {
                                    timeline.add(PhoneFinderMapPoint(lat, lon, timestamp, "RELAY", accuracy))
                                }
                            }
                        }
                    }
                    .onFailure { android.util.Log.w("PhoneFinder", "Relay sighting refresh failed", it) }

                if (liveHistoryLoaded && relayHistoryLoaded) {
                    val ordered = timeline.distinctBy {
                        "${it.source}:${it.timestamp}:${it.latitude}:${it.longitude}"
                    }.sortedBy { it.timestamp }.takeLast(200)
                    mapLocationHistory = ordered
                    val latestLive = ordered.lastOrNull { it.source == "LIVE" }
                    val latestRelay = ordered.lastOrNull { it.source == "RELAY" }
                    val liveIsFresh = latestLive != null &&
                        System.currentTimeMillis() - latestLive.timestamp <= 90_000L
                    val latestForMap = if (liveIsFresh) latestLive else latestRelay
                    latestForMap?.let { latest ->
                        remoteLatitude = latest.latitude
                        remoteLongitude = latest.longitude
                    } ?: run {
                        remoteLatitude = null
                        remoteLongitude = null
                    }
                }
                delay(5_000L)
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

    LaunchedEffect(selectedTab) {
        if (selectedTab == "Lost Phone Status") {
            while (true) {
                fetchCurrentLocation()
                delay(15_000L)
            }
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
            // Keep the server-provisioned BLE identity across Lost Mode sessions.
            // It is required to advertise the same beacon while offline.
            if (signedInUser != null && registeredDeviceId == null) {
                runCatching { registerAndSyncCloudData() }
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
                locationText = if (beaconToken != null) "Lost Mode and BLE beacon active" else "Live tracking active"
                deviceId?.let { id ->
                    runCatching { authRepository.setLostMode(id, true) }
                        .onFailure { android.util.Log.w("PhoneFinder", "Lost Mode cloud sync failed", it) }
                }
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
                val bluetoothAdapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                if (bluetoothAdapter == null) {
                    locationText = "Bluetooth is not available on this device."
                } else if (!bluetoothAdapter.isEnabled) {
                    pendingBluetoothAction = "lost_mode"
                    bluetoothEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                } else {
                    startTrackingService()
                }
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
            val bluetoothAdapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            if (bluetoothAdapter == null) {
                locationText = "Bluetooth is not available on this device."
            } else if (!bluetoothAdapter.isEnabled) {
                pendingBluetoothAction = "lost_mode"
                bluetoothEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } else {
                startTrackingService()
            }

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
        // Preserve the provisioned beacon token; only stop the current Lost Mode session.
        context.getSharedPreferences("phone_finder_tracking", Context.MODE_PRIVATE)
            .edit().putBoolean("lost_mode_active", false).apply()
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
            val bluetoothEnabled = runCatching {
                (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled == true
            }.getOrDefault(false)
            if (hasLocationPermission && bluetoothEnabled) {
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
                locationText = if (hasLocationPermission) {
                    "Bluetooth is OFF. Lost Mode has been stopped."
                } else {
                    "Location permission required to resume Lost Mode"
                }
                registeredDeviceId?.let { id ->
                    coroutineScope.launch { runCatching { authRepository.setLostMode(id, false) } }
                }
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
        val locationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (scanGranted && connectGranted && locationGranted) {
            val bluetoothAdapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            if (bluetoothAdapter == null) {
                relayMessage = "Bluetooth is not available on this device."
                return@rememberLauncherForActivityResult
            }
            if (!bluetoothAdapter.isEnabled) {
                pendingBluetoothAction = "community_relay"
                bluetoothEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                return@rememberLauncherForActivityResult
            }
            coroutineScope.launch {
                relayLoading = true
                try {
                    authRepository.setRelayOptIn(true)
                    ContextCompat.startForegroundService(context, Intent(context, CommunityRelayService::class.java).apply {
                        action = CommunityRelayService.ACTION_START
                    })
                    relayEnabled = true
                    relayMessage = "Community Relay enabled. This phone may share its location for matching lost-device sightings."
                } catch (error: Exception) {
                    relayMessage = error.message ?: "Could not enable Community Relay."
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
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) required.add(Manifest.permission.POST_NOTIFICATIONS)
            val missing = required.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
            relayPermissionLauncher.launch(missing.toTypedArray())
        } else {
            coroutineScope.launch {
                relayLoading = true
                try {
                    authRepository.setRelayOptIn(false)
                    context.startService(Intent(context, CommunityRelayService::class.java).apply {
                        action = CommunityRelayService.ACTION_STOP
                    })
                    relayEnabled = false
                    relayMessage = "Community Relay disabled."
                } catch (error: Exception) {
                    relayMessage = error.message ?: "Could not disable Community Relay."
                } finally { relayLoading = false }
            }
        }
    }

    LaunchedEffect(bluetoothActionReady) {
        when (bluetoothActionReady) {
            "lost_mode" -> startTracking()
            "community_relay" -> setCommunityRelay(true)
        }
        bluetoothActionReady = null
        pendingBluetoothAction = null
    }

    DisposableEffect(context) {
        val bluetoothReceiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_OFF) bluetoothWasTurnedOff = true
            }
        }
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        ContextCompat.registerReceiver(context, bluetoothReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(bluetoothReceiver) } }
    }

    LaunchedEffect(bluetoothWasTurnedOff) {
        if (bluetoothWasTurnedOff) {
            bluetoothWasTurnedOff = false
            if (isTracking) stopTracking()
            if (relayEnabled) setCommunityRelay(false)
            locationText = "Bluetooth turned off. Lost Mode stopped."
            relayMessage = "Bluetooth turned off. Community Relay stopped."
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

        if (!sessionChecked) {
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
                onSignup = { name, email, password, securityCode ->
                    coroutineScope.launch {
                        authLoading = true
                        authMessage = null
                        try {
                            val result = authRepository.signup(name, email, password, securityCode)
                            val user = result.optJSONObject("user")
                            if (user != null) {
                                // Keep the signup security code available for offline verification on this device.
                                LocalSecurityCodeStore.save(context, securityCode)
                                authMessage = "Account created. Security code saved on this phone."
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
                        "Lost Phone Status" to "⌖",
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
                                if (label == "Map") selectedRelayToken = null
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
                            remoteLatitude = remoteLatitude,
                            remoteLongitude = remoteLongitude,
                            locationHistory = mapLocationHistory,
                            isTracking = isTracking || selectedCloudDeviceTracking,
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
                    isTracking = isTracking,
                    locationText = locationText,
                    latitude = latitude,
                    longitude = longitude,
                    onStartTracking = { startTracking() },
                    onStopTracking = { stopTracking() },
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
                        },
                        onSaveSecurityCode = { code ->
                            coroutineScope.launch {
                                securityCodeLoading = true
                                authMessage = null
                                try {
                                    authRepository.setRecoverySecurityCode(code)
                                    LocalSecurityCodeStore.save(context, code)
                                    authMessage = "Security code saved for account recovery and offline verification on this phone."
                                } catch (error: Exception) {
                                    authMessage = error.message ?: "Could not save security code."
                                } finally { securityCodeLoading = false }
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
                        securityCodeLoading = securityCodeLoading,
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
                        onSignup = { name, email, password, securityCode ->
                            coroutineScope.launch {
                                authLoading = true
                                authMessage = null
                                try {
                                    val result = authRepository.signup(name, email, password, securityCode)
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
                    onOpenMap = { token ->
                        selectedRelayToken = token
                        selectedTab = "Map"
                    },
                    modifier = Modifier.padding(padding)
                )
            }

            // Account-level recovery code is managed from the signed-in Account screen.
            // MY STATUS: account-authenticated recovery dashboard
            else if (selectedTab == "My Status") {
                MyStatusScreen(
                    devices = myStatusDevices,
                    loading = myStatusLoading,
                    message = myStatusMessage,
                    isDark = isDark,
                    accountEmail = signedInUser?.optString("email").orEmpty(),
                    securityCodeSet = myStatusSecurityCodeSet,
                    onRefresh = {
                        coroutineScope.launch {
                            myStatusLoading = true
                            myStatusMessage = null
                            try {
                                val status = authRepository.getMyStatus()
                                myStatusDevices = status.optJSONArray("devices") ?: org.json.JSONArray()
                                myStatusSecurityCodeSet = status.optJSONObject("account")?.optBoolean("securityCodeSet") == true
                                myStatusMessage = if (myStatusDevices.length() == 0) "No registered phones found." else "Status refreshed."
                            } catch (error: Exception) {
                                myStatusMessage = error.message ?: "Could not load My Status."
                            } finally { myStatusLoading = false }
                        }
                    },
                    onOpenMap = { deviceId ->
                        selectedCloudDeviceId = deviceId
                        selectedRelayToken = null
                        selectedCloudDeviceTracking = (0 until myStatusDevices.length())
                            .mapNotNull { myStatusDevices.optJSONObject(it) }
                            .firstOrNull { it.optString("deviceId") == deviceId }
                            ?.optBoolean("lostModeActive") == true
                        selectedTab = "Map"
                    },
                    modifier = Modifier.padding(padding)
                )
                LaunchedEffect(Unit) {
                    myStatusLoading = true
                    runCatching { authRepository.getMyStatus() }
                        .onSuccess { status ->
                            myStatusDevices = status.optJSONArray("devices") ?: org.json.JSONArray()
                            myStatusSecurityCodeSet = status.optJSONObject("account")?.optBoolean("securityCodeSet") == true
                            myStatusMessage = null
                        }
                        .onFailure { myStatusMessage = it.message ?: "Could not load My Status." }
                    myStatusLoading = false
                }
            }

            // LOST PHONE STATUS: public account email + security code lookup
            else if (selectedTab == "Lost Phone Status") {
                LostPhoneStatusScreen(
                    isDark = isDark,
                    loading = lostPhoneStatusLoading,
                    message = lostPhoneStatusMessage,
                    result = lostPhoneStatusResult,
                    localLatitude = latitude?.toDoubleOrNull(),
                    localLongitude = longitude?.toDoubleOrNull(),
                    onVerify = { email, code ->
                        coroutineScope.launch {
                            lostPhoneStatusLoading = true
                            lostPhoneStatusMessage = null
                            lostPhoneStatusResult = null
                            try {
                                lostPhoneStatusResult = authRepository.verifyLostPhoneStatus(email, code)
                                verifiedLostPhoneEmail = email
                                verifiedLostPhoneCode = code
                                lostPhoneStatusMessage = "Verification successful. Status will refresh automatically."
                            } catch (error: Exception) {
                                lostPhoneStatusMessage = error.message ?: "Could not verify this phone."
                            } finally { lostPhoneStatusLoading = false }
                        }
                    },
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
                    onOpenMyStatus = { myStatusMessage = null; selectedTab = "My Status" },
                    onOpenLostPhoneStatus = { lostPhoneStatusMessage = null; lostPhoneStatusResult = null; verifiedLostPhoneEmail = null; verifiedLostPhoneCode = null; selectedTab = "Lost Phone Status" },
                    onOpenSecurityCenter = { selectedTab = "Security Center" },
                    modifier = Modifier.padding(padding)
                )

            }

            // SECURITY CENTER

            else if (selectedTab == "Security Center") {

                SecurityCenterScreen(
                    isDark = isDark,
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