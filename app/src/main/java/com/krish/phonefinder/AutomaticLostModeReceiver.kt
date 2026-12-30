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
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * Starts a local Security Code challenge when Android reports that the SIM
 * was removed or that cellular service moved out of service.
 *
 * Android/OEM delivery can vary. READ_PHONE_STATE must be granted while the
 * app is in use before these protected telephony broadcasts can be relied on.
 */
class AutomaticLostModeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        Log.i(TAG, "Received telephony/security event: action=$action")

        when (action) {
            ACTION_SIM_STATE_CHANGED -> {
                val simState = intent.getStringExtra("ss")
                    ?: intent.getStringExtra("simState")
                Log.i(TAG, "SIM state=$simState")
                if (simState.equals("ABSENT", ignoreCase = true)) {
                    beginVerification(context, "SIM removal detected")
                }
            }

            ACTION_SERVICE_STATE_CHANGED -> {
                val stringState = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                    ?: intent.getStringExtra("state")
                val numericState = intent.getIntExtra("state", -1)
                val outOfService =
                    stringState.equals("OUT_OF_SERVICE", true) ||
                    stringState.equals("out-of-service", true) ||
                    stringState.equals("emergency-only", true) ||
                    numericState == SERVICE_STATE_OUT_OF_SERVICE ||
                    numericState == SERVICE_STATE_EMERGENCY_ONLY

                val airplaneModeOn = Settings.Global.getInt(
                    context.contentResolver,
                    Settings.Global.AIRPLANE_MODE_ON,
                    0
                ) == 1
                Log.i(TAG, "Cellular service state string=$stringState numeric=$numericState airplaneModeOn=$airplaneModeOn")
                if (outOfService && !airplaneModeOn) {
                    beginVerification(context, "Cellular network unavailable")
                } else if (outOfService) {
                    Log.i(TAG, "Ignoring no-service event while Airplane Mode is on; dedicated monitor handles it")
                }
            }

            ACTION_TEST_SIM_REMOVED,
            ACTION_TEST_NO_SERVICE -> {
                val isDebuggable =
                    (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                if (!isDebuggable) {
                    Log.w(TAG, "Ignoring debug-only SIM test action in non-debuggable build")
                    return
                }
                val reason = if (action == ACTION_TEST_SIM_REMOVED) {
                    "Debug test: SIM removed"
                } else {
                    "Debug test: cellular network unavailable"
                }
                Log.i(TAG, "Debug test event accepted: $reason")
                beginVerification(context, reason)
            }

            ACTION_TIMEOUT -> {
                Log.w(TAG, "Security verification expired; activating Lost Mode")
                activateLostMode(context)
            }
        }
    }

    private fun beginVerification(context: Context, reason: String) {
        if (!LocalSecurityCodeStore.isConfigured(context)) {
            Log.w(TAG, "Cannot start verification: local Security Code is not configured")
            return
        }

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PENDING, false) ||
            prefs.getBoolean(KEY_LOST_MODE_ACTIVE, false)
        ) {
            Log.i(TAG, "Ignoring duplicate event: verification already pending or Lost Mode active")
            return
        }

        val deadline = System.currentTimeMillis() + WINDOW_MS
        prefs.edit()
            .putBoolean(KEY_PENDING, true)
            .putLong(KEY_DEADLINE, deadline)
            .putString(KEY_REASON, reason)
            .commit()

        val timeoutIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_TIMEOUT,
            Intent(context, AutomaticLostModeReceiver::class.java).setAction(ACTION_TIMEOUT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alarm = context.getSystemService(AlarmManager::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, timeoutIntent)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, timeoutIntent)
            }
        } catch (error: SecurityException) {
            Log.w(TAG, "Exact alarm unavailable; using inexact idle alarm", error)
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, timeoutIntent)
        }

        val channelId = CHANNEL_ID
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    "Automatic Lost Mode",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Security verification after SIM or cellular service changes"
                }
            )
        }

        val openIntent = PendingIntent.getActivity(
            context,
            REQUEST_ACTIVITY,
            Intent(context, SecurityVerificationActivity::class.java)
                .putExtra(EXTRA_REASON, reason)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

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
        Log.i(TAG, "Verification started; notification posted; deadline=$deadline")
    }

    companion object {
        private const val TAG = "AutomaticLostMode"
        const val ACTION_SIM_STATE_CHANGED = "android.intent.action.SIM_STATE_CHANGED"
        const val ACTION_SERVICE_STATE_CHANGED = "android.intent.action.SERVICE_STATE"
        const val ACTION_TIMEOUT = "com.krish.phonefinder.AUTO_LOST_MODE_TIMEOUT"
        const val ACTION_TEST_SIM_REMOVED = "com.krish.phonefinder.TEST_SIM_REMOVED"
        const val ACTION_TEST_NO_SERVICE = "com.krish.phonefinder.TEST_NO_SERVICE"
        const val EXTRA_REASON = "automatic_trigger_reason"

        const val PREFS = "phone_finder_tracking"
        const val KEY_PENDING = "automatic_verification_pending"
        const val KEY_DEADLINE = "automatic_verification_deadline"
        const val KEY_REASON = "automatic_verification_reason"
        private const val KEY_LOST_MODE_ACTIVE = "lost_mode_active"

        const val WINDOW_MS = 60_000L
        const val NOTIFICATION_ID = 7101
        private const val REQUEST_TIMEOUT = 7102
        private const val REQUEST_ACTIVITY = 7103
        private const val CHANNEL_ID = "automatic_lost_mode"

        private const val SERVICE_STATE_OUT_OF_SERVICE = 1
        private const val SERVICE_STATE_EMERGENCY_ONLY = 2

        fun triggerVerification(context: Context, reason: String) {
            AutomaticLostModeReceiver().beginVerification(context, reason)
        }

        fun cancelPending(context: Context) {
            val timeoutIntent = PendingIntent.getBroadcast(
                context,
                REQUEST_TIMEOUT,
                Intent(context, AutomaticLostModeReceiver::class.java).setAction(ACTION_TIMEOUT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            context.getSystemService(AlarmManager::class.java).cancel(timeoutIntent)

            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_PENDING, false)
                .remove(KEY_DEADLINE)
                .remove(KEY_REASON)
                .commit()

            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        }

        fun activateLostMode(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit()
                .putBoolean(KEY_PENDING, false)
                .remove(KEY_DEADLINE)
                .remove(KEY_REASON)
                .commit()

            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)

            val serviceIntent = Intent(context, LocationForegroundService::class.java)
                .setAction(LocationForegroundService.ACTION_START)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
                Log.i(TAG, "Lost Mode foreground service start requested")
            } catch (error: Exception) {
                Log.e(TAG, "Android blocked automatic Lost Mode service start", error)
                // Keep this failure visible rather than silently claiming tracking started.
            }
        }
    }
}
