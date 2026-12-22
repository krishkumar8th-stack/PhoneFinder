package com.krish.phonefinder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.krish.phonefinder.auth.AuthRepository
import com.krish.phonefinder.data.LocationDatabase
import com.krish.phonefinder.data.RelayPendingSighting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.min
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class CommunityRelayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var scanner: BleScanner
    private lateinit var auth: AuthRepository
    private lateinit var gatt: BleGattManager
    private lateinit var peerAdvertiser: BleAdvertiser
    @Volatile private var connectingPeer: String? = null
    @Volatile private var lastPeerBatchAt = 0L
    private val transferIds = AtomicInteger(1)
    private val locationClient by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val lastUpload = ConcurrentHashMap<String, Long>()
    private val relayQueue by lazy { LocationDatabase.getDatabase(this).relayPendingSightingDao() }
    private val uploadMutex = Mutex()
    @Volatile private var retryLoopStarted = false

    private var bluetoothReceiverRegistered = false
    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_OFF -> {
                    scanner.stopScanning()
                    peerAdvertiser.stopAdvertising()
                    gatt.cleanup()
                }
                BluetoothAdapter.STATE_ON -> {
                    startRelayTransport()
                    startRelayScanning()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        auth = AuthRepository(this)
        scanner = BleScanner(this)
        gatt = BleGattManager(this)
        peerAdvertiser = BleAdvertiser(this)
        createChannel()
        ContextCompat.registerReceiver(
            this,
            bluetoothStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        bluetoothReceiverRegistered = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRelay()
            return START_NOT_STICKY
        }
        if (!getSharedPreferences("phone_finder_relay_tokens", MODE_PRIVATE).getBoolean("relay_opt_in_local", false)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!hasRequiredPermissions()) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val serviceTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                } else ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                startForeground(NOTIFICATION_ID, notification, serviceTypes)
            } else startForeground(NOTIFICATION_ID, notification)
            startRelayTransport()
            startRelayScanning()
            startPendingUploadLoop()
        } catch (error: Exception) {
            Log.e(TAG, "Unable to start relay service", error)
            stopRelay()
        }
        return START_STICKY
    }

    private fun startRelayTransport() {
        if (!hasRequiredPermissions()) return
        scope.launch {
            runCatching { auth.getRelayBeacons() }.onSuccess { response ->
                getSharedPreferences("phone_finder_relay_tokens", MODE_PRIVATE)
                    .edit().putString("active_beacons", response.optJSONArray("beacons")?.toString() ?: "[]").apply()
            }
        }
        gatt.onStatusChanged = { status ->
            if (status.contains("FAILED") || status.contains("ERROR") || status.contains("DISCONNECTED") || status.contains("TIMED OUT")) {
                connectingPeer = null
            }
            if (status == "GATT READY: DATA EXCHANGE AVAILABLE" || status == "GATT SERVER PEER SUBSCRIBED") {
                connectingPeer = null
                scope.launch { sendRecentSightingsToPeer() }
            }
        }
        gatt.onRelayFrameReceived = { frame -> scope.launch { receiveRelayFrame(frame) } }
        if (!gatt.startServer()) Log.w(TAG, "Offline relay GATT server could not start")
        if (!peerAdvertiser.isCurrentlyAdvertising() && !peerAdvertiser.startAdvertising()) {
            Log.w(TAG, "Offline relay peer advertisement could not start")
        }
    }

    private fun startRelayScanning() {
        if (!hasRequiredPermissions()) {
            Log.w(TAG, "Relay permissions are no longer available")
            stopRelay()
            return
        }
        scanner.onRelayBeaconFound = { token, rssi -> handleBeacon(token, rssi) }
        scanner.onRelayPeerFound = { address, _ -> connectRelayPeer(address) }
        if (!scanner.isCurrentlyScanning()) {
            scanner.startScanning(
                onDeviceFound = { _, _ -> },
                onError = { message -> Log.w(TAG, "Relay scan: $message") },
                relayOnly = true
            )
        }
    }

    private fun connectRelayPeer(address: String) {
        if (address.isBlank()) return
        val ownAddress = runCatching {
            (getSystemService(BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter?.address
        }.getOrNull()
        if (ownAddress != null && ownAddress.equals(address, ignoreCase = true)) return
        if (gatt.isDeviceConnected(address) || connectingPeer == address) return
        // One client link at a time; the GATT server can still accept incoming peers.
        if (gatt.isConnected()) return
        connectingPeer = address
        if (!gatt.connectToDevice(address)) connectingPeer = null
    }

    private suspend fun sendRecentSightingsToPeer() {
        if (!gatt.hasAnyConnection()) return
        val now = System.currentTimeMillis()
        if (now - lastPeerBatchAt < PEER_BATCH_COOLDOWN_MS) return
        lastPeerBatchAt = now
        val sightings = runCatching { relayQueue.getRecentForPeer() }.getOrElse {
            Log.w(TAG, "Could not load offline relay queue for peer transfer")
            return
        }
        // Keep a small batch per encounter so we do not flood the legacy ATT write queue.
        for (sighting in sightings.take(3)) {
            val packet = try {
                OfflineRelayPacketCodec.encode(
                    OfflineRelayPacket(
                        beaconToken = sighting.beaconToken,
                        latitude = sighting.latitude,
                        longitude = sighting.longitude,
                        accuracyMeters = (sighting.accuracyMeters ?: 0f).coerceIn(0f, 10_000f),
                        rssi = sighting.rssi.coerceIn(-127, 0),
                        seenAt = sighting.seenAt,
                        hopCount = (sighting.hopCount + 1).coerceAtMost(OfflineRelayPacketCodec.MAX_HOPS)
                    )
                )
            } catch (error: Exception) {
                Log.w(TAG, "Skipping invalid queued relay packet")
                continue
            }
            val transferId = transferIds.getAndIncrement() and 0xffff
            val frames = OfflineRelayTransfer.fragment(packet, transferId)
            for (frame in frames) {
                if (!gatt.sendRelayFrame(frame)) {
                    Log.w(TAG, "Offline relay frame could not be queued")
                    return
                }
                delay(80)
            }
        }
    }

    private suspend fun receiveRelayFrame(frame: ByteArray) {
        val bytes = OfflineRelayTransfer.accept(frame) ?: return
        val packet = OfflineRelayPacketCodec.decode(bytes) ?: return
        val duplicate = relayQueue.hasObservation(
            packet.beaconToken, packet.seenAt, packet.latitude, packet.longitude
        )
        if (duplicate) {
            relayQueue.updateHopCount(
                packet.beaconToken, packet.seenAt, packet.latitude, packet.longitude, packet.hopCount
            )
            return
        }
        val inserted = relayQueue.insert(
            RelayPendingSighting(
                beaconToken = packet.beaconToken,
                latitude = packet.latitude,
                longitude = packet.longitude,
                accuracyMeters = packet.accuracyMeters,
                rssi = packet.rssi,
                seenAt = packet.seenAt,
                hopCount = packet.hopCount
            )
        )
        if (inserted != -1L) {
            relayQueue.keepNewestHundred()
            Log.i(TAG, "Offline relay sighting received and stored")
            // Cloud upload remains best-effort; BLE storage/forwarding did not need internet.
            uploadPendingSightings()
            sendRecentSightingsToPeer()
        }
    }

    private fun handleBeacon(token: String, rssi: Int) {
        if (!hasLocationPermission()) return

        val now = System.currentTimeMillis()
        val accepted = AtomicBoolean(false)
        lastUpload.compute(token) { _, previous ->
            if (previous == null || now - previous >= 60_000L) {
                accepted.set(true)
                now
            } else {
                previous
            }
        }
        if (!accepted.get()) return

        val cancellation = CancellationTokenSource()
        try {
            locationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellation.token)
                .addOnSuccessListener { location ->
                    if (location == null) {
                        lastUpload.remove(token, now)
                        cancellation.cancel()
                        return@addOnSuccessListener
                    }
                    scope.launch {
                        try {
                            relayQueue.insert(
                                RelayPendingSighting(
                                    beaconToken = token,
                                    latitude = location.latitude,
                                    longitude = location.longitude,
                                    accuracyMeters = location.accuracy,
                                    rssi = rssi,
                                    seenAt = location.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                                )
                            )
                            relayQueue.keepNewestHundred()
                            lastUpload[token] = System.currentTimeMillis()
                            uploadPendingSightings()
                            sendRecentSightingsToPeer()
                        } catch (error: Exception) {
                            lastUpload.remove(token, now)
                            Log.w(TAG, "Could not save relay sighting for upload")
                        } finally {
                            cancellation.cancel()
                        }
                    }
                }
                .addOnFailureListener { error ->
                    lastUpload.remove(token, now)
                    cancellation.cancel()
                    Log.w(TAG, "Relay location lookup failed: ${error.message}")
                }
        } catch (error: SecurityException) {
            lastUpload.remove(token, now)
            cancellation.cancel()
            Log.w(TAG, "Location permission unavailable for relay")
        } catch (error: Exception) {
            lastUpload.remove(token, now)
            cancellation.cancel()
            Log.w(TAG, "Relay location lookup failed: ${error.message}")
        }
    }

    private fun startPendingUploadLoop() {
        if (retryLoopStarted) return
        retryLoopStarted = true
        scope.launch {
            while (isActive) {
                uploadPendingSightings()
                delay(RETRY_INTERVAL_MS)
            }
        }
    }

    private suspend fun uploadPendingSightings() = uploadMutex.withLock {
        val now = System.currentTimeMillis()
        // The API rejects sightings older than 24 hours; expire them locally first.
        relayQueue.deleteExpired(now - MAX_QUEUE_AGE_MS)
        val due = relayQueue.getDue(now)
        for (sighting in due) {
            try {
                auth.uploadRelaySighting(
                    sighting.beaconToken,
                    sighting.latitude,
                    sighting.longitude,
                    sighting.accuracyMeters,
                    sighting.rssi,
                    sighting.seenAt
                )
                relayQueue.delete(sighting.id)
            } catch (error: Exception) {
                val attempts = sighting.attemptCount + 1
                val multiplier = 1L shl attempts.coerceAtMost(5)
                val backoff = min(BASE_RETRY_MS * multiplier, MAX_RETRY_MS)
                relayQueue.scheduleRetry(
                    sighting.id,
                    attempts,
                    System.currentTimeMillis() + backoff
                )
                // Continue: one invalid/expired report must not block other queued sightings.
                Log.w(TAG, "Relay upload deferred; will retry")
            }
        }
    }

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun hasRequiredPermissions(): Boolean {
        val scan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        else ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val connect = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val advertise = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
        return scan && connect && advertise && hasLocationPermission()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Community Relay", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(): Notification {
        val stop = PendingIntent.getService(this, 221,
            Intent(this, CommunityRelayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Phone Finder Community Relay")
            .setContentText("Opted-in BLE discovery is active")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .build()
    }

    private fun stopRelay() {
        scanner.stopScanning()
        peerAdvertiser.stopAdvertising()
        gatt.onStatusChanged = null
        gatt.onRelayFrameReceived = null
        gatt.cleanup()
        scope.launch {
            runCatching { relayQueue.deleteAll() }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (bluetoothReceiverRegistered) {
            runCatching { unregisterReceiver(bluetoothStateReceiver) }
            bluetoothReceiverRegistered = false
        }
        scanner.onRelayBeaconFound = null
        scanner.onRelayPeerFound = null
        scanner.onStatusChanged = null
        runCatching { peerAdvertiser.stopAdvertising() }
        runCatching { gatt.cleanup() }
        gatt.onStatusChanged = null
        gatt.onRelayFrameReceived = null
        runCatching { scanner.stopScanning() }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.krish.phonefinder.RELAY_START"
        const val ACTION_STOP = "com.krish.phonefinder.RELAY_STOP"
        private const val CHANNEL_ID = "phone_finder_community_relay"
        private const val NOTIFICATION_ID = 221
        private const val RETRY_INTERVAL_MS = 30_000L
        private const val BASE_RETRY_MS = 30_000L
        private const val MAX_RETRY_MS = 15 * 60_000L
        private const val MAX_QUEUE_AGE_MS = 23 * 60 * 60_000L
        private const val PEER_BATCH_COOLDOWN_MS = 15_000L
        private const val TAG = "PhoneFinderRelay"
    }
}