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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.krish.phonefinder.auth.AuthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class CommunityRelayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var scanner: BleScanner
    private lateinit var auth: AuthRepository
    private val locationClient by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val lastUpload = ConcurrentHashMap<String, Long>()

    override fun onCreate() {
        super.onCreate()
        auth = AuthRepository(this)
        scanner = BleScanner(this)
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
            scanner.onRelayBeaconFound = { token, rssi -> handleBeacon(token, rssi) }
            if (!scanner.isCurrentlyScanning()) scanner.startScanning(
                onDeviceFound = { _, _ -> },
                onError = { message -> Log.w(TAG, "Relay scan: $message") },
                relayOnly = true
            )
        } catch (error: Exception) {
            Log.e(TAG, "Unable to start relay service", error)
            stopRelay()
        }
        return START_STICKY
    }

    private fun handleBeacon(token: String, rssi: Int) {
        val now = System.currentTimeMillis()
        val previous = lastUpload[token] ?: 0L
        if (now - previous < 60_000L) return
        lastUpload[token] = now
        if (!hasLocationPermission()) return
        try {
            locationClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, CancellationTokenSource().token)
                .addOnSuccessListener { location ->
                    if (location == null) return@addOnSuccessListener
                    scope.launch {
                        runCatching {
                            auth.uploadRelaySighting(token, location.latitude, location.longitude, location.accuracy, rssi)
                        }.onFailure { Log.w(TAG, "Relay sighting upload failed: ${it.message}") }
                    }
                }
        } catch (error: SecurityException) {
            Log.w(TAG, "Location permission unavailable for relay")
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
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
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
        private const val TAG = "PhoneFinderRelay"
    }
}