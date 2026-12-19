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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        setContent {
            PhoneFinderApp()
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

    var isTracking by remember {
        mutableStateOf(false)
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
        selectedTab = "Home"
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

        val serviceIntent = Intent(
            context,
            LocationForegroundService::class.java
        ).apply {
            action = LocationForegroundService.ACTION_START
        }

        try {

            ContextCompat.startForegroundService(
                context,
                serviceIntent
            )

            isTracking = true
            locationText = "Live tracking active"

        } catch (e: Exception) {

            isTracking = false
            locationText = "Unable to start tracking"

            android.util.Log.e(
                "PhoneFinder",
                "Service start failed",
                e
            )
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

            if (locationAllowed) {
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

        if ((fineGranted || coarseGranted) && notificationGranted) {

            startTrackingService()

        } else {

            val permissionsToRequest = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )

            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !notificationGranted
            ) {
                permissionsToRequest.add(
                    Manifest.permission.POST_NOTIFICATIONS
                )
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
        locationText = "Tracking stopped"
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

        Scaffold(
            containerColor = background,

            bottomBar = {

                NavigationBar(
                    containerColor = card,
                    contentColor = text,
                    tonalElevation = 10.dp
                ) {

                    listOf(
                        "Home" to "⌂",
                        "Devices" to "▣",
                        "Map" to "⌖",
                        "Lost Mode" to "◈",
                        "History" to "◷",
                        "Settings" to "⚙"
                    ).forEach { (label, icon) ->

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
                    HistoryScreen(
                        locations = savedLocations,
                        isDark = isDark,
                        onClearHistory = {
                            coroutineScope.launch(Dispatchers.IO) {
                                locationRepository.deleteAllLocations()
                            }
                        }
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

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                    ) {

                        Text(
                            "Nearby devices",
                            color = text,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            "Bluetooth discovery and connection",
                            color = secondary,
                            fontSize = 13.sp
                        )
                    }

                    DevicesScreen(
                        modifier = Modifier.weight(1f),
                        isDark = isDark,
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
                            .padding(horizontal = 16.dp, vertical = 10.dp),

                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Text(
                            "‹",
                            color = text,
                            fontSize = 34.sp,
                            modifier = Modifier
                                .clickable {
                                    selectedTab = "Home"
                                }
                                .padding(end = 14.dp)
                        )

                        Column(
                            modifier = Modifier.weight(1f)
                        ) {

                            Text(
                                "Live Map",
                                color = text,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )

                            Text(
                                if (isTracking) "Live tracking active"
                                else "Map preview",
                                color = secondary,
                                fontSize = 12.sp
                            )
                        }

                        StatusPill(
                            if (isTracking) "● Live" else "Ready",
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

                LostModeScreen(
                    isDark = isDark,
                    isTracking = isTracking,
                    locationText = locationText,
                    latitude = latitude,
                    longitude = longitude,
                    onStartTracking = {
                        startTracking()
                    },
                    onStopTracking = {
                        stopTracking()
                    },
                    onOpenMap = {
                        selectedTab = "Map"
                    },
                    modifier = Modifier.padding(padding)
                )

            }

            // SETTINGS SCREEN

            else if (selectedTab == "Settings") {

                SettingsScreen(
                    isDark = isDark,
                    onThemeChange = {
                        isDark = it
                    },
                    onOpenDevices = {
                        selectedTab = "Devices"
                    },
                    onOpenHistory = {
                        selectedTab = "History"
                    },
                    modifier = Modifier.padding(padding)
                )

            }

            // HOME SCREEN

            else {

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(background)
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),

                    verticalArrangement = Arrangement.spacedBy(13.dp)
                ) {

                    // HEADER

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Blue),

                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "P",
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(
                            modifier = Modifier.weight(1f)
                        ) {

                            Text(
                                "YOUR DEVICES",
                                color = secondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )

                            Text(
                                "Phone Finder",
                                color = text,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            if (isDark) "☀" else "☾",
                            color = text,
                            fontSize = 25.sp,

                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    isDark = !isDark
                                }
                                .padding(10.dp)
                        )
                    }

                    // CLEAN DEVICE OVERVIEW

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(card)
                            .border(
                                1.dp,
                                Blue.copy(alpha = 0.18f),
                                RoundedCornerShape(20.dp)
                            )
                            .padding(14.dp)
                    ) {

                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {

                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(Blue.copy(alpha = 0.15f)),

                                contentAlignment = Alignment.Center
                            ) {

                                Text(
                                    "▣",
                                    color = Blue,
                                    fontSize = 26.sp
                                )
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(
                                modifier = Modifier.weight(1f)
                            ) {

                                Text(
                                    "My Device",
                                    color = text,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold
                                )

                                Text(
                                    "Primary smartphone",
                                    color = secondary,
                                    fontSize = 12.sp
                                )
                            }

                            StatusPill("● Online", Green)
                        }

                        Spacer(Modifier.height(12.dp))

                        // MAP PREVIEW

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(148.dp)
                                .clip(RoundedCornerShape(18.dp))
                        ) {

                            PhoneFinderMap(
                                localLatitude = latitude?.toDoubleOrNull(),
                                localLongitude = longitude?.toDoubleOrNull(),
                                remoteLatitude = remoteLatitude,
                                remoteLongitude = remoteLongitude,
                                isTracking = isTracking,
                                isDark = isDark,
                                isPreview = true,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable {
                                        selectedTab = "Map"
                                    }
                            )

                            Text(
                                "⛶ Open Full Map",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,

                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Blue)
                                    .clickable {
                                        selectedTab = "Map"
                                    }
                                    .padding(
                                        horizontal = 13.dp,
                                        vertical = 9.dp
                                    )
                            )
                        }

                        Spacer(Modifier.height(17.dp))

                        // BATTERY AND LOCATION STATUS

                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {

                            Column(
                                modifier = Modifier.weight(1f)
                            ) {

                                Text(
                                    "⌖ Location",
                                    color = secondary,
                                    fontSize = 12.sp
                                )

                                Text(
                                    locationText,
                                    color = text,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.End
                            ) {

                                Text(
                                    "Battery",
                                    color = secondary,
                                    fontSize = 12.sp
                                )

                                Text(
                                    batteryPercent?.let { "$it%" } ?: "--",
                                    color = text,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "MY PHONE",
                                    color = Blue,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    if (latitude != null && longitude != null) "Location available"
                                    else "Waiting for location",
                                    color = secondary,
                                    fontSize = 11.sp
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "CONNECTED PHONE",
                                    color = Green,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    if (remoteLatitude != null && remoteLongitude != null) "BLE location received"
                                    else "Waiting for BLE location",
                                    color = secondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Spacer(Modifier.height(15.dp))

                        Button(
                            onClick = {
                                requestLocation()
                            },

                            modifier = Modifier.fillMaxWidth(),

                            colors = ButtonDefaults.buttonColors(
                                containerColor = Blue
                            ),

                            shape = RoundedCornerShape(15.dp)
                        ) {

                            Text(
                                "Get Current Location",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (isTracking) {

                            Spacer(Modifier.height(9.dp))

                            Button(
                                onClick = {
                                    stopTracking()
                                },

                                modifier = Modifier.fillMaxWidth(),

                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFDC3545)
                                ),

                                shape = RoundedCornerShape(15.dp)
                            ) {

                                Text(
                                    "Stop Live Tracking",
                                    color = Color.White
                                )
                            }
                        }
                    }

                    // QUICK ACTIONS

                    Text(
                        "Quick actions",
                        color = text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {

                        ActionCard(
                            title = "Lost Mode",
                            subtitle = "Protect your device",
                            color = Color(0xFF9C3975),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                selectedTab = "Lost Mode"
                            }
                        )

                        ActionCard(
                            title = if (isTracking) "Tracking Active"
                            else "Live Tracking",

                            subtitle = if (isTracking) "GPS is running"
                            else "Locate your device",

                            color = Blue,
                            modifier = Modifier.weight(1f),

                            onClick = {
                                if (!isTracking) {
                                    startTracking()
                                } else {
                                    selectedTab = "Map"
                                }
                            }
                        )
                    }

                    // TRACKING STATUS

                    Text(
                        "Device status",
                        color = text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {

                        ChannelCard(
                            "◎", "GPS",
                            if (latitude != null) "Location ready"
                            else "Waiting",
                            if (latitude != null) Green else Blue,
                            card, text, secondary,
                            Modifier.weight(1f)
                        )

                        ChannelCard(
                            "ᛒ", "Bluetooth",
                            "Open Devices",
                            Blue,
                            card, text, secondary,
                            Modifier
                                .weight(1f)
                                .clickable {
                                    selectedTab = "Devices"
                                }
                        )

                        ChannelCard(
                            "●", "Connected phone",
                            if (remoteLatitude != null && remoteLongitude != null) "Location received"
                            else "Not sharing",
                            if (remoteLatitude != null && remoteLongitude != null) Green else secondary,
                            card, text, secondary,
                            Modifier.weight(1f)
                        )
                    }

                    // DEVICES SHORTCUT

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(19.dp))
                            .background(card)
                            .border(
                                1.dp,
                                Blue.copy(alpha = 0.15f),
                                RoundedCornerShape(19.dp)
                            )
                            .clickable {
                                selectedTab = "Devices"
                            }
                            .padding(17.dp),

                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Box(
                            modifier = Modifier
                                .size(45.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Blue.copy(alpha = 0.14f)),

                            contentAlignment = Alignment.Center
                        ) {

                            Text(
                                "ᛒ",
                                color = Blue,
                                fontSize = 25.sp
                            )
                        }

                        Spacer(Modifier.width(13.dp))

                        Column(
                            modifier = Modifier.weight(1f)
                        ) {

                            Text(
                                "Bluetooth Devices",
                                color = text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )

                            Text(
                                "Discover and connect nearby phones",
                                color = secondary,
                                fontSize = 11.sp
                            )
                        }

                        Text(
                            "›",
                            color = Blue,
                            fontSize = 27.sp
                        )
                    }

                    // SETTINGS SHORTCUT

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(card)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                RoundedCornerShape(18.dp)
                            )
                            .clickable {
                                selectedTab = "Settings"
                            }
                            .padding(16.dp),

                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Text("⚙", fontSize = 25.sp)

                        Spacer(Modifier.width(12.dp))

                        Column(
                            modifier = Modifier.weight(1f)
                        ) {

                            Text(
                                "App Settings",
                                color = text,
                                fontWeight = FontWeight.Bold
                            )

                            Text(
                                "Theme and app preferences",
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

                    Text(
                        "Phone Finder • Secure Device Protection",
                        color = secondary,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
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