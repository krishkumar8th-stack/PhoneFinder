package com.krish.phonefinder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * First automatic trigger: entering Airplane Mode.
 * Android may deliver the system broadcast while the app process is not running.
 */
class AutomaticLostModeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Log.i(TAG, "onReceive action=${intent?.action}, airplaneState=${intent?.getBooleanExtra("state", false)}")
        when (intent?.action) {
            Intent.ACTION_AIRPLANE_MODE_CHANGED -> {
                if (!intent.getBooleanExtra("state", false)) {
                    Log.i(TAG, "Airplane Mode disabled; ignoring")
                    return
                }
                beginVerification(context, "Airplane Mode enabled")
            }
            ACTION_TEST_TRIGGER -> {
                val isDebuggable =
                    (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                if (isDebuggable) {
                    Log.i(TAG, "Debug test trigger received")
                    beginVerification(context, "Debug test trigger")
                } else {
                    Log.w(TAG, "Ignoring test trigger in non-debuggable build")
                }
            }
            ACTION_TIMEOUT -> {
                Log.i(TAG, "Verification timeout; activating Lost Mode")
                activateLostMode(context)
            }
        }
    }

    private fun beginVerification(context: Context, reason: String) {
        val configured = LocalSecurityCodeStore.isConfigured(context)
        Log.i(TAG, "beginVerification reason=$reason, localCodeConfigured=$configured")
        if (!configured) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PENDING, false) ||
            prefs.getBoolean("lost_mode_active", false)) {
            Log.i(TAG, "Skipped: pending=${prefs.getBoolean(KEY_PENDING, false)}, lostMode=${prefs.getBoolean("lost_mode_active", false)}")
            return
        }

        val deadline = System.currentTimeMillis() + WINDOW_MS
        prefs.edit().putBoolean(KEY_PENDING, true)
            .putLong(KEY_DEADLINE, deadline)
            .putString(KEY_REASON, reason)
            .apply()

        val timeoutIntent = PendingIntent.getBroadcast(
            context, REQUEST_TIMEOUT,
            Intent(context, AutomaticLostModeReceiver::class.java).setAction(ACTION_TIMEOUT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(AlarmManager::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, deadline, timeoutIntent
                )
            } else {
                alarm.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, deadline, timeoutIntent
                )
            }
        } catch (_: SecurityException) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, timeoutIntent)
        }

        val channelId = "automatic_lost_mode"
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    "Automatic Lost Mode",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "Security verification after a device setting change" }
            )
        }

        val openIntent = PendingIntent.getActivity(
            context, REQUEST_ACTIVITY,
            Intent(context, SecurityVerificationActivity::class.java)
                .putExtra(EXTRA_REASON, reason)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        Log.i(TAG, "Posting verification notification; notificationsEnabled=${manager.areNotificationsEnabled()}")
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle("Phone Finder security check")
                .setContentText("$reason. Enter your Security Code within 60 seconds.")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(false)
                .setOngoing(true)
                .setContentIntent(openIntent)
                .build()
        )
    }

    companion object {
        private const val TAG = "AutomaticLostMode"
        const val ACTION_TIMEOUT = "com.krish.phonefinder.AUTO_LOST_MODE_TIMEOUT"
        const val ACTION_TEST_TRIGGER = "com.krish.phonefinder.TEST_AIRPLANE_TRIGGER"
        const val EXTRA_REASON = "automatic_trigger_reason"
        const val PREFS = "phone_finder_tracking"
        const val KEY_PENDING = "automatic_verification_pending"
        const val KEY_DEADLINE = "automatic_verification_deadline"
        const val KEY_REASON = "automatic_verification_reason"
        const val WINDOW_MS = 60_000L
        const val NOTIFICATION_ID = 7101
        const val REQUEST_TIMEOUT = 7102
        const val REQUEST_ACTIVITY = 7103

        fun cancelPending(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(
                PendingIntent.getBroadcast(
                    context, REQUEST_TIMEOUT,
                    Intent(context, AutomaticLostModeReceiver::class.java)
                        .setAction(ACTION_TIMEOUT),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_PENDING, false)
                .remove(KEY_DEADLINE)
                .remove(KEY_REASON)
                .apply()
            context.getSystemService(NotificationManager::class.java)
                .cancel(NOTIFICATION_ID)
        }

        fun activateLostMode(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(KEY_PENDING, false)
                .remove(KEY_DEADLINE).apply()
            context.getSystemService(NotificationManager::class.java)
                .cancel(NOTIFICATION_ID)

            val serviceIntent = Intent(context, LocationForegroundService::class.java)
                .setAction(LocationForegroundService.ACTION_START)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
            } catch (_: Exception) {
                // Android may restrict background foreground-service starts.
                // The pending state is cleared; the user can still start Lost Mode manually.
            }
        }
    }
}
