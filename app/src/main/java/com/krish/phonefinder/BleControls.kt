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
import androidx.compose.ui.draw.clip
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
    val name: String,
    val rssi: Int,
    val address: String,
    val isPhoneFinder: Boolean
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
            if (gattManager.hasAnyConnection()) "Connected"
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

                    if (gattManager.hasAnyConnection()) {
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
                        runCatching { gattManager.cleanup() }
                        serverReady = false
                        isConnected = false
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

        scanner.onNearbyDeviceFound = { name, address, rssi, isPhoneFinder ->
            mainHandler.post {
                val index = nearbyDevices.indexOfFirst { it.address == address }
                val stableId = if (isPhoneFinder) {
                    nearbyDevices.getOrNull(index)?.id ?: "Phone Finder"
                } else {
                    name
                }
                val device = NearbyBleDevice(stableId, name, rssi, address, isPhoneFinder)
                if (index >= 0) nearbyDevices[index] = device else nearbyDevices.add(device)
            }
        }

        scanner.onDeviceAddressFound = { deviceId, address ->
            mainHandler.post {
                val index = nearbyDevices.indexOfFirst { it.address == address }
                if (index >= 0) {
                    nearbyDevices[index] = nearbyDevices[index].copy(
                        id = deviceId,
                        isPhoneFinder = true
                    )
                } else {
                    nearbyDevices.add(
                        NearbyBleDevice(deviceId, deviceId, -100, address, true)
                    )
                }
            }
        }

        gattManager.onStatusChanged = { message ->
            mainHandler.post {
                bleStatus = message

                if (message == "GATT SERVER READY") {
                    serverReady = true

                    if (pendingAdvertising) {
                        pendingAdvertising = false
                        startAdvertisingNow()
                    }
                }

                // Always derive UI state from the manager's real client/server
                // peer records. This also handles connection errors and
                // disconnects without maintaining a second stale state machine.
                isConnected = gattManager.hasAnyConnection()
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
            scanner.onNearbyDeviceFound = null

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
        trailing: (@Composable () -> Unit)? = null,
        content: @Composable ColumnScope.() -> Unit
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = cardColor),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (isDark) Color(0xFF26364D) else Color(0xFFE5EAF2)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = textColor
                        )
                        if (subtitle != null) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                subtitle,
                                fontSize = 12.sp,
                                color = secondaryColor,
                                lineHeight = 17.sp
                            )
                        }
                    }
                    trailing?.invoke()
                }
                content()
            }
        }
    }

    @Composable
    fun StateChip(label: String, color: Color) {
        Surface(
            shape = RoundedCornerShape(50),
            color = color.copy(alpha = 0.13f)
        ) {
            Text(
                label,
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                color = color,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }

    val connectedAddresses = gattManager.connectedDeviceAddresses()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionCard(
            title = "Bluetooth",
            subtitle = "Discover nearby phones and manage your connection.",
            trailing = {
                StateChip(
                    when {
                        isConnected -> "CONNECTED"
                        isScanning -> "SCANNING"
                        isAdvertising -> "DISCOVERABLE"
                        else -> "READY"
                    },
                    when {
                        isConnected -> green
                        isScanning || isAdvertising -> blue
                        else -> secondaryColor
                    }
                )
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(15.dp))
                    .background(
                        if (isDark) Color(0xFF1C2A40) else Color(0xFFF1F5FB)
                    )
                    .padding(13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(13.dp),
                    color = blue.copy(alpha = 0.15f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("ᛒ", color = blue, fontSize = 23.sp)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        when {
                            isConnected -> "Phone Finder device connected"
                            isScanning -> "Searching for nearby phones"
                            isAdvertising -> "This phone is discoverable"
                            else -> "Bluetooth is ready"
                        },
                        color = textColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        when {
                            isConnected -> "Bluetooth link is active"
                            bleStatus.contains("failed", true) ||
                                    bleStatus.contains("error", true) ||
                                    bleStatus.contains("permission", true) -> bleStatus
                            isScanning -> "Keep discovery on to find the other phone."
                            else -> "Start discovery to find another phone."
                        },
                        color = secondaryColor,
                        fontSize = 11.sp,
                        maxLines = 2
                    )
                }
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
                    .height(50.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isScanning || isAdvertising) {
                        if (isDark) Color(0xFF26364D) else Color(0xFFE8EEF8)
                    } else blue,
                    contentColor = if (isScanning || isAdvertising) textColor else Color.White
                )
            ) {
                Text(
                    if (isScanning || isAdvertising) "Stop discovery"
                    else "Find nearby phones",
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                "Bluetooth is used to discover and connect. GPS is requested only when you choose to share location.",
                color = secondaryColor,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
        }

        SectionCard(
            title = "Nearby devices",
            subtitle = if (nearbyDevices.isEmpty()) {
                "Compatible Phone Finder devices will appear here."
            } else {
                "${nearbyDevices.size} device(s) detected nearby"
            },
            trailing = {
                if (nearbyDevices.isNotEmpty()) {
                    StateChip("${nearbyDevices.size} FOUND", blue)
                }
            }
        ) {
            if (nearbyDevices.isEmpty() && connectedAddresses.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (isDark) Color(0xFF1C2A40) else Color(0xFFF3F6FB)
                        )
                        .padding(vertical = 22.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("⌕", color = blue, fontSize = 30.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (isScanning) "Looking for nearby phones" else "No nearby phones yet",
                        color = textColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (isScanning) {
                            "Keep both phones nearby with Phone Finder open and Bluetooth enabled."
                        } else {
                            "Start discovery and make sure Phone Finder is open on the other phone."
                        },
                        color = secondaryColor,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                    if (isScanning) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(0.72f),
                            color = blue,
                            trackColor = blue.copy(alpha = 0.14f)
                        )
                    }
                }
            } else if (nearbyDevices.isEmpty()) {
                connectedAddresses.forEach { address ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isDark) Color(0xFF1C2A40) else Color(0xFFF3F6FB)
                            )
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.size(42.dp),
                            shape = RoundedCornerShape(13.dp),
                            color = green.copy(alpha = 0.14f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("▣", color = green, fontSize = 21.sp)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Connected phone",
                                color = textColor,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Text(
                                "…${address.takeLast(5)}",
                                color = secondaryColor,
                                fontSize = 11.sp
                            )
                        }
                        StateChip("CONNECTED", green)
                    }
                }
            } else {
                nearbyDevices.forEachIndexed { index, device ->
                    val deviceConnected = gattManager.isDeviceConnected(device.address)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isDark) Color(0xFF1C2A40) else Color(0xFFF3F6FB)
                            )
                            .padding(13.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                modifier = Modifier.size(42.dp),
                                shape = RoundedCornerShape(13.dp),
                                color = blue.copy(alpha = 0.14f)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("▣", color = blue, fontSize = 21.sp)
                                }
                            }
                            Spacer(Modifier.width(11.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    device.name.ifBlank { device.id },
                                    color = textColor,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    "${if (device.isPhoneFinder) "Phone Finder · " else ""}Signal ${device.rssi} dBm · ${device.address}",
                                    color = secondaryColor,
                                    fontSize = 11.sp
                                )
                            }
                            StateChip(
                                if (deviceConnected) "CONNECTED" else "AVAILABLE",
                                if (deviceConnected) green else blue
                            )
                        }
                        if (device.isPhoneFinder) Button(
                            onClick = { connectToPhone(device.address) },
                            enabled = device.address.isNotBlank() &&
                                    (!isConnected || deviceConnected),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                            shape = RoundedCornerShape(13.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (deviceConnected) {
                                    green.copy(alpha = 0.16f)
                                } else blue,
                                contentColor = if (deviceConnected) green else Color.White,
                                disabledContainerColor = if (isDark) {
                                    Color(0xFF26364D)
                                } else Color(0xFFE4EAF3),
                                disabledContentColor = secondaryColor
                            )
                        ) {
                            Text(
                                if (deviceConnected) "Connected"
                                else if (isConnected) "Another device is connected"
                                else "Connect to device",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                        }
                    }
                    if (index != nearbyDevices.lastIndex) {
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }

        SectionCard(
            title = "Location sharing",
            subtitle = "Choose when to share this phone's GPS location.",
            trailing = {
                StateChip(
                    if (isSharingLocation) "LIVE" else "OFF",
                    if (isSharingLocation) green else secondaryColor
                )
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(15.dp))
                    .background(
                        if (isDark) Color(0xFF1C2A40) else Color(0xFFF3F6FB)
                    )
                    .padding(13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(13.dp),
                    color = green.copy(alpha = 0.14f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("⌖", color = green, fontSize = 24.sp)
                    }
                }
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isSharingLocation) "Location sharing is on" else "Location sharing is off",
                        color = textColor,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        if (isSharingLocation) "My location: $sentLocation"
                        else "Start sharing to send GPS updates to the connected phone.",
                        color = secondaryColor,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                }
            }
            Button(
                onClick = {
                    if (isSharingLocation) stopLocationSharing()
                    else requestLocationSharing()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isSharingLocation) red else green
                )
            ) {
                Text(
                    if (isSharingLocation) "Stop sharing location"
                    else "Share my location",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (isConnected || receivedLocation != "No location received yet") {
            SectionCard(
                title = "Connection status",
                subtitle = if (isConnected) "Your BLE link is active." else "Waiting for a phone connection."
            ) {
                Text(
                    receivedLocation,
                    color = secondaryColor,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }
        }
    }
}
