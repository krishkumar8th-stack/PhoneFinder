package com.krish.phonefinder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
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
import com.krish.phonefinder.auth.HttpStatusException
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

    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED &&
                intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) == BluetoothAdapter.STATE_OFF) {
                Log.w(TAG, "Bluetooth turned off; stopping Community Relay")
                scope.launch {
                    runCatching { auth.setRelayOptIn(false) }
                    stopRelay()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        auth = AuthRepository(this)
        scanner = BleScanner(this)
        sightingQueue = RelaySightingQueue(this)
        createChannel()
        registerReceiver(bluetoothStateReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRelay()
            return START_NOT_STICKY
        }
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            Log.w(TAG, "Bluetooth is OFF; Community Relay will not start")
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

        // Save the real BLE detection immediately, even while GPS is warming up.
        lastQueuedAt[token] = detectedAt
        saveDetection(token, rssi, detectedAt, "GPS location pending")
        showDetectionNotification(rssi)

        if (!hasLocationPermission()) {
            updateDetection(token, detectedAt, "Location permission missing")
            Log.w(TAG, "Beacon detected but location permission is missing")
            return
        }
        try {
            locationClient.getCurrentLocation(
                Priority.PRIORITY_HIGH_ACCURACY,
                CancellationTokenSource().token
            ).addOnSuccessListener { location ->
                if (location == null) {
                    updateDetection(token, detectedAt, "Beacon detected — waiting for GPS")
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
                        updateDetection(
                            token,
                            detectedAt,
                            "Saved on this phone — waiting for internet",
                            location.latitude,
                            location.longitude,
                            location.accuracy
                        )
                        flushPendingSightings()
                    } catch (error: Exception) {
                        Log.e(TAG, "Could not queue relay sighting", error)
                    }
                }
            }.addOnFailureListener { error ->
                updateDetection(token, detectedAt, "Could not get GPS location")
                Log.w(TAG, "Could not obtain location for relay sighting", error)
            }
        } catch (error: SecurityException) {
            Log.w(TAG, "Location permission unavailable for relay", error)
        }
    }

    private fun saveDetection(token: String, rssi: Int, detectedAt: Long, status: String) {
        val prefs = getSharedPreferences(DETECTION_PREFS, MODE_PRIVATE)
        val items = runCatching {
            org.json.JSONArray(prefs.getString(DETECTION_KEY, "[]") ?: "[]")
        }.getOrElse { org.json.JSONArray() }
        val maskedToken = token.take(4) + "…" + token.takeLast(4)
        val record = org.json.JSONObject()
            .put("deviceKey", token)
            .put("token", maskedToken)
            .put("rssi", rssi)
            .put("detectedAt", detectedAt)
            .put("status", status)
        val updated = org.json.JSONArray().put(record)
        for (i in 0 until minOf(items.length(), MAX_DETECTIONS - 1)) {
            items.optJSONObject(i)?.let(updated::put)
        }
        prefs.edit().putString(DETECTION_KEY, updated.toString()).apply()
    }

    private fun updateDetection(
        token: String,
        detectedAt: Long,
        status: String,
        latitude: Double? = null,
        longitude: Double? = null,
        accuracyMeters: Float? = null
    ) {
        val prefs = getSharedPreferences(DETECTION_PREFS, MODE_PRIVATE)
        val items = runCatching {
            org.json.JSONArray(prefs.getString(DETECTION_KEY, "[]") ?: "[]")
        }.getOrElse { org.json.JSONArray() }
        val maskedToken = token.take(4) + "…" + token.takeLast(4)
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            if (item.optString("deviceKey", item.optString("token")) == token && item.optLong("detectedAt") == detectedAt) {
                item.put("status", status)
                if (latitude != null && longitude != null) {
                    item.put("latitude", latitude)
                    item.put("longitude", longitude)
                    if (accuracyMeters != null) item.put("accuracyMeters", accuracyMeters.toDouble())
                }
                break
            }
        }
        prefs.edit().putString(DETECTION_KEY, items.toString()).apply()
    }

    private fun showDetectionNotification(rssi: Int) {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(this, 222, it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val notification = NotificationCompat.Builder(this, DETECTION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Lost phone signal detected")
            .setContentText("Phone Finder beacon found • Signal $rssi dBm")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java).notify(DETECTION_NOTIFICATION_ID, notification)
        }.onFailure { Log.w(TAG, "Could not show detection notification", it) }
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
                    runCatching {
                        updateDetection(
                            pending.beaconToken,
                            Instant.parse(pending.seenAt).toEpochMilli(),
                            "Uploaded to server successfully"
                        )
                    }.onFailure { error ->
                        Log.w(TAG, "Could not update relay detection status", error)
                    }
                    Log.d(TAG, "Queued relay sighting uploaded")
                } catch (error: HttpStatusException) {
                    when (error.statusCode) {
                        400, 404, 409, 410, 422 -> {
                            // A stale/invalid beacon or expired timestamp can poison the
                            // head of the queue. Drop only this permanently rejected item
                            // so later valid sightings from this phone can still upload.
                            sightingQueue.remove(pending.id)
                            updateDetection(
                                pending.beaconToken,
                                Instant.parse(pending.seenAt).toEpochMilli(),
                                "Upload skipped by server: ${error.message}"
                            )
                            Log.w(TAG, "Discarded permanently rejected relay sighting (HTTP ${error.statusCode}): ${error.message}")
                            continue
                        }
                        401, 403 -> {
                            // Authentication or relay opt-in needs user action; preserve the queue.
                            updateDetection(
                                pending.beaconToken,
                                Instant.parse(pending.seenAt).toEpochMilli(),
                                "Upload paused: ${error.message}"
                            )
                            Log.w(TAG, "Relay upload needs account/opt-in action: ${error.message}")
                            break
                        }
                        else -> {
                            updateDetection(
                                pending.beaconToken,
                                Instant.parse(pending.seenAt).toEpochMilli(),
                                "Upload retry pending: ${error.message}"
                            )
                            Log.w(TAG, "Relay upload deferred (HTTP ${error.statusCode}); sighting remains queued: ${error.message}")
                            break
                        }
                    }
                } catch (error: Exception) {
                    // Network and unexpected failures stay queued for the next retry.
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
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Community Relay", NotificationManager.IMPORTANCE_LOW)
            )
            manager.createNotificationChannel(
                NotificationChannel(DETECTION_CHANNEL_ID, "Lost phone detections", NotificationManager.IMPORTANCE_HIGH)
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
        runCatching { unregisterReceiver(bluetoothStateReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.krish.phonefinder.RELAY_START"
        const val ACTION_STOP = "com.krish.phonefinder.RELAY_STOP"
        private const val CHANNEL_ID = "phone_finder_community_relay"
        private const val DETECTION_CHANNEL_ID = "phone_finder_relay_detections"
        private const val DETECTION_PREFS = "phone_finder_relay_detection_history"
        private const val DETECTION_KEY = "detections"
        private const val MAX_DETECTIONS = 30
        private const val DETECTION_NOTIFICATION_ID = 222
        private const val NOTIFICATION_ID = 221
        private const val SIGHTING_COOLDOWN_MS = 60_000L
        private const val QUEUE_RETRY_INTERVAL_MS = 30_000L
        private const val TAG = "PhoneFinderRelay"
    }
}
