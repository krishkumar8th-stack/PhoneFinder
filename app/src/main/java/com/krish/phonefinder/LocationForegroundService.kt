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
import android.os.Build
import android.os.IBinder
import android.os.Looper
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class LocationForegroundService : Service() {

    private val serviceScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val fusedLocationClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    private var isTracking = false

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

                        // Never write precise user coordinates to Logcat.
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

            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_BEACON_TOKEN, null)?.let { token ->
                bleAdvertiser.startAdvertising(token)
            }

            val request = LocationRequest.Builder(
                Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                60000L
            )
                .setMinUpdateIntervalMillis(30000L)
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

    private fun stopTracking() {

        trackingPreferences().edit().putBoolean(KEY_TRACKING_ACTIVE, false).remove(KEY_BEACON_TOKEN).apply()
        fusedLocationClient.removeLocationUpdates(locationCallback)
        runCatching { bleAdvertiser.stopAdvertising() }

        isTracking = false

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()

        Log.d(TAG, "Location tracking stopped")
    }

    override fun onDestroy() {

        fusedLocationClient.removeLocationUpdates(locationCallback)
        runCatching { bleAdvertiser.stopAdvertising() }

        isTracking = false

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

        const val ACTION_START =
            "com.krish.phonefinder.ACTION_START_TRACKING"

        const val ACTION_STOP =
            "com.krish.phonefinder.ACTION_STOP_TRACKING"

        private const val CHANNEL_ID =
            "phone_finder_tracking"

        private const val NOTIFICATION_ID = 1001

        private const val TAG = "PhoneFinder"
    }
}