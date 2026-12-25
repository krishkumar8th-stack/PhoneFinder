package com.krish.phonefinder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.krish.phonefinder.auth.AuthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

class CommunityRelayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var scanner: BleScanner
    private lateinit var auth: AuthRepository
    private lateinit var sightingQueue: RelaySightingQueue
    private val locationClient by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val lastQueuedAt = ConcurrentHashMap<String, Long>()
    private val uploadMutex = Mutex()
    private var queueWorker: Job? = null

    override fun onCreate() {
        super.onCreate()
        auth = AuthRepository(this)
        scanner = BleScanner(this)
        sightingQueue = RelaySightingQueue(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRelay()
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

            Log.i(TAG, "Community Relay service started; preparing BLE scan")
            startQueueWorker()
            scanner.onRelayBeaconFound = { token, rssi ->
                Log.i(TAG, "Relay beacon callback received | RSSI=$rssi")
                handleBeacon(token, rssi)
            }
            if (!scanner.isCurrentlyScanning()) {
                scanner.startScanning(
                    onDeviceFound = { _, _ -> },
                    onError = { message -> Log.e(TAG, "Relay scan failed: $message") },
                    relayOnly = true
                )
            }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to start relay service", error)
            stopRelay()
        }
        return START_STICKY
    }

    private fun handleBeacon(token: String, rssi: Int) {
        val detectedAt = System.currentTimeMillis()
        val previous = lastQueuedAt[token] ?: 0L
        if (detectedAt - previous < SIGHTING_COOLDOWN_MS) return
        if (!hasLocationPermission()) {
            Log.w(TAG, "Beacon detected but location permission is missing")
            return
        }

        // Rate-limit while the location request is in flight as well.
        lastQueuedAt[token] = detectedAt
        try {
            locationClient.getCurrentLocation(
                Priority.PRIORITY_HIGH_ACCURACY,
                CancellationTokenSource().token
            ).addOnSuccessListener { location ->
                if (location == null) {
                    Log.w(TAG, "No current location available for relay sighting")
                    return@addOnSuccessListener
                }
                scope.launch {
                    try {
                        // Save locally first. A missing network must never discard a sighting.
                        Log.i(TAG, "Saving offline relay sighting | RSSI=$rssi")
                        sightingQueue.enqueue(
                            beaconToken = token,
                            latitude = location.latitude,
                            longitude = location.longitude,
                            accuracyMeters = location.accuracy,
                            rssi = rssi,
                            seenAt = Instant.ofEpochMilli(detectedAt).toString()
                        )
                        flushPendingSightings()
                    } catch (error: Exception) {
                        Log.e(TAG, "Could not queue relay sighting", error)
                    }
                }
            }.addOnFailureListener { error ->
                Log.w(TAG, "Could not obtain location for relay sighting", error)
            }
        } catch (error: SecurityException) {
            Log.w(TAG, "Location permission unavailable for relay", error)
        }
    }

    private fun startQueueWorker() {
        if (queueWorker?.isActive == true) return
        queueWorker = scope.launch {
            while (isActive) {
                flushPendingSightings()
                delay(QUEUE_RETRY_INTERVAL_MS)
            }
        }
    }

    private suspend fun flushPendingSightings() {
        if (!uploadMutex.tryLock()) return
        try {
            while (hasValidatedInternet()) {
                val pending = sightingQueue.peekOldest() ?: break
                try {
                    auth.uploadRelaySighting(
                        beaconToken = pending.beaconToken,
                        latitude = pending.latitude,
                        longitude = pending.longitude,
                        accuracyMeters = pending.accuracyMeters,
                        rssi = pending.rssi,
                        seenAt = pending.seenAt
                    )
                    sightingQueue.remove(pending.id)
                    Log.d(TAG, "Queued relay sighting uploaded")
                } catch (error: Exception) {
                    // Keep the item and retry on the next network check.
                    Log.w(TAG, "Relay upload deferred; sighting remains queued: ${error.message}")
                    break
                }
            }
        } finally {
            uploadMutex.unlock()
        }
    }

    private fun hasValidatedInternet(): Boolean {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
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
        return scan && connect && hasLocationPermission()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Community Relay", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(): Notification {
        val stop = PendingIntent.getService(
            this,
            221,
            Intent(this, CommunityRelayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Phone Finder Community Relay")
            .setContentText("Opted-in BLE discovery is active")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .build()
    }

    private fun stopRelay() {
        runCatching { scanner.stopScanning() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { scanner.stopScanning() }
        queueWorker?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.krish.phonefinder.RELAY_START"
        const val ACTION_STOP = "com.krish.phonefinder.RELAY_STOP"
        private const val CHANNEL_ID = "phone_finder_community_relay"
        private const val NOTIFICATION_ID = 221
        private const val SIGHTING_COOLDOWN_MS = 60_000L
        private const val QUEUE_RETRY_INTERVAL_MS = 30_000L
        private const val TAG = "PhoneFinderRelay"
    }
}
