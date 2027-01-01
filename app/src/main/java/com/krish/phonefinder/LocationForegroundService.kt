package com.krish.phonefinder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import android.os.SystemClock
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LocationForegroundService : Service() {

    private val serviceScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val fusedLocationClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    private var isTracking = false
    private var lastCloudUploadAt = 0L
    private val cloudUploadMutex = Mutex()
    private var alarmRingtone: Ringtone? = null
    private var alarmStopAt = 0L

    private val bleAdvertiser by lazy { BleAdvertiser(this) }

    private val locationCallback = object : LocationCallback() {

        override fun onLocationResult(result: LocationResult) {

            for (location in result.locations) {

                serviceScope.launch {
                    try {
                        val database =
                            LocationDatabase.getDatabase(applicationContext)

                        database.locationDao().insertLocation(
                            LocationEntity(
                                latitude = location.latitude,
                                longitude = location.longitude
                            )
                        )

                        // Upload direct Lost Mode GPS independently of the Activity.
                        // Serialize uploads and cap cloud writes to one every 8 seconds;
                        // failed/offline attempts are retried on the next GPS sample.
                        val deviceId = trackingPreferences()
                            .getString(KEY_REGISTERED_DEVICE_ID, null)
                        if (!deviceId.isNullOrBlank()) {
                            cloudUploadMutex.withLock {
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastCloudUploadAt >= CLOUD_UPLOAD_INTERVAL_MS &&
                                    hasValidatedInternet()
                                ) {
                                    try {
                                        AuthRepository(applicationContext).uploadLocation(
                                            deviceId,
                                            location.latitude,
                                            location.longitude,
                                            "lost_mode"
                                        )
                                        lastCloudUploadAt = SystemClock.elapsedRealtime()
                                        Log.d(TAG, "Direct GPS location synced to cloud")
                                    } catch (error: Exception) {
                                        Log.w(TAG, "Live cloud location upload deferred: ${error.message}")
                                    }
                                }
                            }
                        }

                        // Never write precise user coordinates to Logcat.
                        Log.d(TAG, "Location sample saved locally and cloud sync attempted")

                    } catch (e: Exception) {
                        Log.e(TAG, "Database save failed", e)
                    }
                }
            }
        }
    }

    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_OFF -> {
                        // Keep automatic Lost Mode active even if Bluetooth is disabled.
                        runCatching { bleAdvertiser.stopAdvertising() }
                        Log.w(TAG, "Bluetooth OFF; Lost Mode remains active without BLE")
                        updateBluetoothNotification(false)
                    }
                    BluetoothAdapter.STATE_ON -> {
                        if (trackingPreferences().getBoolean(KEY_TRACKING_ACTIVE, false)) {
                            trackingPreferences().getString(KEY_BEACON_TOKEN, null)?.let { token ->
                                runCatching { bleAdvertiser.startAdvertising(token) }
                            }
                            updateBluetoothNotification(true)
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerReceiver(bluetoothStateReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        when (intent?.action) {

            ACTION_START -> {
                // Accept a token supplied by the activity and persist it before advertising.
                intent.getStringExtra(KEY_BEACON_TOKEN)?.takeIf { it.isNotBlank() }?.let { token ->
                    trackingPreferences().edit().putString(KEY_BEACON_TOKEN, token).apply()
                }
                startTracking()
            }

            ACTION_STOP -> {
                stopTracking()
                return START_NOT_STICKY
            }

            null -> {
                // Android may recreate a sticky foreground service after process reclaim.
                if (trackingPreferences().getBoolean(KEY_TRACKING_ACTIVE, false)) {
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

    private fun startTracking() {

        if (isTracking) {
            Log.d(TAG, "Tracking is already active")
            return
        }

        val bluetoothAdapter = getSystemService(BluetoothManager::class.java)?.adapter
        val bluetoothEnabled = bluetoothAdapter?.isEnabled == true

        val finePermission =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        val coarsePermission =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        if (!finePermission && !coarsePermission) {
            trackingPreferences().edit().putBoolean(KEY_TRACKING_ACTIVE, false).apply()
            Log.e(TAG, "Location permission not granted")
            stopSelf()
            return
        }

        trackingPreferences().edit().putBoolean(KEY_TRACKING_ACTIVE, true).apply()
        startRemoteAlarmPolling()

        try {

            val notification = createNotification()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {

                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    } else ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )

            } else {

                startForeground(
                    NOTIFICATION_ID,
                    notification
                )
            }

            if (bluetoothEnabled) {
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_BEACON_TOKEN, null)?.let { token ->
                    runCatching { bleAdvertiser.startAdvertising(token) }
                }
            } else {
                Log.w(TAG, "Lost Mode active; Bluetooth is OFF, BLE advertising paused")
                updateBluetoothNotification(false)
            }

            // A 5-second foreground GPS cadence makes the cloud recovery marker
            // visibly follow movement while Lost Mode is active.
            val request = LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY,
                5000L
            )
                .setMinUpdateIntervalMillis(3000L)
                .setWaitForAccurateLocation(true)
                .build()

            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                Looper.getMainLooper()
            ).addOnSuccessListener {

                isTracking = true
                Log.d(TAG, "Location tracking started")

            }.addOnFailureListener { exception ->

                Log.e(TAG, "Unable to start location updates", exception)
                stopTracking()
            }

        } catch (e: SecurityException) {

            Log.e(TAG, "Location permission error", e)
            stopTracking()

        } catch (e: Exception) {

            Log.e(TAG, "Tracking startup failed", e)
            stopTracking()
        }
    }


    /**
     * The owner app queues an authenticated one-shot alarm. The lost device
     * polls only during its visible Lost Mode foreground-service session.
     */
    private fun startRemoteAlarmPolling() {
        val deviceId = trackingPreferences().getString(KEY_REGISTERED_DEVICE_ID, null)
            ?: return
        serviceScope.launch {
            while (trackingPreferences().getBoolean(KEY_TRACKING_ACTIVE, false)) {
                try {
                    val response = AuthRepository(applicationContext).pollRemoteAlarm(deviceId)
                    if (response.optJSONObject("command") != null) playRemoteAlarm()
                } catch (error: Exception) {
                    Log.w(TAG, "Remote alarm check unavailable: ${error.message}")
                }
                delay(12_000L)
            }
        }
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

    private fun createNotification(): Notification {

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
            .setContentTitle("Phone Finder")
            .setContentText("Location tracking is active")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Stop Tracking",
                stopPendingIntent
            )
            .build()
    }

    private fun updateBluetoothNotification(enabled: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        val text = if (enabled) "Lost Mode active • BLE beacon running"
                   else "Lost Mode active • Turn on Bluetooth to enable nearby finding"
        manager.notify(NOTIFICATION_ID, NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Phone Finder")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop Tracking",
                PendingIntent.getService(this, 101,
                    Intent(this, LocationForegroundService::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build())
    }

    private fun stopTracking() {

        // Do not delete the provisioned beacon identity when Lost Mode is stopped.
        // The next Lost Mode session may need to start without internet access.
        trackingPreferences().edit().putBoolean(KEY_TRACKING_ACTIVE, false).apply()
        fusedLocationClient.removeLocationUpdates(locationCallback)
        runCatching { bleAdvertiser.stopAdvertising() }

        isTracking = false
        stopRemoteAlarm()

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()

        Log.d(TAG, "Location tracking stopped")
    }

    override fun onDestroy() {

        fusedLocationClient.removeLocationUpdates(locationCallback)
        runCatching { bleAdvertiser.stopAdvertising() }

        isTracking = false
        stopRemoteAlarm()

        runCatching { unregisterReceiver(bluetoothStateReceiver) }
        serviceScope.cancel()

        Log.d(TAG, "Location service destroyed")

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private fun hasValidatedInternet(): Boolean {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun trackingPreferences() =
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)

    companion object {

        private const val PREFS_NAME = "phone_finder_tracking"
        private const val KEY_TRACKING_ACTIVE = "lost_mode_active"
        const val KEY_BEACON_TOKEN = "lost_mode_beacon_token"
        const val KEY_REGISTERED_DEVICE_ID = "registered_device_id"

        const val ACTION_START =
            "com.krish.phonefinder.ACTION_START_TRACKING"

        const val ACTION_STOP =
            "com.krish.phonefinder.ACTION_STOP_TRACKING"

        private const val CHANNEL_ID =
            "phone_finder_tracking"

        private const val NOTIFICATION_ID = 1001
        private const val CLOUD_UPLOAD_INTERVAL_MS = 8_000L

        private const val TAG = "PhoneFinder"
    }
}