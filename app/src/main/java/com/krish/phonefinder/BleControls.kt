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
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.*

private data class NearbyBleDevice(
    val id: String,
    val rssi: Int,
    val address: String
)

/*
 * Shared BLE session.
 * Managers survive when the Devices composable leaves composition.
 */
private object PhoneFinderBleSession {

    data class Session(
        val advertiser: BleAdvertiser,
        val scanner: BleScanner,
        val gattManager: BleGattManager
    )

    @Volatile
    private var instance: Session? = null

    fun get(context: Context): Session {
        return instance ?: synchronized(this) {
            instance ?: Session(
                advertiser = BleAdvertiser(context.applicationContext),
                scanner = BleScanner(context.applicationContext),
                gattManager = BleGattManager(context.applicationContext)
            ).also {
                instance = it
            }
        }
    }
}

@Composable
fun BleControls(
    isDark: Boolean,
    onRemoteLocationReceived: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    // Always use the latest callback supplied by MainActivity.
    val currentRemoteLocationCallback by rememberUpdatedState(
        onRemoteLocationReceived
    )

    val session = remember {
        PhoneFinderBleSession.get(context)
    }

    val advertiser = session.advertiser
    val scanner = session.scanner
    val gattManager = session.gattManager

    val fusedLocationClient = remember {
        LocationServices.getFusedLocationProviderClient(context)
    }

    val bluetoothAdapter = remember {
        (context.getSystemService(
            Context.BLUETOOTH_SERVICE
        ) as BluetoothManager).adapter
    }

    var isAdvertising by remember {
        mutableStateOf(advertiser.isCurrentlyAdvertising())
    }

    var isScanning by remember {
        mutableStateOf(false)
    }

    var isConnected by remember {
        mutableStateOf(gattManager.hasAnyConnection())
    }

    var serverReady by remember {
        mutableStateOf(gattManager.isServerReady())
    }

    var isSharingLocation by remember {
        mutableStateOf(false)
    }

    var pendingAdvertising by remember {
        mutableStateOf(false)
    }

    var pendingAction by remember {
        mutableStateOf("")
    }

    var showAdvanced by remember {
        mutableStateOf(false)
    }

    var bleStatus by remember {
        mutableStateOf(
            if (gattManager.isConnected()) "Connected"
            else "Bluetooth is ready"
        )
    }

    var receivedMessage by remember {
        mutableStateOf("No message received")
    }

    var receivedLocation by remember {
        mutableStateOf("No location received yet")
    }

    var sentLocation by remember {
        mutableStateOf("Waiting for GPS")
    }

    val nearbyDevices = remember {
        mutableStateListOf<NearbyBleDevice>()
    }

    val cardColor =
        if (isDark) Color(0xFF151F30) else Color.White

    val textColor =
        if (isDark) Color(0xFFF1F5F9) else Color(0xFF182235)

    val secondaryColor =
        if (isDark) Color(0xFF9AA9BD) else Color(0xFF64748B)

    val blue = Color(0xFF3478F6)
    val green = Color(0xFF12B886)
    val red = Color(0xFFDC3545)

    fun permissionsFor(action: String): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            when (action) {
                "advertise" -> arrayOf(
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT
                )

                "scan" -> arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
                )

                "discover" -> arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT
                )

                "connect" -> arrayOf(
                    Manifest.permission.BLUETOOTH_CONNECT
                )

                else -> emptyArray()
            }
        } else {
            if (action == "scan" || action == "discover") {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            } else {
                emptyArray()
            }
        }
    }

    fun hasPermissions(action: String): Boolean {
        return permissionsFor(action).all {
            ContextCompat.checkSelfPermission(context, it) ==
                    PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        return fine || coarse
    }

    fun startAdvertisingNow() {
        try {
            bleStatus = "Starting advertising..."

            if (!advertiser.startAdvertising()) {
                isAdvertising = false
                bleStatus = "Advertising could not start"
            }
        } catch (e: Exception) {
            isAdvertising = false
            bleStatus = "Advertising error: ${e.message}"
        }
    }

    fun startGattAndAdvertise() {
        try {
            if (serverReady || gattManager.isServerReady()) {
                serverReady = true
                startAdvertisingNow()
                return
            }

            pendingAdvertising = true
            bleStatus = "Starting GATT server..."

            if (!gattManager.startServer()) {
                pendingAdvertising = false
                bleStatus = "GATT server could not start"
            }
        } catch (e: Exception) {
            pendingAdvertising = false
            bleStatus = "GATT error: ${e.message}"
        }
    }

    fun startScanningNow() {
        nearbyDevices.clear()
        bleStatus = "Searching for nearby phones..."

        try {
            scanner.startScanning(
                onDeviceFound = { deviceId, rssi ->
                    val index = nearbyDevices.indexOfFirst {
                        it.id == deviceId
                    }

                    if (index >= 0) {
                        nearbyDevices[index] =
                            nearbyDevices[index].copy(rssi = rssi)
                    }
                },
                onError = { error ->
                    isScanning = false
                    bleStatus = error
                }
            )

            isScanning = scanner.isCurrentlyScanning()
        } catch (e: Exception) {
            isScanning = false
            bleStatus = "Scan error: ${e.message}"
        }
    }

    fun performAction(action: String) {
        when (action) {
            "advertise" -> startGattAndAdvertise()
            "scan" -> startScanningNow()
            "discover" -> {
                startGattAndAdvertise()
                startScanningNow()
            }
        }
    }

    val bluetoothEnableLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val action = pendingAction
                pendingAction = ""

                if (action.isNotEmpty()) {
                    performAction(action)
                }
            } else {
                pendingAction = ""
                bleStatus = "Bluetooth enable cancelled"
            }
        }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            val action = pendingAction

            if (action.isNotEmpty() && hasPermissions(action)) {
                try {
                    if (bluetoothAdapter == null) {
                        pendingAction = ""
                        bleStatus = "Bluetooth is not supported"
                    } else if (bluetoothAdapter.isEnabled) {
                        pendingAction = ""
                        performAction(action)
                    } else {
                        bluetoothEnableLauncher.launch(
                            android.content.Intent(
                                BluetoothAdapter.ACTION_REQUEST_ENABLE
                            )
                        )
                    }
                } catch (e: SecurityException) {
                    pendingAction = ""
                    bleStatus = "Bluetooth permission required"
                }
            } else {
                pendingAction = ""
                bleStatus = "Bluetooth permission denied"
            }
        }

    fun requestBleAction(action: String) {
        if (!hasPermissions(action)) {
            pendingAction = action
            permissionLauncher.launch(permissionsFor(action))
            return
        }

        if (bluetoothAdapter == null) {
            bleStatus = "Bluetooth is not supported"
            return
        }

        try {
            if (!bluetoothAdapter.isEnabled) {
                pendingAction = action

                bluetoothEnableLauncher.launch(
                    android.content.Intent(
                        BluetoothAdapter.ACTION_REQUEST_ENABLE
                    )
                )
            } else {
                performAction(action)
            }
        } catch (e: SecurityException) {
            bleStatus = "Bluetooth permission required"
        }
    }

    fun connectToPhone(address: String) {
        if (!hasPermissions("connect")) {
            bleStatus = "Bluetooth Connect permission required"
            return
        }

        try {
            bleStatus = "Connecting..."

            if (!gattManager.connectToDevice(address)) {
                bleStatus = "Connection could not start"
            }
        } catch (e: Exception) {
            bleStatus = "Connection error: ${e.message}"
        }
    }

    fun stopAdvertisingNow() {
        try {
            advertiser.stopAdvertising()
        } catch (_: SecurityException) {
            bleStatus = "Bluetooth permission required"
        }

        isAdvertising = false
        pendingAdvertising = false
        bleStatus = "Advertising stopped"
    }

    fun stopScanningNow() {
        try {
            scanner.stopScanning()
        } catch (_: SecurityException) {
            bleStatus = "Bluetooth permission required"
        }

        isScanning = false
        bleStatus = "Scanning stopped"
    }

    val locationCallback = remember {
        object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return

                val latitude = location.latitude
                val longitude = location.longitude

                mainHandler.post {
                    sentLocation = String.format(
                        java.util.Locale.US,
                        "%.5f, %.5f",
                        latitude,
                        longitude
                    )

                    if (gattManager.isConnected()) {
                        if (gattManager.sendLocation(latitude, longitude)) {
                            bleStatus = "Sending live location..."
                        }
                    } else {
                        bleStatus =
                            "GPS active - waiting for BLE connection"
                    }
                }
            }
        }
    }

    fun startLocationSharingNow() {
        if (!hasLocationPermission()) {
            bleStatus = "Location permission required"
            return
        }

        try {
            val request = LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY,
                10000L
            ).setMinUpdateIntervalMillis(5000L).build()

            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                Looper.getMainLooper()
            ).addOnSuccessListener {
                isSharingLocation = true
                bleStatus = "Live GPS sharing started"
            }.addOnFailureListener {
                isSharingLocation = false
                bleStatus = "GPS error: ${it.message}"
            }
        } catch (e: Exception) {
            isSharingLocation = false
            bleStatus = "GPS error: ${e.message}"
        }
    }

    val locationSettingsLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                startLocationSharingNow()
            } else {
                bleStatus = "Please enable device Location"
            }
        }

    fun checkLocationSettingsAndStart() {
        val request = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            10000L
        ).setMinUpdateIntervalMillis(5000L).build()

        val settingsRequest = LocationSettingsRequest.Builder()
            .addLocationRequest(request)
            .setAlwaysShow(true)
            .build()

        LocationServices.getSettingsClient(context)
            .checkLocationSettings(settingsRequest)
            .addOnSuccessListener {
                startLocationSharingNow()
            }
            .addOnFailureListener { exception ->
                if (exception is ResolvableApiException) {
                    try {
                        locationSettingsLauncher.launch(
                            IntentSenderRequest.Builder(
                                exception.resolution
                            ).build()
                        )
                    } catch (_: Exception) {
                        bleStatus = "Unable to open Location Settings"
                    }
                } else {
                    bleStatus = "Please enable device Location"
                }
            }
    }

    val locationPermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            if (hasLocationPermission()) {
                checkLocationSettingsAndStart()
            } else {
                bleStatus = "Location permission denied"
            }
        }

    fun requestLocationSharing() {
        if (hasLocationPermission()) {
            checkLocationSettingsAndStart()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    fun stopLocationSharing() {
        try {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        } catch (_: SecurityException) {
        }

        isSharingLocation = false
        bleStatus = "Live location sharing stopped"
    }

    DisposableEffect(advertiser, scanner, gattManager) {

        // Once Nearby Devices permission has been granted, discovery starts
        // automatically whenever the Devices screen is opened.
        if (hasPermissions("discover") && bluetoothAdapter?.isEnabled == true) {
            performAction("discover")
        }

        val bluetoothStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return

                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_ON -> {
                        if (hasPermissions("discover")) {
                            performAction("discover")
                        } else {
                            bleStatus = "Allow Nearby Devices to start discovery"
                        }
                    }

                    BluetoothAdapter.STATE_OFF -> {
                        stopScanningNow()
                        stopAdvertisingNow()
                        bleStatus = "Bluetooth is off"
                    }
                }
            }
        }

        ContextCompat.registerReceiver(
            context,
            bluetoothStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        isAdvertising = advertiser.isCurrentlyAdvertising()
        serverReady = gattManager.isServerReady()
        isConnected = gattManager.hasAnyConnection()

        advertiser.onStatusChanged = { message ->
            mainHandler.post {
                bleStatus = message

                when {
                    message == "BLE ADVERTISING STARTED SUCCESSFULLY" ->
                        isAdvertising = true

                    message.startsWith("ADVERTISING FAILED") ->
                        isAdvertising = false

                    message == "BLE ADVERTISING STOPPED" ->
                        isAdvertising = false
                }
            }
        }

        scanner.onStatusChanged = { message ->
            mainHandler.post {
                bleStatus = message

                when {
                    message == "BLE SCANNING STARTED" ->
                        isScanning = true

                    message == "BLE SCANNING STOPPED" ->
                        isScanning = false

                    message.contains("failed", true) ||
                            message.contains("error", true) ->
                        isScanning = false
                }
            }
        }

        scanner.onDeviceAddressFound = { deviceId, address ->
            mainHandler.post {
                val index = nearbyDevices.indexOfFirst {
                    it.id == deviceId
                }

                if (index >= 0) {
                    nearbyDevices[index] =
                        nearbyDevices[index].copy(address = address)
                } else {
                    nearbyDevices.add(
                        NearbyBleDevice(deviceId, -100, address)
                    )
                }
            }
        }

        gattManager.onStatusChanged = { message ->
            mainHandler.post {
                bleStatus = message

                when {
                    message == "GATT SERVER READY" -> {
                        serverReady = true

                        if (pendingAdvertising) {
                            pendingAdvertising = false
                            startAdvertisingNow()
                        }
                    }

                    // Either phone can be the GATT client or the GATT server.
                    message == "GATT READY: DATA EXCHANGE AVAILABLE" ||
                            message == "GATT SERVER: PHONE CONNECTED" ||
                            message == "LIVE LOCATION RECEIVED" -> {
                        // Receiving a valid location packet proves that the
                        // remote GATT peer is connected to this phone.
                        isConnected = true
                    }

                    message == "GATT CLIENT DISCONNECTED" ||
                            message == "GATT SERVER: PHONE DISCONNECTED" ||
                            message.startsWith("GATT CLIENT CONNECTION FAILED") ||
                            message.startsWith("GATT SERVICE DISCOVERY FAILED") ||
                            message == "PHONE FINDER SERVICE NOT FOUND" ||
                            message == "PHONE FINDER CHARACTERISTIC NOT FOUND" ||
                            message == "REMOTE CHARACTERISTIC NOT WRITABLE" -> {
                        isConnected = gattManager.hasAnyConnection()
                    }
                }
            }
        }

        gattManager.onMessageReceived = { message ->
            mainHandler.post {
                receivedMessage = message
            }
        }

        /*
         * IMPORTANT:
         * This callback remains registered even after Devices screen
         * leaves composition. This allows MainActivity to receive
         * remote location updates on Home and Map screens.
         */
        gattManager.onLocationReceived = { latitude, longitude ->
            mainHandler.post {
                receivedLocation =
                    "Latitude: $latitude\nLongitude: $longitude"

                currentRemoteLocationCallback(latitude, longitude)
            }
        }

        onDispose {
            runCatching {
                context.unregisterReceiver(bluetoothStateReceiver)
            }

            // Screen-specific callbacks can be detached.
            advertiser.onStatusChanged = null
            scanner.onStatusChanged = null
            scanner.onDeviceAddressFound = null

            gattManager.onStatusChanged = null
            gattManager.onMessageReceived = null

            // DO NOT clear gattManager.onLocationReceived here.
            // It must continue forwarding remote GPS coordinates
            // to MainActivity after navigation.

            try {
                scanner.stopScanning()
                fusedLocationClient.removeLocationUpdates(locationCallback)
            } catch (_: SecurityException) {
            }
        }
    }

    @Composable
    fun SectionCard(
        title: String,
        subtitle: String? = null,
        content: @Composable ColumnScope.() -> Unit
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = cardColor),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text(
                    title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        fontSize = 12.sp,
                        color = secondaryColor
                    )
                }
                content()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionCard(
            title = "Bluetooth connection",
            subtitle = "Find and connect to another Phone Finder device."
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = when {
                        isConnected -> green.copy(alpha = 0.14f)
                        isAdvertising || isScanning -> blue.copy(alpha = 0.14f)
                        else -> secondaryColor.copy(alpha = 0.12f)
                    }
                ) {
                    Text(
                        when {
                            isConnected -> "CONNECTED"
                            isScanning -> "SCANNING"
                            isAdvertising -> "ADVERTISING"
                            else -> "READY"
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        color = when {
                            isConnected -> green
                            isAdvertising || isScanning -> blue
                            else -> secondaryColor
                        },
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    if (isConnected) "BLE link ready" else bleStatus,
                    modifier = Modifier.weight(1f),
                    color = secondaryColor,
                    fontSize = 12.sp,
                    maxLines = 2
                )
            }

            Button(
                onClick = {
                    if (isScanning || isAdvertising) {
                        stopScanningNow()
                        stopAdvertisingNow()
                    } else {
                        requestBleAction("discover")
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = blue)
            ) {
                Text(
                    if (isScanning || isAdvertising) "Stop Nearby Discovery"
                    else "Start Nearby Discovery"
                )
            }

            Text(
                "Discovery uses Bluetooth. GPS is only needed when you start Live Location.",
                color = secondaryColor,
                fontSize = 11.sp
            )
        }

        SectionCard(
            title = "Nearby phones",
            subtitle = if (nearbyDevices.isEmpty()) {
                "Nearby Phone Finder devices will appear here."
            } else {
                "${nearbyDevices.size} phone(s) found"
            }
        ) {
            if (nearbyDevices.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isDark) Color(0xFF202D42) else Color(0xFFF1F5F9)
                ) {
                    Text(
                        "No devices found yet. Tap “Find Nearby Phones” to scan.",
                        modifier = Modifier.padding(14.dp),
                        color = secondaryColor,
                        fontSize = 13.sp
                    )
                }
            } else {
                nearbyDevices.forEach { device ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = if (isDark) Color(0xFF202D42) else Color(0xFFF1F5F9)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    device.id,
                                    color = textColor,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    "${device.rssi} dBm",
                                    color = secondaryColor,
                                    fontSize = 11.sp
                                )
                            }
                            val deviceConnected =
                                gattManager.isDeviceConnected(device.address)

                            Button(
                                onClick = { connectToPhone(device.address) },
                                enabled = device.address.isNotBlank() &&
                                        (!isConnected || deviceConnected),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 42.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (deviceConnected) green else blue
                                )
                            ) {
                                Text(if (deviceConnected) "Connected" else "Connect")
                            }
                        }
                    }
                }
            }
        }

        SectionCard(
            title = "Location sharing",
            subtitle = "Share your location with the connected phone."
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = (if (isSharingLocation) green else secondaryColor).copy(alpha = 0.14f)
                ) {
                    Text(
                        if (isSharingLocation) "SHARING ON" else "SHARING OFF",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        color = if (isSharingLocation) green else secondaryColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    "GPS updates",
                    color = secondaryColor,
                    fontSize = 12.sp
                )
            }

            Button(
                onClick = {
                    if (isSharingLocation) stopLocationSharing()
                    else requestLocationSharing()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isSharingLocation) red else green
                )
            ) {
                Text(
                    if (isSharingLocation) "Stop Location Sharing"
                    else "Start Location Sharing"
                )
            }

            Text(
                "My location: $sentLocation",
                color = secondaryColor,
                fontSize = 12.sp
            )
        }

        SectionCard(title = "Connection details") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Connection diagnostics",
                    modifier = Modifier.weight(1f),
                    color = secondaryColor,
                    fontSize = 12.sp,
                    maxLines = 1
                )
                TextButton(onClick = { showAdvanced = !showAdvanced }) {
                    Text(if (showAdvanced) "Hide" else "View")
                }
            }

            if (showAdvanced) {
                Text(
                    "Connection: ${if (isConnected) "Connected" else "Not connected"}",
                    color = secondaryColor,
                    fontSize = 13.sp
                )
                Text(
                    "Received location: $receivedLocation",
                    color = secondaryColor,
                    fontSize = 12.sp
                )
                Text(
                    "Received message: $receivedMessage",
                    color = secondaryColor,
                    fontSize = 12.sp
                )
                Button(
                    onClick = {
                        if (!gattManager.sendMessage("Hello Phone!")) {
                            bleStatus = "Message could not be sent"
                        }
                    },
                    enabled = isConnected,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Send Test Message")
                }
            }
        }
    }
}