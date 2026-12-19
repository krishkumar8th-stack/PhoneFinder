package com.krish.phonefinder

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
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
    onRemoteLocationReceived: (Double, Double) -> Unit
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
        mutableStateOf(gattManager.isConnected())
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

                "connect" -> arrayOf(
                    Manifest.permission.BLUETOOTH_CONNECT
                )

                else -> emptyArray()
            }
        } else {
            if (action == "scan") {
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

        isAdvertising = advertiser.isCurrentlyAdvertising()
        serverReady = gattManager.isServerReady()
        isConnected = gattManager.isConnected()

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

                    // A BLE link is not usable until service discovery succeeds.
                    message == "GATT READY: DATA EXCHANGE AVAILABLE" -> {
                        isConnected = true
                    }

                    message == "GATT CLIENT DISCONNECTED" ||
                            message == "GATT SERVER: PHONE DISCONNECTED" ||
                            message.startsWith("GATT CLIENT CONNECTION FAILED") ||
                            message.startsWith("GATT SERVICE DISCOVERY FAILED") ||
                            message == "PHONE FINDER SERVICE NOT FOUND" ||
                            message == "PHONE FINDER CHARACTERISTIC NOT FOUND" ||
                            message == "REMOTE CHARACTERISTIC NOT WRITABLE" -> {
                        isConnected = false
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
    fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = cardColor
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {

        Text(
            "Nearby Devices",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = textColor
        )

        Text(
            "Find and connect with nearby Phone Finder devices.",
            fontSize = 13.sp,
            color = secondaryColor
        )

        SectionCard {
            Text(
                "Bluetooth",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = textColor
            )

            Text(
                bleStatus,
                fontSize = 12.sp,
                color = secondaryColor
            )

            Button(
                onClick = {
                    if (isScanning) stopScanningNow()
                    else requestBleAction("scan")
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = blue
                )
            ) {
                Text(
                    if (isScanning) "Stop Scanning"
                    else "Find Nearby Phones"
                )
            }

            OutlinedButton(
                onClick = {
                    if (isAdvertising) stopAdvertisingNow()
                    else requestBleAction("advertise")
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (isAdvertising) "Stop Advertising"
                    else "Make My Phone Discoverable"
                )
            }
        }

        SectionCard {
            Text(
                "Found Phones (${nearbyDevices.size})",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = textColor
            )

            if (nearbyDevices.isEmpty()) {
                Text(
                    "No nearby Phone Finder devices found. Start scanning to search.",
                    color = secondaryColor,
                    fontSize = 13.sp
                )
            } else {
                nearbyDevices.forEach { device ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isDark) Color(0xFF202D42)
                                else Color(0xFFF1F5F9),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(12.dp)
                    ) {
                        Text(
                            device.id,
                            color = textColor,
                            fontWeight = FontWeight.Medium
                        )

                        Text(
                            "Signal: ${device.rssi} dBm",
                            color = secondaryColor,
                            fontSize = 12.sp
                        )

                        Spacer(Modifier.height(6.dp))

                        Button(
                            onClick = {
                                connectToPhone(device.address)
                            },
                            enabled = device.address.isNotBlank() &&
                                    !isConnected,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Connect")
                        }
                    }
                }
            }
        }

        SectionCard {
            Text(
                "Live Location",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = textColor
            )

            Text(
                if (isSharingLocation) "Location sharing is ON"
                else "Location sharing is OFF",
                color = if (isSharingLocation) green else secondaryColor,
                fontSize = 13.sp
            )

            Button(
                onClick = {
                    if (isSharingLocation) stopLocationSharing()
                    else requestLocationSharing()
                },
                modifier = Modifier.fillMaxWidth(),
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

        SectionCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Advanced Details",
                    color = textColor,
                    fontWeight = FontWeight.SemiBold
                )

                TextButton(
                    onClick = {
                        showAdvanced = !showAdvanced
                    }
                ) {
                    Text(if (showAdvanced) "Hide" else "Show")
                }
            }

            if (showAdvanced) {
                Text(
                    "Connection: ${
                        if (isConnected) "Connected"
                        else "Not connected"
                    }",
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
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Send Test Message")
                }
            }
        }
    }
}