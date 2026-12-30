package com.krish.phonefinder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Keeps a runtime receiver registered while Phone Finder protection is enabled.
 * ACTION_AIRPLANE_MODE_CHANGED is intentionally observed dynamically because
 * manifest delivery is restricted for many implicit broadcasts on modern Android.
 */
class AirplaneModeProtectionService : Service() {

    private val airplaneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_AIRPLANE_MODE_CHANGED) return

            val enabled = intent.getBooleanExtra("state", false)
            Log.i(TAG, "Airplane Mode changed: enabled=$enabled")
            if (enabled) {
                AutomaticLostModeReceiver.triggerVerification(
                    this@AirplaneModeProtectionService,
                    "Airplane Mode enabled"
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val filter = IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED)
        ContextCompat.registerReceiver(
            this,
            airplaneReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        Log.i(TAG, "Airplane Mode runtime receiver registered")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()

        if (intent?.action == ACTION_TEST_TRIGGER) {
            val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            if (debuggable) {
                Log.i(TAG, "Debug Airplane Mode test trigger accepted")
                AutomaticLostModeReceiver.triggerVerification(this, "Debug test: Airplane Mode")
            } else {
                Log.w(TAG, "Ignoring debug trigger in non-debuggable build")
            }
        }

        return START_STICKY
    }

    private fun startAsForeground() {
        val openApp = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Phone Finder protection active")
            .setContentText("Airplane Mode monitoring is running")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Airplane Mode Protection",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Ongoing notification while Phone Finder monitors Airplane Mode"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the protection service alive when the app task is swiped away.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(airplaneReceiver) }
        Log.w(TAG, "Airplane Mode monitor service destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "AirplaneModeProtection"
        private const val CHANNEL_ID = "airplane_mode_protection"
        private const val NOTIFICATION_ID = 7201
        private const val REQUEST_OPEN_APP = 7202

        const val ACTION_START = "com.krish.phonefinder.AIRPLANE_PROTECTION_START"
        const val ACTION_TEST_TRIGGER = "com.krish.phonefinder.TEST_AIRPLANE_MODE"

        fun start(context: Context) {
            val intent = Intent(context, AirplaneModeProtectionService::class.java)
                .setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
