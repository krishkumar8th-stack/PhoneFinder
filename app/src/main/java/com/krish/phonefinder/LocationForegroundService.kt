package com.krish.phonefinder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.location.LocationManager
import android.os.BatteryManager
import android.os.SystemClock
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.media.Ringtone
import android.media.RingtoneManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.krish.phonefinder.data.LocationDatabase
import com.krish.phonefinder.data.LocationEntity
import com.krish.phonefinder.auth.AuthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

class LocationForegroundService : Service() {

    private val serviceScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val fusedLocationClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    @Volatile
    private var isTracking = false
    private var isForegroundStarted = false
    private var isLocationRequestPending = false
    private var isCommandPolling = false
    private var alarmRingtone: Ringtone? = null
    private var alarmStopAt = 0L

    private val bleAdvertiser by lazy { BleAdvertiser(this) }
    private var bluetoothReceiverRegistered = false
    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_OFF -> runCatching { bleAdvertiser.stopAdvertising() }
                BluetoothAdapter.STATE_ON -> {
                    if (isTracking) {
                        val token = trackingPreferences().getString(KEY_BEACON_TOKEN, null)
                        if (!token.isNullOrBlank()) runCatching { bleAdvertiser.startAdvertising(token) }
                    }
                }
            }
        }
    }

    private val locationCallback = object : LocationCallback() {

        override fun onLocationResult(result: LocationResult) {
            for (location in result.locations) {
                val capturedAt = location.time
                if (capturedAt <= 0L ||
                    !location.latitude.isFinite() ||
                    !location.longitude.isFinite() ||
                    location.latitude !in -90.0..90.0 ||
                    location.longitude !in -180.0..180.0
                ) {
                    Log.w(TAG, "Discarding invalid location sample")
                    continue
                }

                val wallNow = System.currentTimeMillis()
                val elapsedAgeNanos = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
                val timestampWithinServerWindow =
                    capturedAt <= wallNow + 5 * 60_000L &&
                    capturedAt >= wallNow - 30L * 24 * 60 * 60 * 1000
                val freshForCloud =
                    elapsedAgeNanos in 0..MAX_CLOUD_LOCATION_AGE_NANOS &&
                    timestampWithinServerWindow

                serviceScope.launch {
                    try {
                        val database = LocationDatabase.getDatabase(applicationContext)
                        database.locationDao().insertLocation(
                            LocationEntity(
                                latitude = location.latitude,
                                longitude = location.longitude,
                                timestamp = capturedAt
                            )
                        )

                        // Keep the capture timestamp; never relabel an old cached fix as current.
                        val deviceId = trackingPreferences().getString(KEY_REGISTERED_DEVICE_ID, null)
                        val now = System.currentTimeMillis()
                        val lastUpload = trackingPreferences().getLong(KEY_LAST_CLOUD_LOCATION_UPLOAD, 0L)
                        if (deviceId != null && freshForCloud &&
                            now - lastUpload >= CLOUD_LOCATION_UPLOAD_INTERVAL_MS
                        ) {
                            runCatching {
                                AuthRepository(applicationContext).uploadLocation(
                                    deviceId,
                                    location.latitude,
                                    location.longitude,
                                    "lost_mode",
                                    capturedAt
                                )
                            }.onSuccess {
                                trackingPreferences().edit().putLong(KEY_LAST_CLOUD_LOCATION_UPLOAD, now).apply()
                            }.onFailure { error ->
                                Log.w(TAG, "Cloud location upload deferred: ${error.message}")
                            }
                        }
                        Log.d(TAG, "Location sample saved locally")
                    } catch (e: Exception) {
                        Log.e(TAG, "Database save failed", e)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        ContextCompat.registerReceiver(
            this,
            bluetoothStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        bluetoothReceiverRegistered = true
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        when (intent?.action) {

            ACTION_START -> startTracking()

            ACTION_STOP -> {
                stopTracking()
                return START_NOT_STICKY
            }

            null -> {
                // Android may recreate a sticky foreground service after process reclaim.
                if (trackingPreferences().getBoolean(KEY_RECOVERY_ARMED, false)) {
                    startTracking()
                } else {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }

            else -> {
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }

        return START_STICKY
    }

    /**
     * Recovery Ready is an explicitly enabled foreground service.
     * It waits for an authenticated Lost Mode flag from the owner's account.
     * GPS collection and BLE advertising begin only after that flag is active.
     */
    private fun startTracking() {
        if (trackingPreferences().getBoolean(KEY_RECOVERY_ARMED, false) && isForegroundStarted) {
            Log.d(TAG, "Recovery Ready is already armed")
            return
        }

        val finePermission = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarsePermission = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!finePermission && !coarsePermission) {
            trackingPreferences().edit().putBoolean(KEY_RECOVERY_ARMED, false).putBoolean(KEY_TRACKING_ACTIVE, false).apply()
            Log.e(TAG, "Location permission not granted")
            stopSelf()
            return
        }

        try {
            val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
                ) {
                    type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                }
                type
            } else 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, createNotification(false), foregroundType)
            } else {
                startForeground(NOTIFICATION_ID, createNotification(false))
            }
            isForegroundStarted = true
            trackingPreferences().edit()
                .putBoolean(KEY_RECOVERY_ARMED, true)
                .putBoolean(KEY_TRACKING_ACTIVE, true)
                .apply()
            startRemoteAlarmPolling()
            updateRecoveryNotification(false)
            Log.d(TAG, "Recovery Ready armed; waiting for remote Lost Mode")
        } catch (error: Exception) {
            trackingPreferences().edit().putBoolean(KEY_RECOVERY_ARMED, false).putBoolean(KEY_TRACKING_ACTIVE, false).apply()
            Log.e(TAG, "Unable to arm Recovery Ready", error)
            stopSelf()
        }
    }

    private fun startLocationUpdates() {
        if (isTracking || isLocationRequestPending) return
        isLocationRequestPending = true
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 15000L)
                .setMinUpdateIntervalMillis(5000L)
                .setWaitForAccurateLocation(true)
                .build()
            fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
                .addOnSuccessListener {
                    isLocationRequestPending = false
                    isTracking = true
                    val token = trackingPreferences().getString(KEY_BEACON_TOKEN, null)
                    if (!token.isNullOrBlank()) runCatching { bleAdvertiser.startAdvertising(token) }
                    updateRecoveryNotification(true)
                    Log.d(TAG, "Remote Lost Mode location updates started")
                }
                .addOnFailureListener { error ->
                    isLocationRequestPending = false
                    Log.e(TAG, "Unable to start remote location updates", error)
                }
        } catch (error: Exception) {
            isLocationRequestPending = false
            Log.e(TAG, "Remote location startup failed", error)
        }
    }

    private fun stopLocationUpdates() {
        fusedLocationClient.removeLocationUpdates(locationCallback)
        runCatching { bleAdvertiser.stopAdvertising() }
        isTracking = false
        isLocationRequestPending = false
        updateRecoveryNotification(false)
    }

    private fun updateRecoveryNotification(lostModeActive: Boolean) {
        if (!isForegroundStarted) return
        val notification = createNotification(lostModeActive)
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    /**
     * The owner app queues an authenticated one-shot alarm. The lost device
     * polls only during its visible Lost Mode foreground-service session.
     */
    /**
     * The pre-armed lost phone polls its owner-scoped cloud state.
     * A remote Lost Mode request starts GPS/BLE; deactivation stops both.
     */
    private fun startRemoteAlarmPolling() {
        if (isCommandPolling) return
        val deviceId = trackingPreferences().getString(KEY_REGISTERED_DEVICE_ID, null) ?: return
        isCommandPolling = true
        serviceScope.launch {
            while (trackingPreferences().getBoolean(KEY_RECOVERY_ARMED, false)) {
                try {
                    val repository = AuthRepository(applicationContext)
                    val mode = repository.getLostMode(deviceId).optBoolean("isActive", false)
                    if (mode && !isTracking) startLocationUpdates()
                    if (!mode && isTracking) stopLocationUpdates()

                    if (mode) {
                        val response = repository.pollRemoteAlarm(deviceId)
                        if (response.optJSONObject("command") != null) playRemoteAlarm()
                    }

                    val now = System.currentTimeMillis()
                    val lastStatus = trackingPreferences().getLong(KEY_LAST_STATUS_REPORT, 0L)
                    if (now - lastStatus >= DEVICE_STATUS_INTERVAL_MS) {
                        repository.reportDeviceStatus(
                            deviceId = deviceId,
                            bluetoothEnabled = readBluetoothEnabled(),
                            locationEnabled = readLocationEnabled(),
                            internetConnected = readInternetConnected(),
                            batteryLevel = readBatteryLevel(),
                            recoveryReady = trackingPreferences().getBoolean(KEY_RECOVERY_ARMED, false),
                            lostModeActive = isTracking
                        )
                        trackingPreferences().edit().putLong(KEY_LAST_STATUS_REPORT, now).apply()
                    }
                } catch (error: Exception) {
                    Log.w(TAG, "Remote recovery command/status sync unavailable: ${error.message}")
                }
                delay(30_000L)
            }
            isCommandPolling = false
        }
    }

    private fun readBluetoothEnabled(): Boolean? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            ) return null
            BluetoothAdapter.getDefaultAdapter()?.isEnabled
        }.getOrNull()
    }

    private fun readLocationEnabled(): Boolean? {
        return runCatching {
            val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) manager.isLocationEnabled
            else manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrNull()
    }

    private fun readInternetConnected(): Boolean? {
        return runCatching {
            val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrNull()
    }

    private fun readBatteryLevel(): Int? {
        return runCatching {
            val manager = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
        }.getOrNull()
    }

    private fun playRemoteAlarm() {
        try {
            stopRemoteAlarm()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (uri != null) {
                alarmRingtone = RingtoneManager.getRingtone(applicationContext, uri)
                alarmRingtone?.play()
                alarmStopAt = System.currentTimeMillis() + 30_000L
                serviceScope.launch {
                    delay(30_000L)
                    if (System.currentTimeMillis() >= alarmStopAt) stopRemoteAlarm()
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "Unable to play remote alarm: ${error.message}")
        }
    }

    private fun stopRemoteAlarm() {
        runCatching { alarmRingtone?.stop() }
        alarmRingtone = null
        alarmStopAt = 0L
    }

    private fun createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Phone Finder Tracking",
                NotificationManager.IMPORTANCE_LOW
            )

            channel.description =
                "Visible notification for location tracking"

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(lostModeActive: Boolean): Notification {

        val stopIntent = Intent(
            this,
            LocationForegroundService::class.java
        ).apply {
            action = ACTION_STOP
        }

        val stopPendingIntent = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(if (lostModeActive) "Phone Finder · Lost Mode" else "Phone Finder · Recovery Ready")
            .setContentText(if (lostModeActive) "Secure location recovery is active" else "Waiting for owner-authorised Lost Mode")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Stop Tracking",
                stopPendingIntent
            )
            .build()
    }

    private fun stopTracking() {

        trackingPreferences().edit().putBoolean(KEY_TRACKING_ACTIVE, false).putBoolean(KEY_RECOVERY_ARMED, false).remove(KEY_BEACON_TOKEN).apply()
        stopLocationUpdates()
        isForegroundStarted = false
        stopRemoteAlarm()

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()

        Log.d(TAG, "Location tracking stopped")
    }

    override fun onDestroy() {
        if (bluetoothReceiverRegistered) {
            runCatching { unregisterReceiver(bluetoothStateReceiver) }
            bluetoothReceiverRegistered = false
        }
        fusedLocationClient.removeLocationUpdates(locationCallback)
        runCatching { bleAdvertiser.stopAdvertising() }

        isTracking = false
        isForegroundStarted = false
        stopRemoteAlarm()

        serviceScope.cancel()

        Log.d(TAG, "Location service destroyed")

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private fun trackingPreferences() =
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)

    companion object {

        private const val PREFS_NAME = "phone_finder_tracking"
        private const val KEY_TRACKING_ACTIVE = "lost_mode_active"
        const val KEY_BEACON_TOKEN = "lost_mode_beacon_token"
        const val KEY_REGISTERED_DEVICE_ID = "registered_device_id"
        private const val KEY_RECOVERY_ARMED = "recovery_ready_armed"

        const val ACTION_START =
            "com.krish.phonefinder.ACTION_START_TRACKING"

        const val ACTION_STOP =
            "com.krish.phonefinder.ACTION_STOP_TRACKING"

        private const val CHANNEL_ID =
            "phone_finder_tracking"

        private const val NOTIFICATION_ID = 1001
        private const val KEY_LAST_CLOUD_LOCATION_UPLOAD = "last_cloud_location_upload"
        private const val KEY_LAST_STATUS_REPORT = "last_device_status_report"
        private const val CLOUD_LOCATION_UPLOAD_INTERVAL_MS = 30_000L
        private const val MAX_CLOUD_LOCATION_AGE_NANOS = 120_000_000_000L
        private const val DEVICE_STATUS_INTERVAL_MS = 60_000L

        private const val TAG = "PhoneFinder"
    }
}